package com.studiotab.app.player

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.studiotab.app.audio.AudioDecoder
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.SafEntry
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.Naming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * File d'attente de préparation des pistes (décodage des 6 pistes M4A vers des fichiers PCM gardés, voir [PreparedStore]).
 * Une préparation à la fois, dans un service de premier plan : on peut quitter l'écran, changer de morceau ou
 * de page, la préparation continue. Le lecteur et l'analyse du son s'appuient dessus au lieu de décoder eux-mêmes.
 */
class PreparationManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val storage: StorageRepository,
    private val saf: Saf,
    val store: PreparedStore,
) {
    sealed interface Status {
        data object Idle : Status
        data class Running(val base: String, val fraction: Float) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    private val _queued = MutableStateFlow<List<String>>(emptyList())
    val queued: StateFlow<List<String>> = _queued

    private val _failures = MutableStateFlow<Map<String, String>>(emptyMap())
    val failures: StateFlow<Map<String, String>> = _failures

    /** Morceaux dont la préparation est terminée (à jour au moment de la dernière vérification). */
    private val _ready = MutableStateFlow(store.readyBases())
    val ready: StateFlow<Set<String>> = _ready

    /** Morceaux à ne jamais supprimer pour faire de la place (celui qui est ouvert dans le lecteur, par exemple). */
    @Volatile var protectedBases: () -> Set<String> = { emptySet() }

    private val runnerLock = Mutex()
    private val lock = Any()
    @Volatile private var cancelBase: String? = null
    @Volatile private var cancelEverything = false
    private val decoder = AudioDecoder(context)

    fun hasWork(): Boolean = synchronized(lock) { _queued.value.isNotEmpty() }

    fun refreshReady() { _ready.value = store.readyBases() }

    /** Met en file (si besoin) et démarre le service de premier plan. À appeler depuis l'appli visible. */
    fun request(base: String) {
        if (enqueue(base)) {
            ContextCompat.startForegroundService(context, Intent(context, PreparationService::class.java))
        }
    }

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

    /** Liste les 6 pistes M4A d'un morceau, dans l'ordre de [Naming.STEM_NAMES]. */
    suspend fun stems(base: String): List<SafEntry> {
        val layout = storage.layout() ?: throw IOException("Le dossier « Backing Tracks » n'est pas accessible.")
        val dir = saf.findChild(layout.stems, base)?.takeIf { it.isDir }
            ?: throw IOException("Pas de pistes séparées pour ce morceau.")
        val entries = saf.list(dir.asFolder).filter { !it.isDir }
        return Naming.STEM_NAMES.map { n ->
            entries.firstOrNull { Naming.stem(it.name).equals(n, ignoreCase = true) } ?: throw IOException("Piste manquante : $n")
        }
    }

    /**
     * Rend les 6 fichiers PCM du morceau, en lançant la préparation si elle n'est pas faite et en attendant sa fin.
     * Si l'appelant est annulé, la préparation continue en arrière-plan.
     * [onWait] reçoit l'avancement (0..1) et, tant que le morceau attend son tour, un texte d'attente.
     */
    suspend fun awaitReady(base: String, onWait: (fraction: Float, note: String?) -> Unit): List<File> {
        val stems = stems(base)
        store.readyFiles(base, stems)?.let { store.touch(base); return it }
        request(base)
        while (true) {
            currentCoroutineContext().ensureActive()
            store.readyFiles(base, stems)?.let { store.touch(base); return it }
            _failures.value[base]?.let { throw IOException(it) }
            val st = _status.value
            val queue = _queued.value
            when {
                st is Status.Running && st.base == base -> onWait(st.fraction, null)
                base in queue -> {
                    val place = queue.indexOf(base) + 1 + (if (st is Status.Running) 1 else 0)
                    onWait(0f, "En attente (n° $place)")
                }
                else -> {
                    // Ni en cours ni en attente, et pas prêt : annulée, ou terminée entre deux vérifications.
                    delay(250)
                    store.readyFiles(base, stems)?.let { store.touch(base); return it }
                    _failures.value[base]?.let { throw IOException(it) }
                    throw IOException("La préparation a été annulée.")
                }
            }
            delay(150)
        }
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

    private suspend fun runJob(base: String) = withContext(Dispatchers.IO) {
        _status.value = Status.Running(base, 0f)
        try {
            val stems = stems(base)
            if (store.readyFiles(base, stems) != null) {
                store.touch(base)
                return@withContext
            }
            val free = context.filesDir.usableSpace
            if (free < MIN_FREE_BYTES) throw IOException("Espace insuffisant : ${free / 1_000_000} Mo libres.")
            val wanted = store.wantedFiles(base, stems)
            val dir = store.workDir(base, wanted)
            for (i in stems.indices) {
                val target = wanted[i]
                if (target.isFile && target.length() > 0) {
                    _status.value = Status.Running(base, (i + 1f) / stems.size)
                    continue
                }
                val part = File(dir, target.name + ".part")
                val result = decoder.decode(
                    stems[i].uri, part, { f -> _status.value = Status.Running(base, (i + f) / stems.size) }, { isCancelled(base) },
                    preferFloat = false, pcm16 = true,
                )
                if (isCancelled(base)) throw CancellationException("annulée")
                if (result.peak < 1e-6f) Log.w(TAG, "Piste muette : ${Naming.STEM_NAMES[i]}")
                if (!part.renameTo(target)) throw IOException("Écriture impossible : ${Naming.STEM_NAMES[i]}")
            }
            store.commit(base, stems)
            val limit = settings.current().preparedLimitMb.toLong() * 1_000_000L
            store.evict(limit, protectedBases() + base + _queued.value)
        } catch (e: CancellationException) {
            Log.i(TAG, "Préparation annulée : $base")
            runCatching { store.delete(base) }
        } catch (e: Throwable) {
            Log.e(TAG, "Préparation en échec : $base", e)
            _failures.update { it + (base to (e.message?.takeIf { m -> m.isNotBlank() } ?: e.javaClass.simpleName)) }
            runCatching { store.delete(base) }
        } finally {
            cancelBase = null
            _status.value = Status.Idle
            refreshReady()
        }
    }

    /** Taille occupée par les pistes préparées, en octets. */
    fun usedBytes(): Long = store.usedBytes()

    /** Supprime toutes les pistes préparées (sauf celles en cours d'usage) ; elles seront refaites au besoin. */
    fun clearAll() {
        store.clear(protectedBases() + ((_status.value as? Status.Running)?.base?.let { setOf(it) } ?: emptySet()))
        refreshReady()
    }

    private companion object {
        const val TAG = "Preparation"
        const val MIN_FREE_BYTES = 400L * 1024 * 1024
    }
}
