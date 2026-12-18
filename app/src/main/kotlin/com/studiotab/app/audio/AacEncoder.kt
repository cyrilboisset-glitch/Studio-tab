package com.studiotab.app.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.studiotab.engine.Htdemucs
import com.studiotab.engine.SeparationCancelled
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Encode un fichier PCM 16 bits stéréo en M4A (AAC-LC). Android n'a pas d'encodeur MP3 :
 * l'AAC à 256 kb/s est de meilleure qualité qu'un MP3 de même débit et lu partout.
 */
class AacEncoder {

    fun encode(
        pcm16: File,
        out: File,
        bitrate: Int = BITRATE,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ) {
        val rate = Htdemucs.SAMPLE_RATE
        val totalFrames = pcm16.length() / BYTES_PER_FRAME
        if (totalFrames == 0L) throw IOException("Piste vide.")

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, Htdemucs.CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        val input = RandomAccessFile(pcm16, "r")
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var track = -1

            val info = MediaCodec.BufferInfo()
            var framesFed = 0L
            var inputDone = false
            var outputDone = false
            var scratch = ByteArray(0)

            while (!outputDone) {
                if (isCancelled()) throw SeparationCancelled()
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        val capacityFrames = buf.capacity() / BYTES_PER_FRAME
                        val remaining = totalFrames - framesFed
                        val frames = minOf(capacityFrames.toLong(), remaining).toInt()
                        val ptsUs = framesFed * 1_000_000L / rate
                        if (frames <= 0) {
                            codec.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val bytes = frames * BYTES_PER_FRAME
                            if (scratch.size < bytes) scratch = ByteArray(bytes)
                            input.readFully(scratch, 0, bytes)
                            buf.clear()
                            buf.put(scratch, 0, bytes)
                            codec.queueInputBuffer(idx, 0, bytes, ptsUs, 0)
                            framesFed += frames
                            onProgress(framesFed.toFloat() / totalFrames)
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxerStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
            }
        } finally {
            input.close()
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    companion object {
        const val BITRATE = 256_000
        private const val BYTES_PER_FRAME = 4
        private const val TIMEOUT_US = 10_000L
    }
}
