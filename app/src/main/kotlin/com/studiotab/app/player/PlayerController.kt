package com.studiotab.app.player

import com.studiotab.app.audio.AudioRouting
import com.studiotab.app.audio.OutputMode

import android.content.Context
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.studiotab.app.audio.AacEncoder
import com.studiotab.app.audio.AudioDecoder
import com.studiotab.app.data.library.SongDao
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.MixNaming
import com.studiotab.app.domain.MixSettings
import com.studiotab.app.domain.Naming
import com.studiotab.engine.CountIn
import com.studiotab.engine.Htdemucs
import com.studiotab.engine.Loop
import com.studiotab.engine.practice.Loops
import com.studiotab.engine.practice.NamedLoop
import com.studiotab.engine.Mixer
import com.studiotab.engine.Pcm16File
import com.studiotab.engine.Pcm16Writer
import com.studiotab.engine.PcmSource
import com.studiotab.engine.PlayerCore
import com.studiotab.engine.TakeSlot
import com.studiotab.engine.TempoEstimator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

enum class PlayerPhase { IDLE, PREPARING, READY, ERROR }

/** Nombre maximal de prises gardées par morceau. */
const val MAX_TAKES = 4

data class TrackUi(val name: String, val volume: Float, val muted: Boolean, val solo: Boolean, val take: Boolean = false)

/** Une prise enregistrée, reliée à un emplacement du mélangeur. */
class AttachedTake(val name: String, val source: PcmSource, val volume: Float, val muted: Boolean)

/** Une prise rouverte pour un export (source et fichiers à fermer ensuite). */
class ExportTake(val source: PcmSource, val closer: java.io.Closeable)

/** Ce que le lecteur demande au studio : être prévenu des chargements, des changements de mix, et obtenir les prises pour l'export. */
interface TakeHost {
    fun onLoaded(base: String)
    fun onUnloaded()
    fun onMixChanged(volumes: List<Float>, muted: List<Boolean>)
    fun openForExport(base: String): List<ExportTake>
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val fraction: Float) : ExportState
    data class Done(val fileName: String) : ExportState
    data class Failed(val message: String) : ExportState
}

data class PlayerState(
    val base: String? = null,
    val title: String = "",
    val artist: String = "",
    val phase: PlayerPhase = PlayerPhase.IDLE,
    val progress: Float = 0f,
    /** Tant que le morceau attend son tour de préparation : « En attente (n° 2) ». */
    val waitNote: String? = null,
    val message: String? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val loopStartMs: Long? = null,
    val loopEndMs: Long? = null,
    /** Boucles nommées enregistrées pour ce morceau. */
    val loops: List<NamedLoop> = emptyList(),
    val tracks: List<TrackUi> = emptyList(),
    val export: ExportState = ExportState.Idle,
    /** Le morceau commence par l'instrument retiré : 4 temps de compte à rebours avant le départ. */
    val countInEnabled: Boolean = false,
    /** Tempo du morceau (noires par minute) ; null tant qu'il n'est ni détecté ni saisi. */
    val bpm: Double? = null,
    /** Vrai pendant la détection automatique du tempo. */
    val tempoBusy: Boolean = false,
    /** Temps du compte à rebours actuellement entendu (1 à 4) ; 0 hors compte à rebours. */
    val countBeat: Int = 0,
)

/**
 * Lecteur multipiste : prépare les 6 pistes (décodage vers des fichiers PCM de travail), les mélange en direct
 * (volume, muet, solo), applique vitesse et boucle A-B, et exporte le mélange courant.
 * Vit aussi longtemps que le processus : la lecture continue quand on quitte l'écran ([PlayerService] la garde en vie).
 */
class PlayerController(
    private val context: Context,
    private val settings: SettingsRepository,
    private val storage: StorageRepository,
    private val saf: Saf,
    private val songs: SongDao,
    private val preparation: PreparationManager,
    private val routing: AudioRouting,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    private val names = Naming.STEM_NAMES

    private var loadJob: Job? = null
    private var ticker: Job? = null
    private var saveJob: Job? = null
    private var exportJob: Job? = null
    private var tempoJob: Job? = null
    private val taps = ArrayDeque<Long>()

    private var engine: AudioEngine? = null
    private val takeSlots = List(MAX_TAKES) { TakeSlot() }
    private var takeNames: List<String> = emptyList()
    var takeHost: TakeHost? = null
    /** Appelé quand un morceau arrive à sa fin (hors boucle) : la liste de morceaux s'en sert pour charger le suivant. */
    var onEnded: ((String) -> Unit)? = null
    private var core: PlayerCore? = null
    private var mixer: Mixer? = null
    private var sources: List<Pcm16File> = emptyList()
    private var pcmFiles: List<File> = emptyList()
    private var loopStart: Long? = null
    private var loopEnd: Long? = null

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var focusRequest: AudioFocusRequest? = null

    private fun ms(frames: Long) = frames * 1000 / Htdemucs.SAMPLE_RATE
    private fun frames(ms: Long) = ms * Htdemucs.SAMPLE_RATE / 1000

    // ───────────────────────── Chargement ─────────────────────────

    fun load(base: String) {
        if (_state.value.base == base && _state.value.phase != PlayerPhase.ERROR) return
        unload()
        _state.value = PlayerState(base = base, phase = PlayerPhase.PREPARING)
        loadJob = scope.launch {
            try {
                prepare(base)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Chargement impossible : $base", e)
                releaseAudio()
                _state.update { it.copy(phase = PlayerPhase.ERROR, message = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private suspend fun prepare(base: String) {
        val entity = songs.get(base)
        _state.update { it.copy(title = entity?.title ?: base, artist = entity?.artist.orEmpty()) }

        // Les pistes sont décodées une fois pour toutes par le service de préparation (en arrière-plan, gardées sur le
        // téléphone). Si elles sont déjà prêtes, on ouvre tout de suite ; sinon on attend, sans bloquer le reste de l'appli :
        // quitter l'écran n'interrompt pas la préparation.
        val wanted = preparation.awaitReady(base) { fraction, note ->
            _state.update { it.copy(progress = fraction, waitNote = note) }
        }

        val opened = wanted.map { Pcm16File(it) }
        val mix = Mixer(opened + takeSlots)
        // Les emplacements de prise restent muets tant qu'ils sont vides.
        takeSlots.forEachIndexed { t, slot -> slot.source = null; mix.setMuted(names.size + t, true) }
        takeNames = emptyList()
        val saved = settings.loadMix(base, names.size) ?: MixSettings.default(names.size)
        saved.volumes.forEachIndexed { i, v -> mix.setVolume(i, v) }
        saved.muted.forEachIndexed { i, m -> mix.setMuted(i, m) }
        saved.solo.forEachIndexed { i, s -> mix.setSolo(i, s) }
        mix.snapGains()
        val pc = PlayerCore(mix)
        pc.speed = saved.speed

        sources = opened
        pcmFiles = wanted
        mixer = mix
        core = pc
        loopStart = null
        loopEnd = null
        val savedLoops = settings.loadLoops(base)
        routing.setMode(OutputMode.fromKey(settings.current().audioOutput))
        engine = AudioEngine(pc, routing)

        _state.update {
            it.copy(
                phase = PlayerPhase.READY, progress = 1f, waitNote = null, durationMs = ms(pc.totalFrames), speed = pc.speed,
                tracks = trackStates(), positionMs = 0,
                countInEnabled = saved.countIn, bpm = saved.bpm, loops = savedLoops,
            )
        }
        if (saved.countIn && saved.bpm == null) detectTempo()
        takeHost?.onLoaded(base)
    }

    private fun trackStates(): List<TrackUi> {
        val m = mixer ?: return emptyList()
        val stems = names.mapIndexed { i, n -> TrackUi(n, m.volume(i), m.isMuted(i), m.isSolo(i)) }
        val takes = takeNames.mapIndexed { t, n -> val i = names.size + t; TrackUi(n, m.volume(i), m.isMuted(i), m.isSolo(i), take = true) }
        return stems + takes
    }

    /** Libère tout (lecture arrêtée, fichiers fermés). Les pistes préparées restent sur le téléphone ; une préparation en cours continue. */
    fun unload() {
        loadJob?.cancel()
        exportJob?.cancel()
        tempoJob?.cancel()
        tempoJob = null
        taps.clear()
        stopTicker()
        releaseAudio()
        _state.value = PlayerState()
    }

    fun unloadIf(base: String) {
        if (_state.value.base == base) unload()
    }

    private fun releaseAudio() {
        takeHost?.onUnloaded()
        takeNames = emptyList()
        abandonFocus()
        engine?.release()
        engine = null
        core = null
        mixer = null
        sources.forEach { runCatching { it.close() } }
        sources = emptyList()
        pcmFiles = emptyList()
    }

    // ───────────────────────── Lecture ─────────────────────────

    fun play() {
        val e = engine ?: return
        val pc = core ?: return
        if (!requestFocus()) return
        if (pc.ended) pc.seek(0)
        val st = _state.value
        // La position affichée est à jour même à l'arrêt (après un saut ou la fin du morceau), pas celle du moteur.
        if (st.countInEnabled && st.positionMs <= COUNT_IN_MAX_START_MS) {
            val bpm = st.bpm
            if (bpm != null) {
                // Un temps dure 60/bpm secondes de musique, donc 60/bpm/vitesse secondes réelles quand on ralentit.
                val beat = (Htdemucs.SAMPLE_RATE * 60.0 / bpm / pc.speed).roundToInt().coerceAtLeast(1)
                pc.startCountIn(CountIn(COUNT_IN_BEATS, beat))
            } else {
                _state.update { it.copy(message = "Le tempo n'est pas encore connu : lecture sans compte à rebours.") }
            }
        }
        ContextCompat.startForegroundService(context, Intent(context, PlayerService::class.java))
        e.play()
        _state.update { it.copy(playing = true) }
        startTicker()
    }

    fun pause() {
        val e = engine ?: return
        e.pause()
        _state.update { it.copy(playing = false, countBeat = 0) }
        abandonFocus()
        scope.launch {
            // Laisse le fondu se terminer pour lire la position exacte.
            delay(120)
            refreshPosition()
        }
    }

    fun togglePlay() {
        if (_state.value.playing) pause() else play()
    }

    fun seekToMs(positionMs: Long) {
        val pc = core ?: return
        val target = frames(positionMs.coerceIn(0L, ms(pc.totalFrames)))
        pc.cancelCountIn()
        pc.seek(target)
        _state.update { it.copy(positionMs = ms(target)) }
    }

    fun skipMs(deltaMs: Long) = seekToMs(_state.value.positionMs + deltaMs)

    fun setSpeed(speed: Float) {
        val pc = core ?: return
        pc.speed = speed
        _state.update { it.copy(speed = pc.speed) }
        scheduleSave()
    }

    // ───────────────────────── Pistes ─────────────────────────

    fun setVolume(index: Int, volume: Float) {
        mixer?.setVolume(index, volume)
        _state.update { it.copy(tracks = trackStates()) }
        scheduleSave()
    }

    fun toggleMute(index: Int) {
        val m = mixer ?: return
        m.setMuted(index, !m.isMuted(index))
        _state.update { it.copy(tracks = trackStates()) }
        scheduleSave()
    }

    fun toggleSolo(index: Int) {
        val m = mixer ?: return
        m.setSolo(index, !m.isSolo(index))
        _state.update { it.copy(tracks = trackStates()) }
        scheduleSave()
    }

    // ───────────────────────── Prises du studio ─────────────────────────

    /** Position réellement audible (échantillons du morceau), ou null si rien n'est chargé. */
    fun audiblePosition(): Long? = engine?.audiblePosition()

    val speedNow: Float get() = core?.speed ?: 1f
    val loopActive: Boolean get() = core?.loop != null

    /** Volumes et muets actuels des prises, dans l'ordre des emplacements. */
    fun takeMix(): List<Pair<Float, Boolean>> {
        val m = mixer ?: return emptyList()
        return takeNames.indices.map { m.volume(names.size + it) to m.isMuted(names.size + it) }
    }

    /** Remplace toutes les prises du mélangeur (au plus [MAX_TAKES]) ; les emplacements en trop redeviennent vides et muets. */
    fun attachTakes(takes: List<AttachedTake>) {
        val m = mixer ?: return
        val kept = takes.take(MAX_TAKES)
        takeSlots.forEachIndexed { t, slot ->
            val i = names.size + t
            val take = kept.getOrNull(t)
            slot.source = take?.source
            m.setVolume(i, take?.volume ?: 1f)
            m.setMuted(i, take?.muted ?: true)
            m.setSolo(i, false)
        }
        m.snapGains()
        takeNames = kept.map { it.name }
        _state.update { it.copy(tracks = trackStates()) }
    }

    /** Change la source d'une prise sans toucher à son volume ni à son muet. */
    fun setTakeSource(index: Int, source: PcmSource) {
        takeSlots.getOrNull(index)?.source = source
    }

    // ───────────────────────── Compte à rebours et tempo ─────────────────────────

    fun setCountIn(enabled: Boolean) {
        _state.update { it.copy(countInEnabled = enabled) }
        scheduleSave()
        if (enabled && _state.value.bpm == null && _state.value.phase == PlayerPhase.READY) detectTempo()
    }

    /** Fixe le tempo (noires par minute) ; coupe toute détection en cours. */
    fun setBpm(bpm: Double) {
        tempoJob?.cancel()
        tempoJob = null
        val v = (Math.round(bpm * 10.0) / 10.0).coerceIn(MixSettings.MIN_BPM, MixSettings.MAX_BPM)
        _state.update { it.copy(bpm = v, tempoBusy = false) }
        scheduleSave()
    }

    fun scaleBpm(factor: Double) {
        val b = _state.value.bpm ?: return
        setBpm(b * factor)
    }

    fun nudgeBpm(delta: Double) {
        val b = _state.value.bpm ?: return
        setBpm(b + delta)
    }

    /** Tempo au doigt : au moins 3 appuis ; on repart de zéro après 2,5 s sans appui. Tient compte de la vitesse choisie. */
    fun tapTempo() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (taps.isNotEmpty() && now - taps.last() > TAP_RESET_MS) taps.clear()
        taps.addLast(now)
        while (taps.size > TAP_KEEP) taps.removeFirst()
        if (taps.size >= 3) {
            val avg = (taps.last() - taps.first()).toDouble() / (taps.size - 1)
            if (avg > 0) setBpm(60_000.0 / avg / _state.value.speed)
        }
    }

    /** Détecte le tempo sur la batterie et la basse (ou sur tout le mélange si elles sont muettes), en arrière-plan. */
    fun detectTempo() {
        if (tempoJob?.isActive == true) return
        val opened = sources
        if (opened.size != names.size) return
        val base = _state.value.base
        _state.update { it.copy(tempoBusy = true) }
        tempoJob = scope.launch(Dispatchers.Default) {
            val drums = names.indexOf("batterie")
            val bass = names.indexOf("basse")
            val estimate = TempoEstimator.estimate(listOf(opened[drums] to 1f, opened[bass] to 0.6f), cancelled = { !isActive })
                ?: TempoEstimator.estimate(opened.map { it to 1f }, cancelled = { !isActive })
            if (!isActive || _state.value.base != base) return@launch
            _state.update {
                it.copy(
                    tempoBusy = false,
                    bpm = estimate?.bpm ?: it.bpm,
                    message = if (estimate == null) "Tempo non détecté : saisissez-le avec « Taper le tempo »." else it.message,
                )
            }
            if (estimate != null) scheduleSave()
        }
    }

    // ───────────────────────── Boucle A-B ─────────────────────────

    fun setLoopStart() {
        val pos = currentFrames() ?: return
        loopStart = pos
        if ((loopEnd ?: Long.MAX_VALUE) <= pos) loopEnd = null
        applyLoop("Point A posé. Posez maintenant le point B.")
    }

    fun setLoopEnd() {
        val pos = currentFrames() ?: return
        val a = loopStart
        if (a == null || pos <= a + MIN_LOOP_FRAMES) {
            _state.update { it.copy(message = "Posez d'abord le point A, puis le point B un peu plus loin.") }
            return
        }
        loopEnd = pos
        applyLoop(null)
    }

    fun clearLoop() {
        loopStart = null
        loopEnd = null
        applyLoop(null)
    }

    private fun applyLoop(message: String?) {
        val a = loopStart
        val b = loopEnd
        core?.loop = if (a != null && b != null && b > a) Loop(a, b) else null
        _state.update { it.copy(loopStartMs = a?.let(::ms), loopEndMs = b?.let(::ms), message = message) }
    }

    // ───────────────────────── Boucles nommées ─────────────────────────

    /** Garde la boucle A-B en cours sous [name] ; une boucle du même nom est remplacée. */
    fun saveLoop(name: String) {
        val st = _state.value
        val a = st.loopStartMs
        val b = st.loopEndMs
        if (st.base == null || a == null || b == null) return
        val updated = Loops.put(st.loops, name, a, b)
        if (updated == null) {
            _state.update { it.copy(message = "Boucle non enregistrée : nom vide, ou ${Loops.MAX_LOOPS} boucles déjà gardées.") }
            return
        }
        storeLoops(st.base, updated, "Boucle « ${name.trim().take(Loops.MAX_NAME)} » enregistrée.")
    }

    fun deleteLoop(name: String) {
        val st = _state.value
        val base = st.base ?: return
        storeLoops(base, Loops.remove(st.loops, name), "Boucle « $name » supprimée.")
    }

    private fun storeLoops(base: String, loops: List<NamedLoop>, done: String) {
        _state.update { it.copy(loops = loops, message = done) }
        scope.launch { settings.saveLoops(base, loops) }
    }

    /** Pose les points A et B d'une boucle enregistrée et saute à son début. */
    fun useLoop(loop: NamedLoop) {
        val pc = core ?: return
        val a = frames(loop.startMs).coerceIn(0L, pc.totalFrames)
        val b = frames(loop.endMs).coerceIn(0L, pc.totalFrames)
        if (b <= a + MIN_LOOP_FRAMES) return
        loopStart = a
        loopEnd = b
        applyLoop(null)
        seekToMs(ms(a))
    }

    fun nextLoop() {
        val st = _state.value
        val next = Loops.next(st.loops, st.loopStartMs, st.loopEndMs)
        if (next == null) _state.update { it.copy(message = "Aucune boucle enregistrée pour ce morceau.") } else useLoop(next)
    }

    /** Un seul bouton pour la pédale : pose A, puis B, puis efface la boucle. */
    fun cycleLoopPoint() {
        when {
            core == null -> Unit
            loopStart == null -> setLoopStart()
            loopEnd == null -> setLoopEnd()
            else -> clearLoop()
        }
    }

    /** Retour au début de la boucle en cours, ou du morceau sans boucle. */
    fun restart() {
        val st = _state.value
        seekToMs(if (st.loopStartMs != null && st.loopEndMs != null) st.loopStartMs else 0L)
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun currentFrames(): Long? = engine?.audiblePosition()

    // ───────────────────────── Position ─────────────────────────

    private fun refreshPosition() {
        val e = engine ?: return
        val beat = currentCountBeat()
        _state.update { it.copy(positionMs = ms(e.audiblePosition()), countBeat = beat) }
    }

    /** Temps du compte à rebours réellement entendu (en tenant compte de ce qui attend encore dans la carte son). */
    private fun currentCountBeat(): Int {
        val pc = core ?: return 0
        val e = engine ?: return 0
        val ci = pc.countIn ?: return 0
        return ci.beatAt((pc.countFramesDone - e.queuedFrames()).coerceAtLeast(0L))
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (true) {
                val e = engine ?: break
                val pc = core ?: break
                refreshPosition()
                e.error?.let { err ->
                    _state.update { it.copy(playing = false, message = "Lecture interrompue : $err") }
                    e.pause()
                    break
                }
                if (pc.ended && e.queuedFrames() <= 0L) {
                    // Fin du morceau : on s'arrête et on revient au début.
                    pause()
                    delay(300)
                    pc.seek(0)
                    _state.update { it.copy(positionMs = 0) }
                    _state.value.base?.let { ended -> scope.launch(Dispatchers.Main) { onEnded?.invoke(ended) } }
                    break
                }
                if (!_state.value.playing) break
                delay(if (_state.value.countBeat > 0) 40 else 100)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    // ───────────────────────── Focus audio ─────────────────────────

    private fun requestFocus(): Boolean {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause()
            }
            .build()
        focusRequest = request
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    // ───────────────────────── Mémorisation du mélange ─────────────────────────

    private fun scheduleSave() {
        val base = _state.value.base ?: return
        val m = mixer ?: return
        val pc = core ?: return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(500)
            settings.saveMix(
                base,
                MixSettings(
                    names.indices.map { m.volume(it) }, names.indices.map { m.isMuted(it) },
                    names.indices.map { m.isSolo(it) }, pc.speed,
                    countIn = _state.value.countInEnabled, bpm = _state.value.bpm,
                ),
            )
            val takeIdx = takeNames.indices.map { names.size + it }
            if (takeIdx.isNotEmpty()) takeHost?.onMixChanged(takeIdx.map { m.volume(it) }, takeIdx.map { m.isMuted(it) })
        }
    }

    // ───────────────────────── Export ─────────────────────────

    /** Enregistre le mélange courant (volumes, muets, solo ; vitesse normale) dans « 3 Backing tracks ». */
    fun export() {
        val base = _state.value.base ?: return
        val live = mixer ?: return
        if (exportJob?.isActive == true) return

        val audible = names.indices.map { live.targetGain(it) > 0f }
        val anySolo = names.indices.any { live.isSolo(it) }
        val takeIdx = takeNames.indices.map { names.size + it }
        val takeHeard = takeIdx.any { live.targetGain(it) > 0f }
        val stemLabel = MixNaming.label(names, audible, anySolo, names.indices.all { live.volume(it) == 1f })
        val label = when {
            stemLabel == null && takeHeard -> "ma prise seule"
            stemLabel != null && takeHeard -> "$stemLabel avec ma prise"
            else -> stemLabel
        }
        if (label == null) {
            _state.update { it.copy(export = ExportState.Failed("Toutes les pistes sont coupées : il n'y a rien à exporter.")) }
            return
        }
        val all = names.indices + takeIdx
        val volumes = all.map { live.volume(it) }
        val muted = all.map { live.isMuted(it) }
        val solo = all.map { live.isSolo(it) }
        val files = pcmFiles
        _state.update { it.copy(export = ExportState.Running(0f)) }

        exportJob = scope.launch {
            val work = File(context.cacheDir, "export").apply { deleteRecursively(); mkdirs() }
            try {
                val layout = storage.layout() ?: throw IOException("Le dossier « Backing Tracks » n'est pas accessible.")
                // Mélangeur séparé, pour ne pas gêner la lecture en cours.
                val opened = files.map { Pcm16File(it) }
                val extra = if (takeIdx.isEmpty()) emptyList() else takeHost?.openForExport(base).orEmpty()
                try {
                    val slots = extra.map { t -> TakeSlot().also { it.source = t.source } }
                    val mix = Mixer(opened + slots)
                    volumes.forEachIndexed { i, v -> if (i < mix.size) mix.setVolume(i, v) }
                    muted.forEachIndexed { i, m -> if (i < mix.size) mix.setMuted(i, m) }
                    solo.forEachIndexed { i, s -> if (i < mix.size) mix.setSolo(i, s) }
                    mix.snapGains()

                    val pcm = File(work, "mix.pcm")
                    Pcm16Writer(pcm).use { writer ->
                        val l = FloatArray(EXPORT_BLOCK)
                        val r = FloatArray(EXPORT_BLOCK)
                        var pos = 0L
                        while (pos < mix.frames) {
                            val n = minOf(EXPORT_BLOCK.toLong(), mix.frames - pos).toInt()
                            mix.mix(pos, n, l, r)
                            writer.write(l, r, n)
                            pos += n
                            _state.update { it.copy(export = ExportState.Running(0.5f * pos / mix.frames)) }
                        }
                    }
                    val m4a = File(work, "mix.m4a")
                    AacEncoder().encode(pcm, m4a, onProgress = { f -> _state.update { it.copy(export = ExportState.Running(0.5f + 0.45f * f)) } })

                    val existing = saf.list(layout.backing).map { it.name.lowercase() }.toSet()
                    var copy = 1
                    var name = MixNaming.fileName(base, label, copy) + ".m4a"
                    while (name.lowercase() in existing) name = MixNaming.fileName(base, label, ++copy) + ".m4a"
                    val dest = saf.createFile(layout.backing, name, "audio/mp4")
                    val out = context.contentResolver.openOutputStream(dest, "wt") ?: throw IOException("Écriture impossible : $name")
                    out.use { o -> m4a.inputStream().use { it.copyTo(o, 256 * 1024) } }
                    _state.update { it.copy(export = ExportState.Done(name)) }
                } finally {
                    opened.forEach { runCatching { it.close() } }
                    extra.forEach { runCatching { it.closer.close() } }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(export = ExportState.Idle) }
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Export impossible", e)
                _state.update { it.copy(export = ExportState.Failed(e.message ?: e.javaClass.simpleName)) }
            } finally {
                work.deleteRecursively()
            }
        }
    }

    fun dismissExport() = _state.update { it.copy(export = ExportState.Idle) }

    fun shutdown() = scope.cancel()

    private companion object {
        const val TAG = "Lecteur"
        const val EXPORT_BLOCK = 16384
        const val MIN_LOOP_FRAMES = Htdemucs.SAMPLE_RATE / 2 // une boucle d'au moins une demi-seconde
        const val COUNT_IN_BEATS = 4
        /** Le compte à rebours ne se joue que si l'on repart du début du morceau. */
        const val COUNT_IN_MAX_START_MS = 500L
        const val TAP_RESET_MS = 2500L
        const val TAP_KEEP = 8
    }
}
