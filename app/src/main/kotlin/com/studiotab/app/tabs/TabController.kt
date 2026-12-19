package com.studiotab.app.tabs

import android.net.Uri
import android.util.Log
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.domain.TabSync
import com.studiotab.engine.gp.GpFormatException
import com.studiotab.engine.gp.GpSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TabPhase { NONE, LOADING, READY, ERROR }

data class TabState(
    val base: String? = null,
    val phase: TabPhase = TabPhase.NONE,
    val song: GpSong? = null,
    val fileName: String? = null,
    val error: String? = null,
    /** Indice de la piste affichée dans [GpSong.tracks]. */
    val trackIndex: Int = 0,
    val sync: TabSync = TabSync(),
)

/** Tablature Guitar Pro du morceau ouvert : chargement, import, piste affichée et calage sur la musique. */
class TabController(
    private val store: GuitarProStore,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(TabState())
    val state: StateFlow<TabState> = _state
    private var loadJob: Job? = null
    private var saveJob: Job? = null

    fun open(base: String) {
        val s = _state.value
        if (s.base == base && (s.phase == TabPhase.READY || s.phase == TabPhase.LOADING)) return
        load(base)
    }

    private fun load(base: String) {
        loadJob?.cancel()
        _state.value = TabState(base = base, phase = TabPhase.LOADING)
        loadJob = scope.launch {
            try {
                val tab = store.load(base)
                if (tab == null) {
                    _state.value = TabState(base = base, phase = TabPhase.NONE)
                    return@launch
                }
                val sync = settings.loadTabSync(base) ?: TabSync()
                _state.value = ready(base, tab, sync)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: GpFormatException) {
                _state.value = TabState(base = base, phase = TabPhase.ERROR, error = e.message)
            } catch (e: Exception) {
                Log.e(TAG, "Tablature illisible : $base", e)
                _state.value = TabState(base = base, phase = TabPhase.ERROR, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun ready(base: String, tab: LoadedTab, sync: TabSync): TabState {
        val playable = tab.song.tracks.indices.filter { !tab.song.tracks[it].percussion }
        val track = if (sync.track in playable) sync.track else playable.firstOrNull() ?: 0
        return TabState(base, TabPhase.READY, tab.song, tab.fileName, null, track, sync.copy(track = track))
    }

    /** Importe un fichier choisi par l'utilisateur ; renvoie un message à afficher (succès ou raison de l'échec). */
    suspend fun import(base: String, uri: Uri): String {
        return try {
            val tab = store.import(base, uri)
            val sync = TabSync()
            settings.saveTabSync(base, sync)
            _state.value = ready(base, tab, sync)
            "Tablature importée : ${tab.fileName}"
        } catch (e: GpFormatException) {
            e.message ?: "Fichier Guitar Pro illisible."
        } catch (e: Exception) {
            Log.e(TAG, "Import impossible : $base", e)
            "Import impossible : ${e.message ?: e.javaClass.simpleName}"
        }
    }

    suspend fun remove(base: String): String {
        val removed = store.remove(base)
        if (_state.value.base == base) _state.value = TabState(base = base, phase = TabPhase.NONE)
        return if (removed) "Tablature supprimée." else "Aucune tablature à supprimer."
    }

    fun setTrack(index: Int) {
        val s = _state.value
        val song = s.song ?: return
        if (index !in song.tracks.indices) return
        _state.update { it.copy(trackIndex = index, sync = it.sync.copy(track = index)) }
        scheduleSave()
    }

    fun setSync(offsetMs: Long = _state.value.sync.offsetMs, scale: Double = _state.value.sync.scale) {
        _state.update {
            it.copy(sync = it.sync.copy(offsetMs = offsetMs.coerceIn(-TabSync.MAX_OFFSET_MS, TabSync.MAX_OFFSET_MS), scale = scale.coerceIn(TabSync.MIN_SCALE, TabSync.MAX_SCALE)))
        }
        scheduleSave()
    }

    fun nudgeOffset(deltaMs: Long) = setSync(offsetMs = _state.value.sync.offsetMs + deltaMs)

    fun resetSync() = setSync(offsetMs = 0L, scale = 1.0)

    private fun scheduleSave() {
        val s = _state.value
        val base = s.base ?: return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(400)
            settings.saveTabSync(base, s.sync)
        }
    }

    fun close() {
        loadJob?.cancel()
        _state.value = TabState()
    }

    private companion object {
        const val TAG = "TabController"
    }
}
