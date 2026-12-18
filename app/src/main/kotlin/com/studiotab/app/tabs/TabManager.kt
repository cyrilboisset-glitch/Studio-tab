package com.studiotab.app.tabs

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.studiotab.app.audio.AudioDecoder
import com.studiotab.app.data.library.LibraryRepository
import com.studiotab.app.data.library.SongDao
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.SafFolder
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.Naming
import com.studiotab.app.separation.ModelStore
import com.studiotab.app.work.Notifier
import com.studiotab.engine.AsciiTab
import com.studiotab.engine.Detection
import com.studiotab.engine.Instrument
import com.studiotab.engine.MidiFile
import com.studiotab.engine.MonoAudio
import com.studiotab.engine.MusicXml
import com.studiotab.engine.OrtNoteModel
import com.studiotab.engine.Pcm16File
import com.studiotab.engine.Posteriors
import com.studiotab.engine.Sensitivity
import com.studiotab.engine.SeparationCancelled
import com.studiotab.engine.TabBuilder
import com.studiotab.engine.TabScore
import com.studiotab.engine.TempoEstimator
import com.studiotab.engine.Transcriber
import com.studiotab.engine.Tuning
import com.studiotab.engine.Tunings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Properties

/** Un instrument transcrit (ou à transcrire) pour le morceau ouvert. */
data class InstrumentTab(
    val instrument: Instrument,
    val tuning: Tuning,
    val sensitivity: Sensitivity,
    /** Décalage d'octave appliqué aux notes détectées (−1, 0 ou +1). */
    val octave: Int,
    /** Null tant que l'instrument n'a pas été transcrit. */
    val score: TabScore?,
)

/** Tempo retenu pour le morceau : commun à la basse et à la guitare. */
data class TempoUi(val bpm: Double, val downbeatSeconds: Double, val source: String)

data class TabsUi(
    val base: String,
    val title: String,
    val tempo: TempoUi?,
    val tabs: List<InstrumentTab>,
    /** Résultat du dernier enregistrement des fichiers, pour l'affichage. */
    val saveMessage: String? = null,
    val loading: Boolean = false,
    /** Tempo calculé par une ancienne version de l'algorithme : à recalculer. */
    val tempoOutdated: Boolean = false,
)

/**
 * Transcription des pistes basse et guitare en tablature.
 *
 * Le calcul lourd (décodage, modèle Basic Pitch) ne se fait qu'une fois par instrument : les sorties du modèle sont
 * gardées dans le stockage privé de l'appli. Changer l'accordage, la sensibilité ou le tempo refait seulement le placement
 * sur le manche, quasi instantané, puis réécrit les fichiers dans « 4 Tablatures ».
 */
class TabManager(
    private val context: Context,
    private val storage: StorageRepository,
    private val saf: Saf,
    private val library: LibraryRepository,
    private val songs: SongDao,
    private val notifier: Notifier,
) {
    enum class Stage(val label: String) {
        DECODE("Lecture de la piste"),
        LOAD("Chargement du modèle"),
        NOTES("Détection des notes"),
        TEMPO("Analyse du tempo"),
        SAVE("Écriture des fichiers"),
    }

    sealed interface Status {
        data object Idle : Status
        data class Running(val base: String, val instrument: Instrument, val stage: Stage, val fraction: Float) : Status
    }

    private data class TabJob(val base: String, val instrument: Instrument, val tempoOnly: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val decoder = AudioDecoder(context)
    private val models = ModelStore(context)

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    private val _queued = MutableStateFlow<List<Pair<String, Instrument>>>(emptyList())
    val queued: StateFlow<List<Pair<String, Instrument>>> = _queued

    private val _failures = MutableStateFlow<Map<String, String>>(emptyMap())
    val failures: StateFlow<Map<String, String>> = _failures

    private val _open = MutableStateFlow<TabsUi?>(null)
    val open: StateFlow<TabsUi?> = _open

    /** Tâches « tempo seul » en attente : pas de nouveau calcul du modèle, juste le tempo. */
    private val tempoOnlyJobs = mutableSetOf<Pair<String, Instrument>>()

    private val runnerLock = Mutex()
    private val exportLock = Mutex()
    private val lock = Any()
    @Volatile private var cancelAll = false

    private var exportJob: kotlinx.coroutines.Job? = null
    private var posteriors: MutableMap<Instrument, Posteriors> = mutableMapOf()
    private var openBase: String? = null

    // ───────────────────────── File d'attente ─────────────────────────

    fun hasWork(): Boolean = synchronized(lock) { _queued.value.isNotEmpty() }

    /** @return false si cette transcription est déjà en attente ou en cours. */
    fun enqueue(base: String, instrument: Instrument, tempoOnly: Boolean = false): Boolean = synchronized(lock) {
        val running = _status.value as? Status.Running
        if (running?.base == base && running.instrument == instrument) return false
        if ((base to instrument) in _queued.value) return false
        if (tempoOnly) tempoOnlyJobs += base to instrument else tempoOnlyJobs -= base to instrument
        _failures.update { it - base }
        _queued.update { it + (base to instrument) }
        true
    }

    fun cancelAll() {
        synchronized(lock) { _queued.value = emptyList() }
        cancelAll = true
    }

    suspend fun runQueue() {
        if (!runnerLock.tryLock()) return
        try {
            while (true) {
                val job = synchronized(lock) {
                    val head = _queued.value.firstOrNull()
                    if (head != null) _queued.update { it.drop(1) }
                    head?.let { TabJob(it.first, it.second, tempoOnlyJobs.remove(it)) }
                } ?: break
                runJob(job)
            }
        } finally {
            _status.value = Status.Idle
            cancelAll = false
            runnerLock.unlock()
        }
    }

    private suspend fun runJob(job: TabJob) = withContext(Dispatchers.Default) {
        val base = job.base
        val instrument = job.instrument
        val tempoOnly = job.tempoOnly
        val work = File(context.cacheDir, "tabs/${System.nanoTime()}").apply { mkdirs() }
        val wake = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StudioTab:tabs")
        var stage = Stage.DECODE
        fun report(s: Stage, fraction: Float) {
            stage = s
            _status.value = Status.Running(base, instrument, s, fraction.coerceIn(0f, 1f))
        }
        val cancelled = { cancelAll }
        val startedAt = SystemClock.elapsedRealtime()
        try {
            wake.acquire(WAKE_LOCK_MAX_MS)
            report(Stage.DECODE, 0f)
            val layout = storage.layout() ?: throw IOException("Le dossier « Backing Tracks » n'est pas accessible.")
            val stemsDir = saf.findChild(layout.stems, base)?.takeIf { it.isDir }
                ?: throw IOException("Pas de pistes séparées pour ce morceau : séparez-le d'abord.")
            val entries = saf.list(stemsDir.asFolder).filter { !it.isDir }
            fun stemEntry(name: String) = entries.firstOrNull { Naming.stem(it.name).equals(name, ignoreCase = true) }
            val stem = stemEntry(instrument.key) ?: throw IOException("Piste « ${instrument.key} » introuvable.")

            val props = TabStore.load(context, base)
            var audio: FloatArray? = null
            if (!tempoOnly) {
                // 1. Piste de l'instrument → mono 22 050 Hz.
                audio = decodeMono(stem.uri, work, "instrument") { report(Stage.DECODE, it * 0.3f) }

                // 2. Modèle Basic Pitch.
                report(Stage.LOAD, 0.3f)
                val modelFile = models.ensureNotes()
                val post = OrtNoteModel(modelFile.path, threads = 2).use { model ->
                    report(Stage.NOTES, 0.32f)
                    Transcriber.run(audio, model, { report(Stage.NOTES, 0.32f + 0.5f * it) }, cancelled)
                }.quantized()
                Log.i(TAG, "Notes détectées pour $base/${instrument.key} : ${post.frames} images")
                props.setProperty("stem.${instrument.key}", "${stem.size}_${stem.modified}")
                TabStore.savePosteriors(context, base, instrument, post)
            }

            // 3. Tempo, une seule fois par morceau (la basse et la guitare le partagent).
            if (tempoOnly || props.getProperty("tempo.bpm") == null) {
                report(Stage.TEMPO, 0.82f)
                val drums = stemEntry("batterie")?.let { decodeMono(it.uri, work, "batterie") { f -> report(Stage.TEMPO, 0.82f + 0.08f * f) } }
                val own = audio ?: if (drums == null) decodeMono(stem.uri, work, "instrument") { } else null
                val estimate = drums?.let { TempoEstimator.estimate(it, 22050) } ?: own?.let { TempoEstimator.estimate(it, 22050) }
                if (estimate != null) {
                    props.setProperty("tempo.bpm", estimate.bpm.toString())
                    props.setProperty("tempo.down", estimate.downbeatSeconds.toString())
                    props.setProperty("tempo.source", if (drums != null) "auto (batterie)" else "auto")
                } else {
                    props.setProperty("tempo.bpm", "100.0")
                    props.setProperty("tempo.down", "0.0")
                    props.setProperty("tempo.source", "par défaut : tempo non détecté")
                }
                props.setProperty("tempo.algo", TEMPO_ALGO)
            }
            TabStore.save(context, base, props)

            // 4. Fichiers dans « 4 Tablatures ».
            report(Stage.SAVE, 0.92f)
            exportFiles(base)
            library.scan()
            if (openBase == base) openInternal(base)

            if (!tempoOnly) notifier.tabsDone(base, instrument.label, SystemClock.elapsedRealtime() - startedAt)
        } catch (e: SeparationCancelled) {
            Log.i(TAG, "Transcription annulée : $base")
        } catch (e: Throwable) {
            Log.e(TAG, "Transcription en échec : $base (étape ${stage.label})", e)
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            val message = "${stage.label} : $detail"
            _failures.update { it + (base to message) }
            notifier.tabsFailed(base, message)
        } finally {
            if (wake.isHeld) wake.release()
            work.deleteRecursively()
            _status.value = Status.Idle
        }
    }

    /** Décode une piste puis la ramène en mono 22 050 Hz. Les fichiers temporaires restent dans [work]. */
    private fun decodeMono(uri: Uri, work: File, name: String, onProgress: (Float) -> Unit): FloatArray {
        val pcm = File(work, "$name.pcm")
        val result = decoder.decode(uri, pcm, { onProgress(it * 0.5f) }, { cancelAll }, preferFloat = false, pcm16 = true)
        if (result.peak < SILENT_PEAK) throw IOException("la piste « $name » est muette")
        try {
            return Pcm16File(pcm).use { MonoAudio.to22k(it, { f -> onProgress(0.5f + f * 0.5f) }, { cancelAll }) }
        } finally {
            pcm.delete()
        }
    }

    // ───────────────────────── Morceau ouvert ─────────────────────────

    /** Prépare l'affichage d'un morceau (rapide : les sorties du modèle sont déjà dans le cache). */
    fun open(base: String) {
        if (openBase == base && _open.value != null) return
        close()
        openBase = base
        _open.value = TabsUi(base, base, null, emptyList(), loading = true)
        scope.launch { openInternal(base) }
    }

    fun close() {
        openBase = null
        posteriors = mutableMapOf()
        _open.value = null
    }

    /** Vrai si au moins un instrument de ce morceau a déjà été transcrit. */
    fun hasAny(base: String): Boolean = Instrument.entries.any { TabStore.hasPosteriors(context, base, it) }

    private suspend fun openInternal(base: String) = withContext(Dispatchers.Default) {
        val title = songs.get(base)?.title ?: base
        val loaded = mutableMapOf<Instrument, Posteriors>()
        for (i in Instrument.entries) TabStore.readPosteriors(context, base, i)?.let { loaded[i] = it }
        if (openBase != base) return@withContext
        posteriors = loaded
        publish(base, title)
    }

    private fun publish(base: String, title: String? = null, saveMessage: String? = _open.value?.saveMessage) {
        val props = TabStore.load(context, base)
        val tempo = tempoOf(props)
        val tabs = Instrument.entries.map { i ->
            val tuning = Tunings.find(i, props.getProperty("tuning.${i.key}"))
            val sens = Sensitivity.fromKey(props.getProperty("sens.${i.key}"))
            val octave = octaveOf(props, i)
            InstrumentTab(i, tuning, sens, octave, buildScore(i, tuning, sens, octave, tempo))
        }
        val outdated = posteriors.isNotEmpty() && props.getProperty("tempo.algo") != TEMPO_ALGO
        _open.value = TabsUi(base, title ?: _open.value?.title ?: base, tempo, tabs, saveMessage, tempoOutdated = outdated)
    }

    private fun tempoOf(props: Properties): TempoUi? {
        val bpm = props.getProperty("tempo.bpm")?.toDoubleOrNull() ?: return null
        val down = props.getProperty("tempo.down")?.toDoubleOrNull() ?: 0.0
        return TempoUi(bpm, down, props.getProperty("tempo.source") ?: "")
    }

    private fun octaveOf(props: Properties, i: Instrument) = props.getProperty("octave.${i.key}")?.toIntOrNull()?.coerceIn(-1, 1) ?: 0

    /** Notes détectées, avec le décalage d'octave demandé (le modèle hésite parfois d'une octave sur une basse saturée). */
    private fun notesFor(post: Posteriors, i: Instrument, sens: Sensitivity, octave: Int) =
        Detection.notes(post, i, sens).let { list -> if (octave == 0) list else list.map { it.copy(midi = it.midi + 12 * octave) } }

    private fun buildScore(i: Instrument, tuning: Tuning, sens: Sensitivity, octave: Int, tempo: TempoUi?): TabScore? {
        val post = posteriors[i] ?: return null
        tempo ?: return null
        return TabBuilder.build(notesFor(post, i, sens, octave), i, tuning, tempo.bpm, tempo.downbeatSeconds)
    }

    // ───────────────────────── Réglages ─────────────────────────

    fun setTuning(instrument: Instrument, tuningId: String) = change { it.setProperty("tuning.${instrument.key}", tuningId) }

    fun setSensitivity(instrument: Instrument, sensitivity: Sensitivity) =
        change { it.setProperty("sens.${instrument.key}", sensitivity.key) }

    /** Décale les notes d'une octave (delta = −1 ou +1), dans la limite d'une octave de chaque côté. */
    fun shiftOctave(instrument: Instrument, delta: Int) = change { p ->
        val now = octaveOf(p, instrument)
        p.setProperty("octave.${instrument.key}", (now + delta).coerceIn(-1, 1).toString())
    }

    /** Fixe le tempo à une valeur saisie. */
    fun setTempo(bpm: Double) = change { p ->
        p.setProperty("tempo.bpm", bpm.coerceIn(MIN_BPM, MAX_BPM).toString())
        p.setProperty("tempo.source", "saisi à la main")
        p.setProperty("tempo.algo", TEMPO_ALGO)
    }

    /** Tempo : ×2, ÷2 ou ± quelques dixièmes de BPM. Le décalage de la mesure 1 reste le même. */
    fun scaleTempo(factor: Double) = change { p ->
        val bpm = p.getProperty("tempo.bpm")?.toDoubleOrNull() ?: return@change
        p.setProperty("tempo.bpm", (bpm * factor).coerceIn(MIN_BPM, MAX_BPM).toString())
        p.setProperty("tempo.source", "réglé à la main")
    }

    fun nudgeTempo(deltaBpm: Double) = change { p ->
        val bpm = p.getProperty("tempo.bpm")?.toDoubleOrNull() ?: return@change
        p.setProperty("tempo.bpm", (bpm + deltaBpm).coerceIn(MIN_BPM, MAX_BPM).toString())
        p.setProperty("tempo.source", "réglé à la main")
    }

    /** Déplace le « 1 » d'un temps : utile quand les barres de mesure tombent au mauvais endroit. */
    fun shiftDownbeat(beats: Int) = change { p ->
        val bpm = p.getProperty("tempo.bpm")?.toDoubleOrNull() ?: return@change
        val down = p.getProperty("tempo.down")?.toDoubleOrNull() ?: 0.0
        p.setProperty("tempo.down", (down + beats * 60.0 / bpm).toString())
        p.setProperty("tempo.source", "réglé à la main")
    }

    private fun change(edit: (Properties) -> Unit) {
        val base = openBase ?: return
        scope.launch {
            val props = TabStore.load(context, base)
            edit(props)
            TabStore.save(context, base, props)
            publish(base, saveMessage = null)
            scheduleExport(base)
        }
    }

    private fun scheduleExport(base: String) {
        exportJob?.cancel()
        exportJob = scope.launch {
            delay(EXPORT_DELAY_MS)
            val message = try {
                exportFiles(base)
                "Fichiers enregistrés dans « 4 Tablatures »."
            } catch (e: Throwable) {
                Log.e(TAG, "Écriture impossible : $base", e)
                "Écriture impossible : ${e.message ?: e.javaClass.simpleName}"
            }
            if (openBase == base) _open.update { it?.copy(saveMessage = message) }
        }
    }

    /** Réécrit les fichiers dans « 4 Tablatures/Artiste - Titre » pour tous les instruments transcrits. */
    private suspend fun exportFiles(base: String) = exportLock.withLock {
        withContext(Dispatchers.IO) {
            val props = TabStore.load(context, base)
            val tempo = tempoOf(props) ?: return@withContext
            val scores = Instrument.entries.mapNotNull { i ->
                val post = posteriors[i] ?: TabStore.readPosteriors(context, base, i) ?: return@mapNotNull null
                val tuning = Tunings.find(i, props.getProperty("tuning.${i.key}"))
                val sens = Sensitivity.fromKey(props.getProperty("sens.${i.key}"))
                TabBuilder.build(notesFor(post, i, sens, octaveOf(props, i)), i, tuning, tempo.bpm, tempo.downbeatSeconds)
            }
            if (scores.isEmpty()) return@withContext
            val layout = storage.layout() ?: throw IOException("Le dossier « Backing Tracks » n'est pas accessible.")
            val folder = saf.ensureDir(layout.tabs, base)
            val title = songs.get(base)?.let { "${it.artist} - ${it.title}" } ?: base
            for (score in scores) {
                val key = score.instrument.key
                write(folder, "$key.txt", "text/plain", AsciiTab.render(score, title).toByteArray())
                write(folder, "$key.musicxml", "application/octet-stream", MusicXml.render(score, title).toByteArray())
            }
            val tracks = scores.mapIndexed { n, s -> MidiFile.Track(s.instrument.label, n, s.instrument.midiProgram, s) }
            write(folder, "notes.mid", "audio/midi", MidiFile.write(tracks, tempo.bpm))
        }
    }

    private fun write(folder: SafFolder, name: String, mime: String, bytes: ByteArray) {
        val existing = saf.findChild(folder, name)?.takeIf { !it.isDir }
        val uri = existing?.uri ?: saf.createFile(folder, name, mime)
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Écriture impossible : $name")
        out.use { it.write(bytes) }
    }

    /** Suit le renommage d'un morceau. */
    fun rename(oldBase: String, newBase: String) {
        TabStore.move(context, oldBase, newBase)
        if (openBase == oldBase) close()
    }

    private companion object {
        const val TAG = "Tablatures"
        const val SILENT_PEAK = 1e-5f
        const val WAKE_LOCK_MAX_MS = 60L * 60 * 1000
        const val EXPORT_DELAY_MS = 1500L
        /** Version de l'algorithme de tempo : 2 = repliement dans 72–150 BPM. */
        const val TEMPO_ALGO = "2"
        const val MIN_BPM = 40.0
        const val MAX_BPM = 300.0
    }
}

/** Données gardées dans le stockage privé de l'appli : sorties du modèle et réglages de chaque morceau. */
object TabStore {
    private fun dir(context: Context, base: String) = File(context.filesDir, "tabs/${base.replace('/', '_')}").apply { mkdirs() }

    private fun postFile(context: Context, base: String, i: Instrument) = File(dir(context, base), "${i.key}.post")

    fun hasPosteriors(context: Context, base: String, i: Instrument) = postFile(context, base, i).let { it.exists() && it.length() > 0 }

    fun readPosteriors(context: Context, base: String, i: Instrument): Posteriors? {
        val f = postFile(context, base, i)
        if (!f.exists()) return null
        return try {
            Posteriors.fromBytes(f.readBytes())
        } catch (e: IOException) {
            null
        }
    }

    fun savePosteriors(context: Context, base: String, i: Instrument, post: Posteriors) {
        val f = postFile(context, base, i)
        val part = File(f.parentFile, f.name + ".part")
        part.writeBytes(post.toBytes())
        if (!part.renameTo(f)) throw IOException("Écriture impossible dans le stockage de l'appli.")
    }

    fun load(context: Context, base: String): Properties = Properties().apply {
        val f = File(dir(context, base), "reglages.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }

    fun save(context: Context, base: String, props: Properties) {
        val f = File(dir(context, base), "reglages.properties")
        val part = File(f.parentFile, f.name + ".part")
        part.outputStream().use { props.store(it, null) }
        if (!part.renameTo(f)) throw IOException("Écriture impossible dans le stockage de l'appli.")
    }

    fun move(context: Context, oldBase: String, newBase: String) {
        val from = File(context.filesDir, "tabs/${oldBase.replace('/', '_')}")
        if (!from.exists()) return
        val to = File(context.filesDir, "tabs/${newBase.replace('/', '_')}")
        if (!to.exists()) from.renameTo(to)
    }
}
