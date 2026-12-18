package com.studiotab.engine

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Source audio stéréo lue par blocs. Au-delà de la fin, on lit du silence. */
interface PcmSource {
    /** Nombre total d'échantillons par canal. */
    val frames: Long

    fun read(start: Long, count: Int, left: FloatArray, right: FloatArray)
}

/** Destination d'une piste : reçoit les échantillons dans l'ordre. */
interface StemSink : Closeable {
    fun write(left: FloatArray, right: FloatArray, count: Int)
}

/**
 * Fichier brut float32 little-endian, stéréo entrelacé (L R L R…).
 * La mémoire utilisée ne dépend pas de la durée du morceau.
 */
class FloatPcmFile(private val file: File) : PcmSource, Closeable {
    private val raf = RandomAccessFile(file, "r")
    override val frames: Long = file.length() / BYTES_PER_FRAME

    private var buffer = ByteArray(0)

    override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        val available = (frames - start).coerceIn(0L, count.toLong()).toInt()
        if (available > 0) {
            val bytes = available * BYTES_PER_FRAME
            if (buffer.size < bytes) buffer = ByteArray(bytes)
            raf.seek(start * BYTES_PER_FRAME)
            raf.readFully(buffer, 0, bytes)
            val bb = ByteBuffer.wrap(buffer, 0, bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            for (i in 0 until available) {
                left[i] = bb.get()
                right[i] = bb.get()
            }
        }
        for (i in available until count) {
            left[i] = 0f
            right[i] = 0f
        }
    }

    override fun close() = raf.close()

    companion object {
        const val BYTES_PER_FRAME = 8
    }
}

/** Écrit un fichier float32 stéréo entrelacé. */
class FloatPcmWriter(file: File) : StemSink {
    private val out = BufferedOutputStream(FileOutputStream(file), 1 shl 18)
    private var buffer = ByteArray(0)
    var frames = 0L
        private set

    override fun write(left: FloatArray, right: FloatArray, count: Int) {
        if (count <= 0) return
        val bytes = count * FloatPcmFile.BYTES_PER_FRAME
        if (buffer.size < bytes) buffer = ByteArray(bytes)
        val fb = ByteBuffer.wrap(buffer, 0, bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        for (i in 0 until count) {
            fb.put(left[i])
            fb.put(right[i])
        }
        out.write(buffer, 0, bytes)
        frames += count
    }

    override fun close() = out.close()
}

/** Écrit une piste en PCM 16 bits stéréo entrelacé (little-endian), avec écrêtage. */
class Pcm16Writer(val file: File) : StemSink {
    private val out = BufferedOutputStream(FileOutputStream(file), 1 shl 18)
    private var buffer = ByteArray(0)
    var frames = 0L
        private set

    override fun write(left: FloatArray, right: FloatArray, count: Int) {
        if (count <= 0) return
        val bytes = count * BYTES_PER_FRAME
        if (buffer.size < bytes) buffer = ByteArray(bytes)
        var p = 0
        for (i in 0 until count) {
            val l = toShort(left[i])
            val r = toShort(right[i])
            buffer[p++] = (l.toInt() and 0xFF).toByte()
            buffer[p++] = (l.toInt() shr 8).toByte()
            buffer[p++] = (r.toInt() and 0xFF).toByte()
            buffer[p++] = (r.toInt() shr 8).toByte()
        }
        out.write(buffer, 0, bytes)
        frames += count
    }

    override fun close() = out.close()

    private fun toShort(v: Float): Short {
        val s = Math.round(v * 32767f)
        return (if (s > 32767) 32767 else if (s < -32768) -32768 else s).toShort()
    }

    companion object {
        const val BYTES_PER_FRAME = 4
    }
}

/**
 * Fichier PCM 16 bits stéréo lu par accès direct (projeté en mémoire : ne pèse pas sur le tas Java).
 * Au-delà de la fin, et avant le début, on lit du silence.
 */
class Pcm16File(file: File) : PcmSource, Closeable {
    private val raf = RandomAccessFile(file, "r")
    override val frames: Long = file.length() / Pcm16Writer.BYTES_PER_FRAME
    private val shorts = if (frames > 0) {
        raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, frames * Pcm16Writer.BYTES_PER_FRAME)
            .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    } else {
        null
    }

    override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        val k = 1f / 32768f
        for (i in 0 until count) {
            val f = start + i
            if (shorts == null || f < 0 || f >= frames) {
                left[i] = 0f
                right[i] = 0f
            } else {
                val p = (f * 2).toInt()
                left[i] = shorts.get(p) * k
                right[i] = shorts.get(p + 1) * k
            }
        }
    }

    override fun close() = raf.close()
}
