package com.studiotab.app.sim

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.sim.AmpSim
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.max

data class RigUi(
    val running: Boolean = false,
    val error: String? = null,
    val inputName: String = "",
    val sampleRate: Int = 0,
    val blockFrames: Int = 0,
    /** Tampons d'entrée + sortie, en ms : une borne basse de la latence, pas la latence réelle. */
    val bufferMs: Double = 0.0,
    val underruns: Int = 0,
    val inPeak: Float = 0f,
    val outPeak: Float = 0f,
    val onBuiltInMic: Boolean = false,
)

/**
 * Entrée audio (micro, interface USB…) → simulateur → sortie, en temps réel, avec l'API audio Java d'Android.
 *
 * Ce n'est PAS la voie de plus faible latence d'Android (Oboe / AAudio en C++) : la latence réelle dépend du téléphone
 * et de la sortie utilisée et n'a pas pu être mesurée ici.
 */
class LiveRig(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val _ui = MutableStateFlow(RigUi())
    val ui: StateFlow<RigUi> = _ui

    @Volatile private var thread: Thread? = null
    @Volatile private var stopRequested = false
    @Volatile private var sim: AmpSim? = null
    @Volatile private var lastPreset: PlugProPreset? = null
    @Volatile var inputGainDb: Double = 0.0
        set(value) { field = value; sim?.inputGainDb = value }

    // Enregistrement de ce qui sort du simulateur (boucle de correction).
    @Volatile private var tap: FloatArray? = null
    @Volatile private var tapPos = 0

    fun inputDevices(): List<AudioDeviceInfo> =
        audio.getDevices(AudioManager.GET_DEVICES_INPUTS).filter {
            it.type in setOf(
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_BUILTIN_MIC,
            )
        }

    fun apply(preset: PlugProPreset) {
        lastPreset = preset
        sim?.setPreset(preset)
    }

    fun start(device: AudioDeviceInfo?, preset: PlugProPreset) {
        if (thread != null) return
        lastPreset = preset
        stopRequested = false
        _ui.value = RigUi(running = true, inputName = device?.let { deviceName(it) } ?: "Entrée par défaut")
        val t = Thread({ run(device) }, "StudioTab-Rig")
        thread = t
        t.start()
    }

    fun stop() {
        stopRequested = true
        thread?.join(1500)
        thread = null
        _ui.update { it.copy(running = false, inPeak = 0f, outPeak = 0f) }
    }

    fun beginTap(seconds: Int, sampleRate: Int) {
        tapPos = 0
        tap = FloatArray(seconds * sampleRate)
    }

    /** Ce qui a été enregistré depuis [beginTap] (peut être incomplet si on l'arrête avant la fin). */
    fun endTap(): FloatArray? {
        val t = tap ?: return null
        tap = null
        return t.copyOf(tapPos.coerceAtMost(t.size))
    }

    val tapSeconds: Double get() = tapPos / max(1, _ui.value.sampleRate).toDouble()

    private fun run(device: AudioDeviceInfo?) {
        var record: AudioRecord? = null
        var track: AudioTrack? = null
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val rate = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
            val block = (audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 192).coerceIn(64, 512)
            val s = AmpSim(rate)
            s.inputGainDb = inputGainDb
            lastPreset?.let { s.setPreset(it) }
            sim = s

            val inFormat = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            val minRec = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val recBytes = max(minRec, block * 4 * 3)
            fun open(source: Int) = AudioRecord.Builder().setAudioSource(source).setAudioFormat(inFormat)
                .setBufferSizeInBytes(recBytes).build()
            record = try { open(MediaRecorder.AudioSource.UNPROCESSED) } catch (_: UnsupportedOperationException) { null }
            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                record?.release()
                record = open(MediaRecorder.AudioSource.MIC)
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) error("Entrée audio indisponible (permission ou appareil occupé).")
            if (device != null) record.preferredDevice = device

            val outFormat = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val minTrack = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build(),
                )
                .setAudioFormat(outFormat)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(max(minTrack, block * 2 * 4 * 4))
                .build()
            var trackFrames = track.setBufferSizeInFrames(block * 2)
            // Sortie : si l'entrée est un appareil USB, on préfère la sortie USB du même appareil.
            if (device != null && (device.type == AudioDeviceInfo.TYPE_USB_DEVICE || device.type == AudioDeviceInfo.TYPE_USB_HEADSET)) {
                audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull { (it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET) && it.productName == device.productName }
                    ?.let { track.preferredDevice = it }
            }

            val builtIn = device == null || device.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
            fun bufferMs(trackFrames: Int) = (trackFrames + recBytes / 4.0 / 3) * 1000.0 / rate
            _ui.update {
                it.copy(sampleRate = rate, blockFrames = block, bufferMs = bufferMs(trackFrames), onBuiltInMic = builtIn)
            }

            val inBuf = FloatArray(block)
            val l = FloatArray(block)
            val r = FloatArray(block)
            val inter = FloatArray(block * 2)
            record.startRecording()
            track.play()
            var lastUnderruns = 0
            var meterTick = 0
            while (!stopRequested) {
                var got = 0
                while (got < block && !stopRequested) {
                    val n = record.read(inBuf, got, block - got, AudioRecord.READ_BLOCKING)
                    if (n < 0) error("Lecture de l'entrée audio interrompue (code $n).")
                    got += n
                }
                if (stopRequested) break
                s.process(inBuf, l, r, block)
                for (i in 0 until block) { inter[2 * i] = l[i]; inter[2 * i + 1] = r[i] }
                val tp = tap
                if (tp != null) {
                    val room = tp.size - tapPos
                    val n = minOf(room, block)
                    if (n > 0) { System.arraycopy(l, 0, tp, tapPos, n); tapPos += n }
                }
                track.write(inter, 0, block * 2, AudioTrack.WRITE_BLOCKING)
                if (++meterTick % 8 == 0) {
                    val under = track.underrunCount
                    if (under > lastUnderruns && trackFrames < track.bufferCapacityInFrames) {
                        trackFrames = track.setBufferSizeInFrames(trackFrames + block) // le tampon grossit tant qu'il y a des à-coups
                    }
                    lastUnderruns = under
                    _ui.update { it.copy(inPeak = s.inputPeak, outPeak = s.outputPeak, underruns = under, bufferMs = bufferMs(trackFrames)) }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Simulateur arrêté", e)
            _ui.update { it.copy(error = e.message ?: e.javaClass.simpleName, running = false) }
        } finally {
            try { record?.stop() } catch (_: IllegalStateException) {}
            record?.release()
            try { track?.stop() } catch (_: IllegalStateException) {}
            track?.release()
            sim = null
            _ui.update { it.copy(running = false) }
            thread = null
        }
    }

    companion object {
        private const val TAG = "StudioTab-Rig"

        fun deviceName(d: AudioDeviceInfo): String {
            val kind = when (d.type) {
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Prise casque"
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Micro du téléphone"
                else -> "Entrée"
            }
            val name = d.productName?.toString().orEmpty()
            return if (name.isBlank() || d.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) kind else "$kind : $name"
        }

        @Suppress("unused")
        private fun peak(x: FloatArray) = x.maxOf { abs(it) }
    }
}
