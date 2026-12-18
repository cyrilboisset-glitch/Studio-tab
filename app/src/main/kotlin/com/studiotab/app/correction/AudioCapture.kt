package com.studiotab.app.correction

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs

/** Enregistre quelques dizaines de secondes de l'entrée choisie (interface USB, Plug Pro en USB-C…) en mono flottant. */
class AudioCapture(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    val sampleRate: Int get() = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000

    /**
     * Enregistre jusqu'à [seconds] secondes, ou jusqu'à ce que [shouldStop] devienne vrai (le début est alors conservé).
     * [onProgress] reçoit la durée écoulée et la crête récente (0..1).
     */
    suspend fun record(
        device: AudioDeviceInfo?,
        seconds: Int,
        shouldStop: () -> Boolean = { false },
        onProgress: (elapsed: Double, peak: Float) -> Unit,
    ): FloatArray = withContext(Dispatchers.IO) {
        val rate = sampleRate
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val minBytes = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        fun open(source: Int) = AudioRecord.Builder().setAudioSource(source).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBytes, rate * 4 / 4)).build()
        var rec = try { open(MediaRecorder.AudioSource.UNPROCESSED) } catch (_: UnsupportedOperationException) { null }
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
            rec?.release()
            rec = open(MediaRecorder.AudioSource.MIC)
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IOException("Entrée audio indisponible (permission refusée ou appareil occupé).")
        }
        if (device != null) rec.preferredDevice = device
        val out = FloatArray(seconds * rate)
        var pos = 0
        val chunk = FloatArray(rate / 10)
        try {
            rec.startRecording()
            while (pos < out.size && currentCoroutineContext().isActive && !shouldStop()) {
                val n = rec.read(chunk, 0, minOf(chunk.size, out.size - pos), AudioRecord.READ_BLOCKING)
                if (n < 0) throw IOException("Lecture de l'entrée audio interrompue (code $n).")
                System.arraycopy(chunk, 0, out, pos, n)
                pos += n
                var peak = 0f
                for (i in 0 until n) peak = maxOf(peak, abs(chunk[i]))
                onProgress(pos.toDouble() / rate, peak)
            }
        } finally {
            try { rec.stop() } catch (_: IllegalStateException) {}
            rec.release()
        }
        out.copyOf(pos)
    }
}
