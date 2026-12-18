package com.studiotab.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.studiotab.engine.FloatPcmWriter
import com.studiotab.engine.Pcm16Writer
import com.studiotab.engine.StemSink
import com.studiotab.engine.Htdemucs
import com.studiotab.engine.SeparationCancelled
import com.studiotab.engine.StreamResampler
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Décode n'importe quel fichier audio géré par Android (MP3, FLAC, M4A/AAC, OGG, Opus, WAV…) vers un fichier brut
 * float32 stéréo 44,1 kHz, le format attendu par le modèle.
 */
class AudioDecoder(private val context: Context) {

    /** [peak] : plus forte valeur absolue décodée (0 = silence total) ; [floatOutput] : le décodeur a rendu des flottants. */
    class Result(val frames: Long, val sourceRate: Int, val sourceChannels: Int, val peak: Float, val invalid: Long, val floatOutput: Boolean) {
        val durationMs: Long get() = frames * 1000 / Htdemucs.SAMPLE_RATE
    }

    /** Tableau extensible de flottants. */
    private class Floats {
        var data = FloatArray(1 shl 14)
        var size = 0
        fun append(src: FloatArray, count: Int) {
            if (size + count > data.size) data = data.copyOf(maxOf(data.size * 2, size + count))
            System.arraycopy(src, 0, data, size, count)
            size += count
        }
    }

    fun decode(uri: Uri, outFile: File, onProgress: (Float) -> Unit, isCancelled: () -> Boolean, preferFloat: Boolean = false, pcm16: Boolean = false): Result {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        // Pour le lecteur on garde du 16 bits (2 fois plus léger) ; pour le modèle d'IA, des flottants.
        val writer: StemSink = if (pcm16) Pcm16Writer(outFile) else FloatPcmWriter(outFile)
        var framesWritten = 0L
        try {
            extractor.setDataSource(context, uri, null)
            var track = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    track = i
                    break
                }
            }
            if (track < 0) throw IOException("Aucune piste audio dans ce fichier.")
            extractor.selectTrack(track)
            val inFormat = extractor.getTrackFormat(track)
            val mime = inFormat.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (inFormat.containsKey(MediaFormat.KEY_DURATION)) inFormat.getLong(MediaFormat.KEY_DURATION) else 0L

            codec = createStartedDecoder(mime, inFormat, preferFloat)

            var rate = inFormat.intOr(MediaFormat.KEY_SAMPLE_RATE, Htdemucs.SAMPLE_RATE)
            var channels = inFormat.intOr(MediaFormat.KEY_CHANNEL_COUNT, 2)
            var encoding = AudioFormat.ENCODING_PCM_16BIT

            var resL: StreamResampler? = null
            var resR: StreamResampler? = null
            val outL = Floats()
            val outR = Floats()
            var inL = FloatArray(0)
            var inR = FloatArray(0)

            var peak = 0f
            var invalid = 0L
            fun flushPairs() {
                val n = minOf(outL.size, outR.size)
                if (n > 0) {
                    for (i in 0 until n) {
                        val l = outL.data[i]
                        val r = outR.data[i]
                        if (!l.isFinite() || !r.isFinite()) {
                            invalid++
                            outL.data[i] = 0f
                            outR.data[i] = 0f
                            continue
                        }
                        val a = maxOf(kotlin.math.abs(l), kotlin.math.abs(r))
                        if (a > peak) peak = a
                    }
                    writer.write(outL.data, outR.data, n)
                    framesWritten += n
                    outL.size = 0
                    outR.size = 0
                }
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (isCancelled()) throw SeparationCancelled()
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(idx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    out >= 0 -> {
                        if (info.size > 0) {
                            if (resL == null) {
                                resL = StreamResampler(rate, Htdemucs.SAMPLE_RATE)
                                resR = StreamResampler(rate, Htdemucs.SAMPLE_RATE)
                            }
                            val buf = codec.getOutputBuffer(out)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.order(ByteOrder.LITTLE_ENDIAN)
                            val bytesPer = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                            val frames = info.size / (bytesPer * channels)
                            if (inL.size < frames) {
                                inL = FloatArray(frames)
                                inR = FloatArray(frames)
                            }
                            readFrames(buf, encoding, channels, frames, inL, inR)
                            resL!!.process(inL, frames) { a, c -> outL.append(a, c) }
                            resR!!.process(inR, frames) { a, c -> outR.append(a, c) }
                            flushPairs()
                            if (durationUs > 0) onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                        }
                        codec.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        rate = f.intOr(MediaFormat.KEY_SAMPLE_RATE, rate)
                        channels = f.intOr(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        encoding = f.intOr(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        if (encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT) {
                            throw IOException("Format PCM non pris en charge ($encoding).")
                        }
                    }
                }
            }
            resL?.finish { a, c -> outL.append(a, c) }
            resR?.finish { a, c -> outR.append(a, c) }
            flushPairs()

            if (framesWritten == 0L) throw IOException("Le fichier ne contient aucun son décodable.")
            return Result(framesWritten, rate, channels, peak, invalid, encoding == AudioFormat.ENCODING_PCM_FLOAT)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            extractor.release()
            writer.close()
        }
    }

    /** Demande une sortie en flottants ; si le décodeur refuse, on retombe sur le 16 bits par défaut. */
    private fun createStartedDecoder(mime: String, inFormat: MediaFormat, preferFloat: Boolean): MediaCodec {
        if (preferFloat) try {
            val format = MediaFormat(inFormat)
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
            val c = MediaCodec.createDecoderByType(mime)
            try {
                c.configure(format, null, null, 0)
                c.start()
                return c
            } catch (e: Exception) {
                c.release()
            }
        } catch (_: Exception) {
        }
        val c = MediaCodec.createDecoderByType(mime)
        c.configure(inFormat, null, null, 0)
        c.start()
        return c
    }

    /** Convertit des échantillons entrelacés en deux canaux (mono → dupliqué, multicanal → les deux premiers). */
    private fun readFrames(buf: ByteBuffer, encoding: Int, channels: Int, frames: Int, left: FloatArray, right: FloatArray) {
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val fb = buf.asFloatBuffer()
            for (i in 0 until frames) {
                val l = fb.get()
                left[i] = l
                right[i] = if (channels >= 2) fb.get() else l
                for (c in 2 until channels) fb.get()
            }
        } else {
            val sb = buf.asShortBuffer()
            val k = 1f / 32768f
            for (i in 0 until frames) {
                val l = sb.get() * k
                left[i] = l
                right[i] = if (channels >= 2) sb.get() * k else l
                for (c in 2 until channels) sb.get()
            }
        }
    }

    private fun MediaFormat.intOr(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}
