package com.studiotab.app.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import com.studiotab.app.audio.AudioRouting
import com.studiotab.engine.Htdemucs
import com.studiotab.engine.PlayerCore

/**
 * Envoie le son de [PlayerCore] à la carte son (AudioTrack, flottants stéréo 44,1 kHz) depuis un thread dédié.
 * La mise en pause et la reprise se font en fondu pour éviter les claquements.
 */
class AudioEngine(val core: PlayerCore, private val routing: AudioRouting? = null) {
    private val track: AudioTrack
    private val thread: Thread
    private val wake = Object()

    /** Réapplique la sortie voulue quand un appareil audio apparaît ou disparaît, ou quand le réglage change. */
    private val reroute: () -> Unit = { routing?.applyTo(track) }

    @Volatile private var wantPlay = false
    @Volatile private var running = true
    @Volatile private var failure: String? = null

    // Comptabilité des échantillons envoyés / réellement joués (pour connaître la position audible).
    @Volatile private var framesWritten = 0L
    @Volatile private var headBase = 0L

    init {
        val minBytes = AudioTrack.getMinBufferSize(Htdemucs.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        // Un tampon d'environ 0,4 s : le calcul de l'étirement temporel peut avoir des à-coups.
        val bytes = maxOf(minBytes, BUFFER_FRAMES * 8)
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    // Ni une diffusion d'écran ni une autre appli ne peuvent capter ce son : il ne sort que par la sortie choisie.
                    .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(Htdemucs.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        routing?.applyTo(track)
        routing?.addListener(reroute)
        thread = Thread({ loop() }, "studiotab-audio").also { it.start() }
    }

    val error: String? get() = failure
    val isPlaying: Boolean get() = wantPlay

    fun play() = signal(true)
    fun pause() = signal(false)

    private fun signal(play: Boolean) {
        wantPlay = play
        synchronized(wake) { wake.notifyAll() }
    }

    /** Échantillons déjà envoyés à la carte son mais pas encore joués. */
    fun queuedFrames(): Long {
        val head = (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - headBase
        return (framesWritten - head).coerceIn(0L, BUFFER_FRAMES.toLong() * 2)
    }

    /** Position réellement audible, en échantillons. */
    fun audiblePosition(): Long = (core.position - (queuedFrames() * core.speed).toLong()).coerceAtLeast(0L)

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val left = FloatArray(BLOCK)
        val right = FloatArray(BLOCK)
        val inter = FloatArray(BLOCK * 2)
        var playing = false
        try {
            while (running) {
                if (wantPlay != playing) {
                    if (wantPlay) startPlaying() else stopPlaying()
                    playing = wantPlay
                }
                if (!playing) {
                    synchronized(wake) { if (running && wantPlay == playing) wake.wait(200) }
                    continue
                }
                core.render(left, right, BLOCK)
                for (i in 0 until BLOCK) {
                    inter[2 * i] = left[i]
                    inter[2 * i + 1] = right[i]
                }
                val n = track.write(inter, 0, BLOCK * 2, AudioTrack.WRITE_BLOCKING)
                if (n < 0) {
                    failure = "carte son : erreur $n"
                    break
                }
                framesWritten += n / 2
            }
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
        }
    }

    private fun startPlaying() {
        track.setVolume(0f)
        track.play()
        fade(0f, 1f)
    }

    private fun stopPlaying() {
        fade(1f, 0f)
        core.cancelCountIn()
        // On revient à la position réellement entendue : le tampon non joué est jeté.
        val queued = queuedFrames()
        track.pause()
        track.flush()
        headBase = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        framesWritten = 0L
        // Fin du morceau : on ne recule pas (le lecteur revient au début lui-même).
        if (!core.ended) core.seek((core.position - (queued * core.speed).toLong()).coerceAtLeast(0L))
        track.setVolume(1f)
    }

    private fun fade(from: Float, to: Float) {
        for (i in 1..FADE_STEPS) {
            track.setVolume(from + (to - from) * i / FADE_STEPS)
            Thread.sleep(2)
        }
    }

    fun release() {
        running = false
        signal(false)
        routing?.removeListener(reroute)
        try { thread.join(1000) } catch (_: InterruptedException) {}
        try { track.stop() } catch (_: Exception) {}
        track.release()
    }

    private companion object {
        const val BLOCK = 2048
        const val BUFFER_FRAMES = 16384
        const val FADE_STEPS = 10
    }
}
