package com.studiotab.app.studio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import com.studiotab.app.player.AttachedTake
import com.studiotab.app.player.ExportTake
import com.studiotab.app.player.MAX_TAKES
import com.studiotab.app.player.PlayerController
import com.studiotab.app.player.PlayerPhase
import com.studiotab.app.player.PlayerState
import com.studiotab.app.player.TakeHost
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.sim.LiveRig
import com.studiotab.engine.ChannelMode
import com.studiotab.engine.Mono16File
import com.studiotab.engine.Pcm16File
import com.studiotab.engine.Pcm16Writer
import com.studiotab.engine.ShiftedSource
import com.studiotab.engine.STUDIO_RATE
import com.studiotab.engine.TakeAmp
import com.studiotab.engine.TakeBuilder
import com.studiotab.engine.TakeTiming
import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.plugpro.PresetCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

data class TakeUi(
    val id: String,
    val name: String,
    val seconds: Int,
    val compensationMs: Int,
    val amp: Boolean,
    /** Calcul de l'ampli en cours. */
    val rendering: Boolean,
)

data class StudioUi(
    /** Le morceau est ouvert dans le lecteur : on peut enregistrer. */
    val ready: Boolean = false,
    val recording: Boolean = false,
    val elapsedMs: Long = 0,
    val peak: Float = 0f,
    /** Une saturation a eu lieu pendant la prise en cours. */
    val clipped: Boolean = false,
    /** Entrée utilisée, en clair. */
    val input: String = "",
    /** Vrai si l'entrée est une interface USB (sinon : micro du téléphone). */
    val usbInput: Boolean = false,
    val channelMode: ChannelMode = ChannelMode.AUTO,
    val takes: List<TakeUi> = emptyList(),
    /** Traitement en cours (« Traitement de la prise… »). */
    val busy: String? = null,
    val message: String? = null,
)

/**
 * Mini studio : enregistre l'instrument branché (interface USB) pendant que le morceau joue, garde la prise à côté du
 * morceau, la recale sur la musique et la fait entendre comme une piste de plus dans le lecteur et dans l'export.
 *
 * La prise est enregistrée « sèche » (le son de l'interface, sans effet). Le simulateur d'ampli de l'appli peut ensuite la
 * traiter après coup, sans toucher à la prise d'origine.
 */
class StudioController(
    private val context: Context,
    private val player: PlayerController,
    private val settings: SettingsRepository,
    private val liveRig: LiveRig,
    private val store: TakeStore,
) : TakeHost {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val lock = Any()
    private val _ui = MutableStateFlow(StudioUi())
    val ui: StateFlow<StudioUi> = _ui

    private class Open(var take: Take, val di: Mono16File, var wet: Pcm16File?, var shifted: ShiftedSource) {
        @Volatile var rendering = false
        fun close() {
            runCatching { di.close() }
            runCatching { wet?.close() }
        }
    }

    private val open = ArrayList<Open>()
    private var base: String? = null

    @Volatile private var stopRequested = false
    @Volatile private var abortReason: String? = null
    private var recordJob: Job? = null

    init {
        scope.launch {
            val mode = runCatching { ChannelMode.valueOf(settings.loadStudioChannel()) }.getOrDefault(ChannelMode.AUTO)
            _ui.update { it.copy(channelMode = mode) }
        }
        refreshInput()
        audio.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refreshInput()
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refreshInput()
            },
            Handler(Looper.getMainLooper()),
        )
        scope.launch {
            player.state.collect { st: PlayerState ->
                val ready = st.phase == PlayerPhase.READY && st.base != null && st.base == base
                _ui.update { if (it.ready == ready) it else it.copy(ready = ready) }
            }
        }
    }

    // ───────────────────────── Entrée ─────────────────────────

    fun refreshInput() {
        val d = pickInput()
        _ui.update { it.copy(input = describe(d), usbInput = d != null && isUsb(d)) }
    }

    private fun isUsb(d: AudioDeviceInfo) = d.type == AudioDeviceInfo.TYPE_USB_DEVICE || d.type == AudioDeviceInfo.TYPE_USB_HEADSET

    private fun pickInput(): AudioDeviceInfo? {
        val ins = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return ins.firstOrNull { isUsb(it) }
            ?: ins.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
            ?: ins.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
    }

    private fun describe(d: AudioDeviceInfo?): String {
        if (d == null) return "Aucune entrée audio trouvée"
        val name = d.productName?.toString().orEmpty()
        return when {
            isUsb(d) -> {
                val n = d.channelCounts.maxOrNull()
                "USB : ${name.ifBlank { "interface audio" }}" + if (n != null && n > 0) " ($n entrée${if (n > 1) "s" else ""})" else ""
            }
            d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Prise casque : $name"
            else -> "Micro du téléphone"
        }
    }

    fun setChannelMode(mode: ChannelMode) {
        _ui.update { it.copy(channelMode = mode) }
        scope.launch { settings.saveStudioChannel(mode.name) }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    private fun say(text: String) = _ui.update { it.copy(message = text) }

    // ───────────────────────── Enregistrement ─────────────────────────

    fun startRecording() {
        val b = base
        val st = player.state.value
        val problem = when {
            recordJob?.isActive == true -> "Un enregistrement est déjà en cours."
            _ui.value.busy != null -> "Patientez : une prise est en cours de traitement."
            b == null || st.phase != PlayerPhase.READY || st.base != b -> "Ouvrez d'abord le morceau dans le lecteur."
            liveRig.ui.value.running -> "Arrêtez d'abord le simulateur d'ampli : il utilise la même entrée audio."
            player.speedNow != 1f -> "On n'enregistre qu'à vitesse normale : remettez la vitesse à 100 %."
            player.loopActive -> "Effacez la boucle A-B avant d'enregistrer."
            synchronized(lock) { open.size } >= MAX_TAKES -> "$MAX_TAKES prises au maximum par morceau : supprimez-en une."
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                "Autorisez l'accès au micro pour enregistrer (réglage de l'appli)."
            else -> null
        }
        if (problem != null) {
            say(problem)
            return
        }
        val device = pickInput()
        val opened = device?.let { openRecorder(it) }
        if (device == null || opened == null) {
            say("Impossible d'ouvrir l'entrée audio (appareil occupé ou refusé).")
            return
        }
        stopRequested = false
        abortReason = null
        val id = store.newId()
        val mode = _ui.value.channelMode
        _ui.update { it.copy(recording = true, elapsedMs = 0, peak = 0f, clipped = false, message = null) }
        recordJob = scope.launch(Dispatchers.IO) { recordAndFinish(b!!, id, opened, mode) }
    }

    fun stopRecording() {
        stopRequested = true
    }

    private class Opened(val record: AudioRecord, val rate: Int, val channels: Int)

    private fun openRecorder(device: AudioDeviceInfo): Opened? {
        val rates = device.sampleRates
        val rate = when {
            rates.isEmpty() -> 48000
            48000 in rates -> 48000
            44100 in rates -> 44100
            else -> rates.max()
        }
        val counts = device.channelCounts
        val wantStereo = isUsb(device) && (counts.isEmpty() || counts.any { it >= 2 })
        for (channels in if (wantStereo) listOf(2, 1) else listOf(1)) {
            val mask = if (channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(mask).build()
            val minBuf = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) continue
            val bytes = maxOf(minBuf, rate * channels * 2 / 4)
            for (source in intArrayOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.MIC)) {
                val r = try {
                    AudioRecord.Builder().setAudioSource(source).setAudioFormat(format).setBufferSizeInBytes(bytes).build()
                } catch (_: UnsupportedOperationException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
                if (r != null && r.state == AudioRecord.STATE_INITIALIZED) {
                    r.preferredDevice = device
                    return Opened(r, rate, channels)
                }
                r?.release()
            }
        }
        return null
    }

    private suspend fun recordAndFinish(base: String, id: String, o: Opened, mode: ChannelMode) {
        val raw = store.rawFile(base, id)
        raw.parentFile?.mkdirs()
        val audibleAt = ArrayList<Long>()
        val capturedAt = ArrayList<Long>()
        var peakAll = 0f
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val block = o.rate / 50 // 20 ms
            val samples = ShortArray(block * o.channels)
            val bytes = ByteArray(samples.size * 2)
            var captured = 0L
            var prevAudible = -1L
            var prevCaptured = 0L
            var started = false
            var tick = 0
            var clipped = false
            var peakShown = 0f
            BufferedOutputStream(FileOutputStream(raw), 1 shl 18).use { out ->
                o.record.startRecording()
                player.play()
                while (!stopRequested) {
                    val n = o.record.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
                    if (n < 0) {
                        abort("Lecture de l'entrée audio interrompue (code $n).")
                        break
                    }
                    if (n == 0) continue
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples, 0, n)
                    out.write(bytes, 0, n * 2)
                    captured += n / o.channels
                    var peak = 0
                    for (i in 0 until n) {
                        val a = abs(samples[i].toInt())
                        if (a > peak) peak = a
                    }
                    val p = peak / 32768f
                    if (p > peakAll) peakAll = p
                    if (p >= CLIP_LEVEL) clipped = true
                    peakShown = maxOf(p, peakShown * 0.92f)

                    when {
                        player.speedNow != 1f -> { abort("La vitesse a changé : enregistrement arrêté."); break }
                        player.loopActive -> { abort("Boucle A-B posée : enregistrement arrêté."); break }
                    }
                    val playing = player.state.value.playing
                    val audible = player.audiblePosition() ?: break
                    if (playing) started = true
                    if (playing && audible > 0) {
                        if (prevAudible > 0) {
                            val expected = TakeTiming.toSong(captured - prevCaptured, o.rate)
                            if (abs((audible - prevAudible) - expected) > JUMP_FRAMES) {
                                abort("Saut dans le morceau : enregistrement arrêté.")
                                break
                            }
                        }
                        audibleAt += audible
                        capturedAt += captured
                        prevAudible = audible
                        prevCaptured = captured
                    } else if (started && !playing) {
                        break // pause, ou fin du morceau
                    }
                    if (++tick % 3 == 0) {
                        val elapsed = captured * 1000 / o.rate
                        _ui.update { it.copy(elapsedMs = elapsed, peak = peakShown, clipped = clipped) }
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Enregistrement interrompu", e)
            abort(e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching { o.record.stop() }
            o.record.release()
            if (player.state.value.playing) player.pause()
            _ui.update { it.copy(recording = false, peak = 0f) }
        }

        val reason = abortReason
        if (reason != null) {
            raw.delete()
            say(reason)
            return
        }
        _ui.update { it.copy(busy = "Traitement de la prise…") }
        try {
            val start = TakeTiming.startFrame(audibleAt.toLongArray(), capturedAt.toLongArray(), o.rate)
            if (start == null) {
                say("La musique n'a pas démarré pendant l'enregistrement : prise abandonnée.")
                return
            }
            val di = store.diFile(base, id)
            di.delete()
            val result = TakeBuilder.build(raw, o.channels, o.rate, mode, di)
            if (result.frames < STUDIO_RATE / 2) {
                di.delete()
                say("Prise trop courte : ignorée.")
                return
            }
            val comp = settings.loadStudioCompensation().coerceIn(TakeStore.MIN_COMP_MS, TakeStore.MAX_COMP_MS)
            val existing = synchronized(lock) { open.map { it.take } }
            val take = Take(
                id = id,
                name = store.nextName(existing),
                startFrame = start,
                compensationMs = comp,
                amp = false,
                volume = 1f,
                muted = false,
                createdAt = System.currentTimeMillis(),
                channel = result.channels.name.lowercase(),
            )
            store.save(base, take)
            synchronized(lock) {
                if (this.base == base) {
                    open += openTake(base, take)
                    reattach()
                }
            }
            publish()
            say(
                when {
                    result.peak >= CLIP_LEVEL -> "${take.name} enregistrée, mais elle sature : baissez le gain de l'interface et refaites-la."
                    result.peak < QUIET_LEVEL -> "${take.name} est presque silencieuse : vérifiez le gain de l'interface et le canal choisi."
                    else -> "${take.name} enregistrée. Écoutez-la et réglez le décalage si elle est en avance ou en retard."
                },
            )
        } catch (e: Throwable) {
            Log.e(TAG, "Traitement de la prise impossible", e)
            say("Prise impossible à enregistrer : ${e.message ?: e.javaClass.simpleName}")
        } finally {
            raw.delete()
            _ui.update { it.copy(busy = null) }
        }
    }

    private fun abort(reason: String) {
        if (abortReason == null) abortReason = reason
        stopRequested = true
    }

    // ───────────────────────── Prises ─────────────────────────

    private fun openTake(base: String, take: Take): Open {
        val di = Mono16File(store.diFile(base, take.id))
        val ampFile = store.ampFile(base, take.id)
        val wet = if (take.amp && ampFile.exists()) Pcm16File(ampFile) else null
        val shifted = ShiftedSource(wet ?: di).also { it.shift = TakeTiming.shift(take.startFrame, take.compensationMs) }
        return Open(if (take.amp && wet == null) take.copy(amp = false) else take, di, wet, shifted)
    }

    /** Relie toutes les prises ouvertes aux emplacements du lecteur. À appeler sous [lock]. */
    private fun reattach() {
        player.attachTakes(open.map { AttachedTake(it.take.name, it.shifted, it.take.volume, it.take.muted) })
    }

    private fun publish() {
        val list = synchronized(lock) {
            open.map {
                TakeUi(it.take.id, it.take.name, (it.di.frames / STUDIO_RATE).toInt(), it.take.compensationMs, it.take.amp, it.rendering)
            }
        }
        _ui.update { it.copy(takes = list) }
    }

    /** Recopie les volumes et muets du mélangeur dans les prises (avant de changer leur nombre). À appeler sous [lock]. */
    private fun syncMixFromPlayer() {
        val mix = player.takeMix()
        open.forEachIndexed { i, o -> mix.getOrNull(i)?.let { (v, m) -> o.take = o.take.copy(volume = v, muted = m) } }
    }

    fun setCompensation(id: String, ms: Int) {
        val b = base ?: return
        val value = ms.coerceIn(TakeStore.MIN_COMP_MS, TakeStore.MAX_COMP_MS)
        val take = synchronized(lock) {
            val o = open.firstOrNull { it.take.id == id } ?: return
            o.take = o.take.copy(compensationMs = value)
            o.shifted.shift = TakeTiming.shift(o.take.startFrame, value)
            o.take
        }
        publish()
        scope.launch(Dispatchers.IO) {
            store.save(b, take)
            settings.saveStudioCompensation(value) // les prochaines prises reprennent ce réglage
        }
    }

    fun nudgeCompensation(id: String, deltaMs: Int) {
        val current = synchronized(lock) { open.firstOrNull { it.take.id == id }?.take?.compensationMs } ?: return
        setCompensation(id, current + deltaMs)
    }

    fun setAmp(id: String, on: Boolean) {
        val b = base ?: return
        val o = synchronized(lock) { open.firstOrNull { it.take.id == id } } ?: return
        if (o.rendering) return
        if (!on) {
            synchronized(lock) {
                val index = open.indexOf(o)
                o.take = o.take.copy(amp = false)
                val shift = o.shifted.shift
                o.shifted = ShiftedSource(o.di).also { it.shift = shift }
                if (index >= 0) player.setTakeSource(index, o.shifted)
                o.wet?.let { w -> runCatching { w.close() } }
                o.wet = null
                store.ampFile(b, id).delete()
            }
            publish()
            scope.launch(Dispatchers.IO) { store.save(b, o.take) }
            return
        }
        o.rendering = true
        publish()
        scope.launch(Dispatchers.IO) {
            try {
                val preset = settings.loadSimPreset()?.let(PresetCodec::decode) ?: PlugProPreset.defaults()
                val gain = settings.loadSimInputGain().toDouble()
                val target = store.ampFile(b, id)
                val tmp = File(target.path + ".tmp")
                Pcm16Writer(tmp).use { TakeAmp.render(o.di, preset, gain, it) }
                target.delete()
                if (!tmp.renameTo(target)) error("Écriture impossible.")
                synchronized(lock) {
                    val index = open.indexOf(o)
                    if (index < 0 || this@StudioController.base != b) {
                        target.delete()
                        return@launch
                    }
                    val wet = Pcm16File(target)
                    val shift = o.shifted.shift
                    o.wet = wet
                    o.take = o.take.copy(amp = true)
                    o.shifted = ShiftedSource(wet).also { it.shift = shift }
                    player.setTakeSource(index, o.shifted)
                }
                store.save(b, o.take)
            } catch (e: Throwable) {
                Log.e(TAG, "Ampli impossible", e)
                say("Ampli impossible : ${e.message ?: e.javaClass.simpleName}")
            } finally {
                o.rendering = false
                publish()
            }
        }
    }

    fun delete(id: String) {
        val b = base ?: return
        synchronized(lock) {
            val index = open.indexOfFirst { it.take.id == id }
            if (index < 0) return
            syncMixFromPlayer()
            val o = open.removeAt(index)
            reattach()
            o.close()
            store.delete(b, id)
        }
        publish()
    }

    // ───────────────────────── Lien avec le lecteur ─────────────────────────

    override fun onLoaded(base: String) {
        synchronized(lock) {
            closeAll()
            this.base = base
            store.cleanup(base)
            for (take in store.list(base).take(MAX_TAKES)) {
                try {
                    open += openTake(base, take)
                } catch (e: Exception) {
                    Log.w(TAG, "Prise illisible : ${take.id}", e)
                }
            }
            reattach()
        }
        publish()
        _ui.update { it.copy(ready = true, message = null) }
    }

    override fun onUnloaded() {
        if (recordJob?.isActive == true) abort("Morceau fermé : prise abandonnée.")
        synchronized(lock) {
            closeAll()
            base = null
        }
        _ui.update { it.copy(ready = false, takes = emptyList()) }
    }

    private fun closeAll() {
        open.forEach { it.close() }
        open.clear()
    }

    override fun onMixChanged(volumes: List<Float>, muted: List<Boolean>) {
        val b = base ?: return
        val changed = ArrayList<Take>()
        synchronized(lock) {
            open.forEachIndexed { i, o ->
                val v = volumes.getOrNull(i) ?: return@forEachIndexed
                val m = muted.getOrNull(i) ?: return@forEachIndexed
                if (o.take.volume != v || o.take.muted != m) {
                    o.take = o.take.copy(volume = v, muted = m)
                    changed += o.take
                }
            }
        }
        if (changed.isNotEmpty()) scope.launch(Dispatchers.IO) { changed.forEach { store.save(b, it) } }
    }

    override fun openForExport(base: String): List<ExportTake> = synchronized(lock) {
        if (this.base != base) return emptyList()
        open.map { o ->
            val di = Mono16File(store.diFile(base, o.take.id))
            val wet = if (o.take.amp) store.ampFile(base, o.take.id).takeIf { it.exists() }?.let { Pcm16File(it) } else null
            val shifted = ShiftedSource(wet ?: di).also { it.shift = o.shifted.shift }
            ExportTake(shifted, java.io.Closeable { runCatching { di.close() }; runCatching { wet?.close() } })
        }
    }

    private companion object {
        const val TAG = "StudioTab-Studio"
        const val CLIP_LEVEL = 0.985f
        const val QUIET_LEVEL = 0.01f

        /** Écart toléré entre l'avance du morceau et celle de la capture, entre deux blocs (0,5 s) : au-delà, c'est un saut. */
        const val JUMP_FRAMES = 22050L
    }
}
