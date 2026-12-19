package com.studiotab.app.tabs

import android.net.Uri
import android.util.Log
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.domain.TabSync
import com.studiotab.engine.gp.GpFormatException
import com.studiotab.engine.gp.GpSong
import com.studiotab.engine.gp.GpWriter
import com.studiotab.engine.gp.PdfPageContent
import com.studiotab.engine.gp.PdfTab
import com.studiotab.engine.gp.PdfTabOptions
import com.studiotab.engine.gp.PdfTabOutcome
import com.studiotab.engine.gp.PdfTabReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

enum class PdfPhase { READING, READY, FAILED }

/** Conversion d'un PDF en cours : ce que l'utilisateur voit et règle avant d'enregistrer. */
data class PdfDraft(
    val base: String,
    val fileName: String,
    val phase: PdfPhase,
    val numerator: Int = 4,
    val denominator: Int = 4,
    val tempo: Int = 100,
    val forceSignature: Boolean = false,
    val forceTempo: Boolean = false,
    val report: PdfTabReport? = null,
    val error: String? = null,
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

    private val _pdf = MutableStateFlow<PdfDraft?>(null)
    val pdf: StateFlow<PdfDraft?> = _pdf
    private var pdfPages: List<PdfPageContent>? = null
    private var pdfSong: GpSong? = null
    private var pdfJob: Job? = null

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

    // ───────────────────────── Conversion d'un PDF ─────────────────────────

    /** Lit le PDF choisi puis le convertit avec les réglages par défaut ; l'utilisateur peut ensuite corriger signature et tempo. */
    fun startPdf(base: String, uri: Uri) {
        pdfJob?.cancel()
        pdfPages = null
        pdfSong = null
        _pdf.value = PdfDraft(base, "PDF", PdfPhase.READING)
        pdfJob = scope.launch {
            val fileName = withContext(Dispatchers.IO) { store.displayName(uri) } ?: "PDF"
            _pdf.value = PdfDraft(base, fileName, PdfPhase.READING)
            try {
                val pages = store.readPdf(uri)
                pdfPages = pages
                convertPdf(PdfDraft(base, fileName, PdfPhase.READING))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: PdfReadException) {
                _pdf.value = PdfDraft(base, fileName, PdfPhase.FAILED, error = e.message)
            } catch (e: GpFormatException) {
                _pdf.value = PdfDraft(base, fileName, PdfPhase.FAILED, error = e.message)
            } catch (e: Throwable) {
                Log.e(TAG, "Lecture du PDF impossible : $base", e)
                _pdf.value = PdfDraft(base, fileName, PdfPhase.FAILED, error = "Ce PDF n'a pas pu être lu (${e.message ?: e.javaClass.simpleName}).")
            }
        }
    }

    private suspend fun convertPdf(from: PdfDraft) {
        val pages = pdfPages ?: return
        val options = PdfTabOptions(
            numerator = from.numerator, denominator = from.denominator, tempo = from.tempo,
            title = from.base, forceSignature = from.forceSignature, forceTempo = from.forceTempo,
        )
        val outcome = withContext(Dispatchers.Default) { PdfTab.convert(pages, options) }
        when (outcome) {
            is PdfTabOutcome.Failed -> {
                pdfSong = null
                _pdf.value = from.copy(phase = PdfPhase.FAILED, report = null, error = outcome.reason)
            }
            is PdfTabOutcome.Ok -> {
                pdfSong = outcome.song
                val sig = outcome.report.signature.split('/')
                _pdf.value = from.copy(
                    phase = PdfPhase.READY, report = outcome.report, error = null,
                    numerator = sig[0].toInt(), denominator = sig[1].toInt(), tempo = outcome.report.tempo,
                )
            }
        }
    }

    fun setPdfSignature(numerator: Int, denominator: Int) {
        val d = _pdf.value ?: return
        if (d.phase == PdfPhase.READING) return
        pdfJob?.cancel()
        pdfJob = scope.launch { convertPdf(d.copy(numerator = numerator, denominator = denominator, forceSignature = true)) }
    }

    fun setPdfTempo(tempo: Int) {
        val d = _pdf.value ?: return
        if (d.phase == PdfPhase.READING) return
        pdfJob?.cancel()
        pdfJob = scope.launch { convertPdf(d.copy(tempo = tempo.coerceIn(30, 300), forceTempo = true)) }
    }

    fun cancelPdf() {
        pdfJob?.cancel()
        pdfPages = null
        pdfSong = null
        _pdf.value = null
    }

    /** Écrit la partition convertie dans « 4 Tablatures » et l'ouvre dans le lecteur de tablature. */
    suspend fun savePdf(): String {
        val d = _pdf.value ?: return "Aucune conversion en cours."
        val song = pdfSong ?: return "Rien à enregistrer."
        return try {
            val bytes = GpWriter.write(song)
            val tab = store.saveBytes(d.base, "${d.base}.gp5", bytes)
            val sync = TabSync()
            settings.saveTabSync(d.base, sync)
            _state.value = ready(d.base, tab, sync)
            cancelPdf()
            "Tablature enregistrée : ${tab.fileName}. Elle a été devinée d'après le PDF : vérifiez-la."
        } catch (e: Exception) {
            Log.e(TAG, "Enregistrement impossible : ${d.base}", e)
            "Enregistrement impossible : ${e.message ?: e.javaClass.simpleName}"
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
