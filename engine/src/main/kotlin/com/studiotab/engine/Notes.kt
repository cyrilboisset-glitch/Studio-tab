package com.studiotab.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Une note détectée. Les temps sont en images du modèle (86,13 par seconde). */
data class NoteEvent(val startFrame: Int, val endFrame: Int, val midi: Int, val amplitude: Float, val onset: Float = 1f) {
    val startSeconds: Double get() = BasicPitch.frameToSeconds(startFrame)
    val endSeconds: Double get() = BasicPitch.frameToSeconds(endFrame)
    val frames: Int get() = endFrame - startFrame
}

/** Réglages de détection : seuil des attaques, seuil de présence, durée minimale. */
data class DetectionParams(
    val onsetThreshold: Float = 0.5f,
    val frameThreshold: Float = 0.3f,
    val minFrames: Int = 6,
    /** Images consécutives sous le seuil de présence qui terminent une note. */
    val energyTolerance: Int = 11,
    val inferOnsets: Boolean = true,
)

/**
 * Transforme les sorties du modèle en notes (méthode de Basic Pitch : attaques en pics, puis suivi de la note
 * tant que l'énergie de la touche reste au-dessus du seuil).
 */
object NoteExtraction {

    fun extract(post: Posteriors, params: DetectionParams = DetectionParams()): List<NoteEvent> {
        val frames = post.frames
        val pitches = BasicPitch.PITCHES
        if (frames < 3) return emptyList()

        val onsets = if (params.inferOnsets) inferOnsets(post) else post.onset.copyOf()
        val remaining = post.note.copyOf()

        // Pics locaux (au sens strict) des attaques, au-dessus du seuil.
        val peaks = ArrayList<Long>()
        for (t in 1 until frames - 1) {
            for (p in 0 until pitches) {
                val v = onsets[t * pitches + p]
                if (v >= params.onsetThreshold && v > onsets[(t - 1) * pitches + p] && v > onsets[(t + 1) * pitches + p]) {
                    peaks += t.toLong() * pitches + p
                }
            }
        }
        // Du plus tard au plus tôt : une note tardive retire son énergie avant que les plus précoces ne la réclament.
        peaks.sortDescending()

        val notes = ArrayList<NoteEvent>()
        for (code in peaks) {
            val t0 = (code / pitches).toInt()
            val p = (code % pitches).toInt()
            if (t0 >= frames - 1) continue
            var i = t0 + 1
            var k = 0
            while (i < frames - 1 && k < params.energyTolerance) {
                if (remaining[i * pitches + p] < params.frameThreshold) k++ else k = 0
                i++
            }
            i -= k
            if (i - t0 <= params.minFrames) continue
            for (f in t0 until i) {
                remaining[f * pitches + p] = 0f
                if (p < pitches - 1) remaining[f * pitches + p + 1] = 0f
                if (p > 0) remaining[f * pitches + p - 1] = 0f
            }
            var sum = 0f
            for (f in t0 until i) sum += post.note[f * pitches + p]
            notes += NoteEvent(t0, i, p + BasicPitch.MIDI_OFFSET, sum / (i - t0), onsets[t0 * pitches + p])
        }
        return notes.sortedWith(compareBy({ it.startFrame }, { it.midi }))
    }

    /** Ajoute aux attaques celles que l'on déduit des hausses brusques d'énergie (comme Basic Pitch). */
    private fun inferOnsets(post: Posteriors): FloatArray {
        val frames = post.frames
        val pitches = BasicPitch.PITCHES
        val onsets = post.onset
        val diff = FloatArray(frames * pitches)
        var maxDiff = 0f
        val nDiff = 2
        for (t in nDiff until frames) {
            for (p in 0 until pitches) {
                var m = Float.MAX_VALUE
                for (n in 1..nDiff) m = min(m, post.note[t * pitches + p] - post.note[(t - n) * pitches + p])
                val v = max(m, 0f)
                diff[t * pitches + p] = v
                if (v > maxDiff) maxDiff = v
            }
        }
        var maxOnset = 0f
        for (v in onsets) if (v > maxOnset) maxOnset = v
        val out = FloatArray(frames * pitches)
        val scale = if (maxDiff > 0f) maxOnset / maxDiff else 0f
        for (i in out.indices) out[i] = max(onsets[i], diff[i] * scale)
        return out
    }
}

/** Nettoyage : suppression des notes hors tessiture, trop courtes ou trop faibles ; basse monophonique. */
object NoteCleanup {

    fun clean(
        notes: List<NoteEvent>,
        minMidi: Int,
        maxMidi: Int,
        minFrames: Int,
        minAmplitude: Float,
        monophonic: Boolean,
    ): List<NoteEvent> {
        val kept = notes.filter { it.midi in minMidi..maxMidi && it.frames >= minFrames && it.amplitude >= minAmplitude }
        return if (monophonic) fixOctaveSpikes(monophonize(removeHarmonicGhosts(kept), minFrames)) else kept
    }

    /**
     * Sur une basse, le modèle voit souvent l'harmonique d'une note comme une autre note (une octave, une douzième,
     * deux octaves au-dessus), juste après l'attaque. On retire ces fantômes : plus aigus d'un intervalle d'harmonique,
     * courts, plus faibles que la note grave voisine dans le temps.
     */
    fun removeHarmonicGhosts(notes: List<NoteEvent>): List<NoteEvent> {
        return notes.filter { n ->
            val ghost = n.frames <= GHOST_MAX_FRAMES && notes.any { m ->
                m !== n && n.midi - m.midi in HARMONIC_INTERVALS && n.amplitude <= GHOST_RATIO * m.amplitude &&
                    m.startFrame <= n.endFrame && m.endFrame + GHOST_GAP_FRAMES >= n.startFrame
            }
            !ghost
        }
    }

    /**
     * Une basse joue une note à la fois. Détections simultanées : on garde la plus forte, en préférant le grave quand
     * l'autre est exactement une octave plus haut (c'est presque toujours l'harmonique de la première).
     * Détections qui se chevauchent : la note suivante coupe la précédente.
     */
    fun monophonize(notes: List<NoteEvent>, minFrames: Int): List<NoteEvent> {
        val sorted = notes.sortedWith(compareBy({ it.startFrame }, { it.midi }))
        val out = ArrayList<NoteEvent>()
        for (n in sorted) {
            val last = out.lastOrNull()
            if (last == null || n.startFrame >= last.endFrame) {
                out += n
                continue
            }
            if (n.startFrame - last.startFrame <= SIMULTANEOUS) {
                // Même attaque : un seul survivant.
                val octave = abs(n.midi - last.midi) == 12
                val keepLast = if (octave) {
                    val low = if (n.midi < last.midi) n else last
                    val high = if (low === n) last else n
                    // Le grave gagne sauf s'il est nettement plus faible que l'aigu.
                    low === last && low.amplitude >= 0.6f * high.amplitude || low === n && low.amplitude < 0.6f * high.amplitude
                } else {
                    last.amplitude >= n.amplitude
                }
                if (!keepLast) out[out.size - 1] = n
            } else {
                // Légato : la nouvelle note coupe la précédente.
                val cut = last.copy(endFrame = n.startFrame)
                if (cut.frames >= minFrames) out[out.size - 1] = cut else out.removeAt(out.size - 1)
                out += n
            }
        }
        return out
    }

    /**
     * Sur une ligne de basse, une note isolée à une ou deux octaves de ses deux voisines (qui sont proches l'une de
     * l'autre) est presque toujours un harmonique pris pour la note : on la ramène dans l'octave des voisines.
     */
    fun fixOctaveSpikes(notes: List<NoteEvent>): List<NoteEvent> {
        if (notes.size < 3) return notes
        val out = notes.toMutableList()
        for (i in 1 until out.size - 1) {
            val prev = out[i - 1]
            val cur = out[i]
            val next = notes[i + 1]
            if (cur.startFrame - prev.endFrame > SPIKE_GAP_FRAMES || next.startFrame - cur.endFrame > SPIKE_GAP_FRAMES) continue
            if (abs(prev.midi - next.midi) > 3) continue
            val ref = (prev.midi + next.midi) / 2.0
            val off = cur.midi - ref
            if (abs(off) < 10) continue
            val k = Math.round(off / 12.0).toInt()
            val folded = cur.midi - 12 * k
            if (k != 0 && abs(folded - ref) <= 3) out[i] = cur.copy(midi = folded)
        }
        return out
    }

    private const val SPIKE_GAP_FRAMES = 26
    private const val SIMULTANEOUS = 2
    private const val GHOST_MAX_FRAMES = 16
    private const val GHOST_RATIO = 0.9f
    private const val GHOST_GAP_FRAMES = 13
    private val HARMONIC_INTERVALS = setOf(12, 19, 24, 28, 31, 34, 36)
}

/** Compromis entre notes manquées et notes en trop : on relève ou abaisse le seuil de détection des attaques. */
enum class Sensitivity(val key: String, val label: String, val onsetDelta: Float) {
    LOW("low", "Moins de notes", 0.1f),
    NORMAL("normal", "Équilibré", 0f),
    HIGH("high", "Plus de notes", -0.1f);

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

/** Réglages de détection par instrument. */
object Detection {
    fun params(instrument: Instrument, sensitivity: Sensitivity): DetectionParams = when (instrument) {
        Instrument.BASS -> DetectionParams(
            onsetThreshold = 0.5f + sensitivity.onsetDelta, frameThreshold = 0.25f, minFrames = 4,
        )
        Instrument.GUITAR -> DetectionParams(
            onsetThreshold = 0.5f + sensitivity.onsetDelta, frameThreshold = 0.3f, minFrames = 6,
        )
    }

    /** Des sorties du modèle aux notes nettoyées, pour un instrument. */
    fun notes(post: Posteriors, instrument: Instrument, sensitivity: Sensitivity): List<NoteEvent> {
        val raw = NoteExtraction.extract(post, params(instrument, sensitivity))
        return when (instrument) {
            // Basse à 4 ou 5 cordes : du Si grave (MIDI 23) au Sol aigu de la 24e case.
            Instrument.BASS -> NoteCleanup.clean(raw, 23, 67, minFrames = 5, minAmplitude = 0.25f, monophonic = true)
            // Guitare : du Ré grave (accordages graves) au Mi aigu de la 24e case.
            Instrument.GUITAR -> NoteCleanup.clean(raw, 38, 88, minFrames = 6, minAmplitude = 0.3f, monophonic = false)
        }
    }
}
