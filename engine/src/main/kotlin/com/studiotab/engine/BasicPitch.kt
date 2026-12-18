package com.studiotab.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Constantes du modèle Basic Pitch (Spotify, Apache 2.0) : audio mono 22 050 Hz, fenêtres de 43 844 échantillons. */
object BasicPitch {
    const val SAMPLE_RATE = 22050
    const val WINDOW = 43844
    const val FFT_HOP = 256
    const val MODEL_FRAMES = 172
    const val PITCHES = 88
    const val MIDI_OFFSET = 21 // la première touche (indice 0) est le La 0, MIDI 21

    /** Images rejetées de chaque côté d'une fenêtre (le modèle y manque de contexte). */
    const val EDGE_FRAMES = 15
    const val KEPT_FRAMES = MODEL_FRAMES - 2 * EDGE_FRAMES // 142
    const val HOP = KEPT_FRAMES * FFT_HOP // 36 352 échantillons
    const val FRAME_RATE = SAMPLE_RATE.toDouble() / FFT_HOP

    fun frameToSeconds(frame: Int): Double = frame / FRAME_RATE
}

/** Un passage dans le modèle : [onset] et [note] sont rendus à plat, [BasicPitch.MODEL_FRAMES] × [BasicPitch.PITCHES]. */
interface NoteModel {
    fun run(window: FloatArray, onset: FloatArray, note: FloatArray)
}

/** Sorties du modèle pour tout un morceau : [frames] × 88, à plat (image par image). */
class Posteriors(val frames: Int, val onset: FloatArray, val note: FloatArray) {
    fun onset(frame: Int, pitch: Int) = onset[frame * BasicPitch.PITCHES + pitch]
    fun note(frame: Int, pitch: Int) = note[frame * BasicPitch.PITCHES + pitch]

    /**
     * Format compact (16 bits par valeur) pour garder le résultat et changer la sensibilité sans recalculer.
     * 8 bits ne suffisent pas : les valeurs voisines deviennent égales et la recherche de pics perd des attaques.
     */
    fun toBytes(): ByteArray {
        val n = onset.size
        val out = ByteArray(4 + 4 * n)
        out[0] = (frames shr 24).toByte(); out[1] = (frames shr 16).toByte(); out[2] = (frames shr 8).toByte(); out[3] = frames.toByte()
        fun put(at: Int, v: Float) {
            val q = (v.coerceIn(0f, 1f) * 65535f + 0.5f).toInt()
            out[at] = (q shr 8).toByte(); out[at + 1] = q.toByte()
        }
        for (i in 0 until n) { put(4 + 2 * i, onset[i]); put(4 + 2 * n + 2 * i, note[i]) }
        return out
    }

    /**
     * Les sorties telles qu'elles seront relues du cache. On travaille toujours sur cette version, y compris
     * au premier calcul : les notes sont alors identiques avant et après un rechargement.
     */
    fun quantized(): Posteriors = fromBytes(toBytes())!!

    companion object {
        fun fromBytes(bytes: ByteArray): Posteriors? {
            if (bytes.size < 4) return null
            val frames = ((bytes[0].toInt() and 0xFF) shl 24) or ((bytes[1].toInt() and 0xFF) shl 16) or
                ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
            val n = frames * BasicPitch.PITCHES
            if (frames < 0 || bytes.size != 4 + 4 * n) return null
            fun get(at: Int) = (((bytes[at].toInt() and 0xFF) shl 8) or (bytes[at + 1].toInt() and 0xFF)) / 65535f
            val onset = FloatArray(n) { get(4 + 2 * it) }
            val note = FloatArray(n) { get(4 + 2 * n + 2 * it) }
            return Posteriors(frames, onset, note)
        }
    }
}

/**
 * Découpe l'audio en fenêtres qui se recouvrent, les passe dans le modèle et recolle les sorties.
 * Le recollage se fait sur la grille exacte des images (256 échantillons) : pas de dérive de temps sur un long morceau.
 */
object Transcriber {
    fun run(
        audio: FloatArray,
        model: NoteModel,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Posteriors {
        val frames = audio.size / BasicPitch.FFT_HOP
        val onset = FloatArray(frames * BasicPitch.PITCHES)
        val note = FloatArray(frames * BasicPitch.PITCHES)
        if (frames == 0) return Posteriors(0, onset, note)

        val pad = BasicPitch.EDGE_FRAMES * BasicPitch.FFT_HOP
        val windows = (frames + BasicPitch.KEPT_FRAMES - 1) / BasicPitch.KEPT_FRAMES
        val window = FloatArray(BasicPitch.WINDOW)
        val o = FloatArray(BasicPitch.MODEL_FRAMES * BasicPitch.PITCHES)
        val n = FloatArray(BasicPitch.MODEL_FRAMES * BasicPitch.PITCHES)

        for (w in 0 until windows) {
            if (isCancelled()) throw SeparationCancelled()
            // La fenêtre w couvre l'audio décalé de [pad] zéros au début.
            val start = w * BasicPitch.HOP - pad
            for (i in window.indices) {
                val p = start + i
                window[i] = if (p >= 0 && p < audio.size) audio[p] else 0f
            }
            model.run(window, o, n)
            for (j in 0 until BasicPitch.KEPT_FRAMES) {
                val frame = w * BasicPitch.KEPT_FRAMES + j
                if (frame >= frames) break
                val src = (BasicPitch.EDGE_FRAMES + j) * BasicPitch.PITCHES
                System.arraycopy(o, src, onset, frame * BasicPitch.PITCHES, BasicPitch.PITCHES)
                System.arraycopy(n, src, note, frame * BasicPitch.PITCHES, BasicPitch.PITCHES)
            }
            onProgress((w + 1f) / windows)
        }
        return Posteriors(frames, onset, note)
    }
}

/** Basic Pitch via ONNX Runtime (même code sur Android et sur ordinateur). */
class OrtNoteModel(modelPath: String, threads: Int = 2) : NoteModel, Closeable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    private val onsetName: String
    private val noteName: String
    private val buffer = ByteBuffer.allocateDirect(4 * BasicPitch.WINDOW).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        val options = OrtSession.SessionOptions()
        try {
            options.setIntraOpNumThreads(threads)
            session = env.createSession(modelPath, options)
        } finally {
            options.close()
        }
        inputName = session.inputNames.first()
        // Le modèle rend 3 sorties : contour (264 colonnes), note et onset (88 colonnes). On les reconnaît par leurs noms
        // (…:2 = onset, …:1 = note, …:0 = contour) ; l'ordre de la liste suit les noms.
        val names = session.outputNames.toList()
        onsetName = names.firstOrNull { it.endsWith(":2") } ?: names[0]
        noteName = names.firstOrNull { it.endsWith(":1") } ?: names[1]
    }

    override fun run(window: FloatArray, onset: FloatArray, note: FloatArray) {
        buffer.clear()
        buffer.put(window, 0, BasicPitch.WINDOW)
        buffer.rewind()
        OnnxTensor.createTensor(env, buffer, longArrayOf(1, BasicPitch.WINDOW.toLong(), 1)).use { tensor ->
            session.run(mapOf(inputName to tensor), setOf(onsetName, noteName)).use { result ->
                (result.get(onsetName).get() as OnnxTensor).floatBuffer.also { it.rewind() }
                    .get(onset, 0, BasicPitch.MODEL_FRAMES * BasicPitch.PITCHES)
                (result.get(noteName).get() as OnnxTensor).floatBuffer.also { it.rewind() }
                    .get(note, 0, BasicPitch.MODEL_FRAMES * BasicPitch.PITCHES)
            }
        }
    }

    override fun close() = session.close()
}
