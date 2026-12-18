package com.studiotab.app.separation

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.studiotab.app.audio.AacEncoder
import com.studiotab.app.audio.AudioDecoder
import com.studiotab.app.data.library.LibraryRepository
import com.studiotab.app.data.library.SongDao
import com.studiotab.app.data.settings.SeparationRun
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.Naming
import com.studiotab.app.work.Notifier
import com.studiotab.engine.FloatPcmFile
import com.studiotab.engine.Htdemucs
import ai.onnxruntime.OrtSession
import com.studiotab.engine.FallbackChunkRunner
import com.studiotab.engine.OrtChunkRunner
import com.studiotab.engine.Pcm16Writer
import com.studiotab.engine.SeparationCancelled
import com.studiotab.engine.Separator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * File d'attente et exécution des séparations, une à la fois :
 * décodage → modèle d'IA par segments → compression AAC → copie dans « 2 Pistes/Artiste - Titre/ ».
 * Tout se fait dans des fichiers temporaires : la mémoire ne dépend pas de la durée du morceau.
 */
class SeparationManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val storage: StorageRepository,
    private val saf: Saf,
    private val library: LibraryRepository,
    private val songs: SongDao,
    private val notifier: Notifier,
    private val preparation: com.studiotab.app.player.PreparationManager,
) {
    enum class Stage(val label: String) {
        DECODE("Lecture du fichier"),
        LOAD("Chargement du modèle d'IA"),
        SEPARATE("Séparation des instruments"),
        ENCODE("Compression des pistes"),
        SAVE("Enregistrement"),
    }

    sealed interface Status {
        data object Idle : Status
        data class Running(val base: String, val stage: Stage, val fraction: Float, val etaMs: Long?) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    private val _queued = MutableStateFlow<List<String>>(emptyList())
    val queued: StateFlow<List<String>> = _queued

    /** Dernière erreur par morceau, jusqu'à la prochaine tentative. */
    private val _failures = MutableStateFlow<Map<String, String>>(emptyMap())
    val failures: StateFlow<Map<String, String>> = _failures

    private val runnerLock = Mutex()
    private val lock = Any()
    @Volatile private var cancelBase: String? = null
    @Volatile private var cancelEverything = false

    private val decoder = AudioDecoder(context)
    private val encoder = AacEncoder()
    private val models = ModelStore(context)

    fun hasWork(): Boolean = synchronized(lock) { _queued.value.isNotEmpty() }

    /** @return false si ce morceau est déjà en attente ou en cours. */
    fun enqueue(base: String): Boolean = synchronized(lock) {
        val running = (_status.value as? Status.Running)?.base
        if (base == running || base in _queued.value) return false
        _failures.update { it - base }
        _queued.update { it + base }
        true
    }

    fun cancel(base: String) {
        synchronized(lock) {
            if (base in _queued.value) _queued.update { it - base }
            else if ((_status.value as? Status.Running)?.base == base) cancelBase = base
        }
    }

    fun cancelAll() {
        synchronized(lock) { _queued.value = emptyList() }
        cancelEverything = true
    }

    /** Traite la file jusqu'à ce qu'elle soit vide. Un seul appel actif à la fois. */
    suspend fun runQueue() {
        if (!runnerLock.tryLock()) return
        try {
            while (true) {
                val next = synchronized(lock) {
                    val head = _queued.value.firstOrNull()
                    if (head != null) _queued.update { it.drop(1) }
                    head
                } ?: break
                runJob(next)
            }
        } finally {
            _status.value = Status.Idle
            cancelEverything = false
            runnerLock.unlock()
        }
    }

    private fun isCancelled(base: String) = cancelEverything || cancelBase == base

    private suspend fun runJob(base: String) = withContext(Dispatchers.Default) {
        val startedAt = SystemClock.elapsedRealtime()
        val work = File(context.cacheDir, "separation/${System.nanoTime()}").apply { mkdirs() }
        val power = context.getSystemService(PowerManager::class.java)
        val wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StudioTab:separation")
        var stage = Stage.DECODE
        fun report(s: Stage, fraction: Float, eta: Long? = null) {
            stage = s
            _status.value = Status.Running(base, s, fraction.coerceIn(0f, 1f), eta)
        }
        try {
            wake.acquire(WAKE_LOCK_MAX_MS)
            report(Stage.DECODE, 0f)
            val entity = songs.get(base) ?: throw IOException("Morceau introuvable dans la bibliothèque.")
            val layout = storage.layout() ?: throw IOException("Le dossier « Backing Tracks » n'est pas accessible.")
            val cancelled = { isCancelled(base) }

            // 1. Décodage vers du float32 stéréo 44,1 kHz.
            val inputFile = File(work, "input.f32")
            val sourceUri = Uri.parse(entity.sourceUri)
            // Par défaut le décodeur rend du 16 bits (le plus sûr). Si le résultat est muet ou invalide, on essaie en flottants.
            fun usable(d: AudioDecoder.Result) = d.peak >= SILENT_PEAK && d.peak <= MAX_PEAK && d.invalid == 0L
            fun describe(d: AudioDecoder.Result) =
                "${d.sourceRate} Hz, ${d.sourceChannels} canaux, crête ${"%.3f".format(java.util.Locale.ROOT, d.peak)}, " +
                    "${d.invalid} valeur(s) invalide(s), ${if (d.floatOutput) "flottant" else "16 bits"}"
            var decoded = decoder.decode(sourceUri, inputFile, { report(Stage.DECODE, it * 0.08f) }, cancelled, preferFloat = false)
            Log.i(TAG, "Décodé : ${decoded.frames} échantillons, ${describe(decoded)}")
            if (!usable(decoded)) {
                Log.w(TAG, "Décodage inutilisable (${describe(decoded)}), nouvel essai en flottants")
                val first = describe(decoded)
                decoded = decoder.decode(sourceUri, inputFile, { report(Stage.DECODE, it * 0.08f) }, cancelled, preferFloat = true)
                Log.i(TAG, "Décodé (flottants) : ${describe(decoded)}")
                if (!usable(decoded)) {
                    throw IOException("le décodage de ce fichier est inutilisable (16 bits : $first ; flottants : ${describe(decoded)})")
                }
            }
            val needed = decoded.frames * BYTES_PER_FRAME_ESTIMATE
            val free = context.cacheDir.usableSpace
            if (free < needed) {
                throw IOException("Espace insuffisant : ${needed / 1_000_000} Mo nécessaires, ${free / 1_000_000} Mo libres.")
            }

            // 2. Modèle d'IA.
            report(Stage.LOAD, 0.08f)
            val modelFile = models.ensure { report(Stage.LOAD, 0.08f + it * 0.02f) }
            val threads = settings.current().separationThreads

            val pcmFiles = Htdemucs.FILE_NAMES.map { File(work, "$it.pcm") }
            val writers = pcmFiles.map { Pcm16Writer(it) }
            var chunks = 0
            try {
                // Le premier réglage est le plus rapide ; si le modèle rend du silence ou des valeurs invalides
                // sur ce téléphone, on retente avec des optimisations plus prudentes avant d'abandonner.
                val candidates = listOf(
                    "optimisation complète" to OrtSession.SessionOptions.OptLevel.ALL_OPT,
                    "optimisation de base" to OrtSession.SessionOptions.OptLevel.BASIC_OPT,
                    "sans optimisation" to OrtSession.SessionOptions.OptLevel.NO_OPT,
                ).map { (name, level) ->
                    FallbackChunkRunner.Candidate(name) { OrtChunkRunner(modelFile.path, threads, optimization = level) }
                } + FallbackChunkRunner.Candidate("sans optimisation, 1 seul cœur") {
                    OrtChunkRunner(modelFile.path, 1, optimization = OrtSession.SessionOptions.OptLevel.NO_OPT)
                }
                FallbackChunkRunner(candidates, log = { Log.w(TAG, it) }).use { runner ->
                    Log.i(TAG, "Modèle prêt (threads=$threads)")
                    val sepStart = SystemClock.elapsedRealtime()
                    FloatPcmFile(inputFile).use { source ->
                        report(Stage.SEPARATE, 0.10f)
                        Separator(runner).separate(source, writers, { done, total ->
                            chunks = total
                            val elapsed = SystemClock.elapsedRealtime() - sepStart
                            val eta = if (done > 0) elapsed / done * (total - done) else null
                            report(Stage.SEPARATE, 0.10f + 0.78f * done / total, eta)
                            Log.i(TAG, "Segment $done/$total à $elapsed ms (${runner.selected})")
                        }, cancelled)
                    }
                }
            } finally {
                writers.forEach { runCatching { it.close() } }
            }
            File(inputFile.path).delete()

            // 3. Compression AAC de chaque piste.
            val m4aFiles = Htdemucs.FILE_NAMES.map { File(work, "$it.m4a") }
            for (i in pcmFiles.indices) {
                encoder.encode(pcmFiles[i], m4aFiles[i], onProgress = {
                    report(Stage.ENCODE, 0.88f + 0.08f * (i + it) / pcmFiles.size)
                }, isCancelled = cancelled)
            }

            // 4. Copie dans « 2 Pistes/Artiste - Titre/ ».
            report(Stage.SAVE, 0.96f)
            val folder = saf.ensureDir(layout.stems, base)
            val existing = saf.list(folder)
            for (i in m4aFiles.indices) {
                if (cancelled()) throw SeparationCancelled()
                val name = "${Htdemucs.FILE_NAMES[i]}.m4a"
                existing.filter { Naming.stem(it.name).equals(Htdemucs.FILE_NAMES[i], true) }.forEach { saf.delete(it.uri) }
                val dest = saf.createFile(folder, name, "audio/mp4")
                val out = context.contentResolver.openOutputStream(dest, "wt") ?: throw IOException("Écriture impossible : $name")
                out.use { o -> m4aFiles[i].inputStream().use { it.copyTo(o, 256 * 1024) } }
                report(Stage.SAVE, 0.96f + 0.04f * (i + 1) / m4aFiles.size)
            }

            // 5. Les 6 pistes PCM déjà décodées servent de « pistes préparées » du lecteur : on les garde au lieu de les jeter,
            // le lecteur s'ouvrira donc tout de suite sur ce morceau. Si ça échoue, il les préparera lui-même plus tard.
            runCatching {
                val written = saf.list(folder).filter { !it.isDir }
                val stems = Naming.STEM_NAMES.map { n -> written.first { Naming.stem(it.name).equals(n, true) } }
                preparation.store.delete(base)
                val byName = Htdemucs.FILE_NAMES.mapIndexed { i, n -> n to pcmFiles[i] }.toMap()
                if (preparation.store.adopt(base, stems, byName)) {
                    preparation.store.evict(settings.current().preparedLimitMb.toLong() * 1_000_000L, preparation.protectedBases() + base)
                    preparation.refreshReady()
                }
            }.onFailure { Log.w(TAG, "Pistes préparées non conservées : ${it.message}") }

            val elapsed = SystemClock.elapsedRealtime() - startedAt
            settings.saveRun(base, SeparationRun(elapsed, decoded.durationMs, chunks, threads, System.currentTimeMillis()))
            library.scan()
            notifier.separationDone(base, elapsed)
        } catch (e: SeparationCancelled) {
            Log.i(TAG, "Séparation annulée : $base")
            // Pistes partielles : on les retire pour ne pas laisser un état à moitié fini.
            runCatching { removePartial(base) }
        } catch (e: Throwable) {
            Log.e(TAG, "Séparation en échec : $base (étape ${stage.label})", e)
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            val message = "${stage.label} : $detail"
            _failures.update { it + (base to message) }
            notifier.separationFailed(base, message)
            runCatching { removePartial(base) }
        } finally {
            if (wake.isHeld) wake.release()
            work.deleteRecursively()
            cancelBase = null
            _status.value = Status.Idle
        }
    }

    private suspend fun removePartial(base: String) {
        val layout = storage.layout() ?: return
        val dir = saf.findChild(layout.stems, base)?.takeIf { it.isDir } ?: return
        val files = saf.list(dir.asFolder)
        val complete = Htdemucs.FILE_NAMES.all { n -> files.any { Naming.stem(it.name).equals(n, true) } }
        if (!complete) {
            files.forEach { saf.delete(it.uri) }
            saf.delete(dir.uri)
        }
    }

    private companion object {
        const val TAG = "Separation"
        /** En dessous, le morceau décodé est considéré comme muet. */
        const val SILENT_PEAK = 1e-5f

        /** Au-delà, ce ne sont plus des échantillons audio (un flottant valide reste proche de ±1). */
        const val MAX_PEAK = 8f
        const val WAKE_LOCK_MAX_MS = 3L * 60 * 60 * 1000

        /** Entrée float32 (8 o/échantillon) + 6 pistes PCM16 (24 o) + 6 M4A (≈ 2 o) + marge. */
        const val BYTES_PER_FRAME_ESTIMATE = 36L
    }
}
