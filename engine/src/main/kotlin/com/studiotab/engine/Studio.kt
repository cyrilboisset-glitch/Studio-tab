package com.studiotab.engine

import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.sim.AmpSim
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs

/** Fréquence d'échantillonnage du lecteur : les prises y sont converties une fois pour toutes. */
const val STUDIO_RATE = Htdemucs.SAMPLE_RATE

/** Fichier PCM 16 bits mono ; les deux canaux de sortie reçoivent le même signal. Avant le début et après la fin : silence. */
class Mono16File(file: File) : PcmSource, Closeable {
    private val raf = RandomAccessFile(file, "r")
    override val frames: Long = file.length() / 2
    private val shorts = if (frames > 0) {
        raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, frames * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    } else {
        null
    }

    override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        val k = 1f / 32768f
        for (i in 0 until count) {
            val f = start + i
            val v = if (shorts == null || f < 0 || f >= frames) 0f else shorts.get(f.toInt()) * k
            left[i] = v
            right[i] = v
        }
    }

    override fun close() = raf.close()
}

/** Écrit un fichier PCM 16 bits mono (little-endian), avec écrêtage. */
class Mono16Writer(file: File) : Closeable {
    private val out = BufferedOutputStream(FileOutputStream(file), 1 shl 17)
    private var buffer = ByteArray(0)
    var frames = 0L
        private set
    var peak = 0f
        private set

    fun write(samples: FloatArray, count: Int) {
        if (count <= 0) return
        if (buffer.size < count * 2) buffer = ByteArray(count * 2)
        for (i in 0 until count) {
            val v = samples[i]
            val a = abs(v)
            if (a > peak) peak = a
            val s = Math.round(v * 32767f).coerceIn(-32768, 32767)
            buffer[2 * i] = (s and 0xFF).toByte()
            buffer[2 * i + 1] = (s shr 8).toByte()
        }
        out.write(buffer, 0, count * 2)
        frames += count
    }

    override fun close() = out.close()
}

/**
 * Décale une source dans le temps : le premier échantillon de [delegate] tombe à l'échantillon [shift] du morceau
 * (négatif : la prise commence avant le morceau, ce qui dépasse est perdu).
 */
class ShiftedSource(private val delegate: PcmSource) : PcmSource {
    @Volatile var shift: Long = 0L
    override val frames: Long get() = (delegate.frames + shift).coerceAtLeast(0L)

    override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        delegate.read(start - shift, count, left, right)
    }
}

/**
 * Emplacement de prise dans le mélangeur : soit vide (silence), soit relié à une source. Sa longueur déclarée est nulle,
 * pour qu'une prise ne rallonge jamais le morceau.
 */
class TakeSlot : PcmSource {
    @Volatile var source: PcmSource? = null
    override val frames: Long = 0L

    override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        val s = source
        if (s == null) {
            java.util.Arrays.fill(left, 0, count, 0f)
            java.util.Arrays.fill(right, 0, count, 0f)
        } else {
            s.read(start, count, left, right)
        }
    }
}

/** Quel(s) canal(aux) de l'entrée garder. Une interface à deux entrées (ex. Scarlett Solo) en donne deux : micro = 1, instrument = 2. */
enum class ChannelMode { AUTO, LEFT, RIGHT, BOTH }

object ChannelPick {
    /** Un canal au moins 8 dB plus fort que l'autre est considéré comme le seul branché. */
    const val AUTO_RATIO = 2.5f

    fun resolve(mode: ChannelMode, rmsLeft: Float, rmsRight: Float): ChannelMode = when (mode) {
        ChannelMode.AUTO -> when {
            rmsLeft > rmsRight * AUTO_RATIO -> ChannelMode.LEFT
            rmsRight > rmsLeft * AUTO_RATIO -> ChannelMode.RIGHT
            else -> ChannelMode.BOTH
        }
        else -> mode
    }
}

/** Recalage d'une prise sur le morceau. */
object TakeTiming {
    /** Nombre minimal de mesures pour fixer le début d'une prise. */
    const val MIN_SAMPLES = 5

    fun toSong(captured: Long, rate: Int): Long = captured * STUDIO_RATE / rate

    /**
     * Début de la prise en échantillons du morceau : à chaque bloc capturé, on note la position audible dans le morceau et
     * le nombre total d'échantillons capturés (à [rate]) ; la médiane des différences écarte les à-coups d'horloge.
     * @return null s'il y a trop peu de mesures
     */
    fun startFrame(audible: LongArray, capturedEnd: LongArray, rate: Int): Long? {
        val n = minOf(audible.size, capturedEnd.size)
        if (n < MIN_SAMPLES) return null
        val diffs = LongArray(n) { audible[it] - toSong(capturedEnd[it], rate) }
        diffs.sort()
        return diffs[n / 2]
    }

    /** Position du début de la prise une fois la compensation de latence appliquée (elle avance la prise de [compensationMs]). */
    fun shift(startFrame: Long, compensationMs: Int): Long = startFrame - compensationMs * STUDIO_RATE.toLong() / 1000
}

/** Transforme une capture brute (PCM 16 bits entrelacé) en prise mono à 44,1 kHz. */
object TakeBuilder {
    class Result(val frames: Long, val peak: Float, val channels: ChannelMode)

    private const val CHUNK = 16384

    fun build(raw: File, channels: Int, rate: Int, mode: ChannelMode, out: File, cancelled: () -> Boolean = { false }): Result {
        require(channels in 1..2) { "1 ou 2 canaux" }
        val bytesPerFrame = 2 * channels
        val total = raw.length() / bytesPerFrame
        val used = when {
            channels == 1 -> ChannelMode.BOTH
            mode == ChannelMode.AUTO -> rms(raw, total).let { (l, r) -> ChannelPick.resolve(ChannelMode.AUTO, l, r) }
            else -> mode
        }

        val resampler = if (rate != STUDIO_RATE) StreamResampler(rate, STUDIO_RATE) else null
        var written = 0L
        var peak = 0f
        Mono16Writer(out).use { writer ->
            val emit: (FloatArray, Int) -> Unit = { buf, n -> writer.write(buf, n) }
            forEachChunk(raw, channels, total) { left, right, n ->
                if (cancelled()) return@forEachChunk
                val mono = FloatArray(n)
                for (i in 0 until n) {
                    mono[i] = when {
                        channels == 1 -> left[i]
                        used == ChannelMode.LEFT -> left[i]
                        used == ChannelMode.RIGHT -> right[i]
                        else -> 0.5f * (left[i] + right[i])
                    }
                }
                if (resampler != null) resampler.process(mono, n, emit) else writer.write(mono, n)
            }
            resampler?.finish(emit)
            written = writer.frames
            peak = writer.peak
        }
        return Result(written, peak, used)
    }

    private fun rms(raw: File, total: Long): Pair<Float, Float> {
        var sl = 0.0
        var sr = 0.0
        forEachChunk(raw, 2, total) { l, r, n ->
            for (i in 0 until n) {
                sl += l[i] * l[i]
                sr += r[i] * r[i]
            }
        }
        val n = total.coerceAtLeast(1).toDouble()
        return Math.sqrt(sl / n).toFloat() to Math.sqrt(sr / n).toFloat()
    }

    private fun forEachChunk(raw: File, channels: Int, total: Long, block: (FloatArray, FloatArray, Int) -> Unit) {
        val bytesPerFrame = 2 * channels
        val bytes = ByteArray(CHUNK * bytesPerFrame)
        val l = FloatArray(CHUNK)
        val r = FloatArray(CHUNK)
        val k = 1f / 32768f
        raw.inputStream().buffered(1 shl 17).use { input ->
            var remaining = total
            while (remaining > 0) {
                val want = minOf(remaining, CHUNK.toLong()).toInt()
                var got = 0
                while (got < want * bytesPerFrame) {
                    val n = input.read(bytes, got, want * bytesPerFrame - got)
                    if (n < 0) break
                    got += n
                }
                val frames = got / bytesPerFrame
                if (frames == 0) break
                val bb = ByteBuffer.wrap(bytes, 0, frames * bytesPerFrame).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                for (i in 0 until frames) {
                    l[i] = bb.get() * k
                    r[i] = if (channels == 2) bb.get() * k else l[i]
                }
                block(l, r, frames)
                remaining -= frames
            }
        }
    }
}

/** Fait passer une prise (son brut de l'instrument) dans le simulateur d'ampli et d'effets, hors temps réel. */
object TakeAmp {
    private const val BLOCK = 1024

    /**
     * @param tailFrames silence ajouté à la fin pour laisser mourir la réverbération et les répétitions
     * @return nombre d'échantillons écrits
     */
    fun render(
        input: PcmSource,
        preset: PlugProPreset,
        inputGainDb: Double,
        out: StemSink,
        tailFrames: Int = STUDIO_RATE * 2,
        cancelled: () -> Boolean = { false },
    ): Long {
        val sim = AmpSim(STUDIO_RATE)
        sim.inputGainDb = inputGainDb
        sim.setPreset(preset)
        val l = FloatArray(BLOCK)
        val r = FloatArray(BLOCK)
        val outL = FloatArray(BLOCK)
        val outR = FloatArray(BLOCK)
        val total = input.frames + tailFrames
        var pos = 0L
        while (pos < total) {
            if (cancelled()) break
            val n = minOf(BLOCK.toLong(), total - pos).toInt()
            input.read(pos, n, l, r)
            sim.process(l, outL, outR, n)
            out.write(outL, outR, n)
            pos += n
        }
        return pos
    }
}
