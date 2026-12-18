package com.studiotab.app.analysis

import android.content.Context
import android.util.Log
import com.studiotab.app.audio.AudioDecoder
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.Naming
import com.studiotab.engine.Htdemucs
import com.studiotab.engine.Pcm16File
import com.studiotab.engine.analysis.Instrument
import com.studiotab.engine.analysis.PlannedPreset
import com.studiotab.engine.analysis.PresetPlanner
import com.studiotab.engine.analysis.ToneAnalyzer
import com.studiotab.engine.analysis.ToneReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

sealed interface AnalysisPhase {
    data object Idle : AnalysisPhase
    data class Working(val label: String, val progress: Float) : AnalysisPhase
    class Done(val report: ToneReport, val plan: PlannedPreset, val processingMs: Long) : AnalysisPhase
    data class Failed(val message: String) : AnalysisPhase
}

data class AnalysisUi(
    val base: String? = null,
    val instrument: Instrument = Instrument.GUITAR,
    val phase: AnalysisPhase = AnalysisPhase.Idle,
)

/** Décode une piste séparée (guitare ou basse), la mesure, et prépare le preset proposé. Tout reste sur le téléphone. */
class AnalysisController(
    private val context: Context,
    private val storage: StorageRepository,
    private val saf: Saf,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _ui = MutableStateFlow(AnalysisUi())
    val ui: StateFlow<AnalysisUi> = _ui
    private var job: Job? = null

    fun open(base: String) {
        if (_ui.value.base != base) {
            job?.cancel()
            _ui.value = AnalysisUi(base = base)
        }
    }

    fun setInstrument(instrument: Instrument) {
        if (_ui.value.phase is AnalysisPhase.Working) return
        _ui.update { it.copy(instrument = instrument, phase = AnalysisPhase.Idle) }
    }

    fun reset() {
        job?.cancel()
        _ui.update { it.copy(phase = AnalysisPhase.Idle) }
    }

    fun analyze() {
        val base = _ui.value.base ?: return
        val instrument = _ui.value.instrument
        job?.cancel()
        _ui.update { it.copy(phase = AnalysisPhase.Working("Lecture de la piste…", 0f)) }
        job = scope.launch {
            val temp = File(context.cacheDir, "analysis").apply { deleteRecursively(); mkdirs() }
            try {
                val t0 = System.nanoTime()
                val file = decodeStem(base, instrument, temp)
                val mono = readMono(file)
                val report = ToneAnalyzer.analyze(mono, Htdemucs.SAMPLE_RATE, instrument) { f ->
                    _ui.update { it.copy(phase = AnalysisPhase.Working("Mesure du son…", 0.3f + 0.7f * f)) }
                }
                val plan = PresetPlanner.plan(report)
                val ms = (System.nanoTime() - t0) / 1_000_000
                _ui.update { it.copy(phase = AnalysisPhase.Done(report, plan, ms)) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Analyse impossible : $base", e)
                _ui.update { it.copy(phase = AnalysisPhase.Failed(e.message ?: e.javaClass.simpleName)) }
            } finally {
                temp.deleteRecursively()
            }
        }
    }

    private suspend fun decodeStem(base: String, instrument: Instrument, workDir: File): File {
        val layout = storage.layout() ?: throw IOException("Le dossier « Backing Tracks » n'est pas accessible.")
        val dir = saf.findChild(layout.stems, base)?.takeIf { it.isDir }
            ?: throw IOException("Pas de pistes séparées pour ce morceau : séparez-le d'abord.")
        val stemName = if (instrument == Instrument.GUITAR) "guitare" else "basse"
        val entry = saf.list(dir.asFolder).filter { !it.isDir }
            .firstOrNull { Naming.stem(it.name).equals(stemName, ignoreCase = true) }
            ?: throw IOException("Piste manquante : $stemName")
        val out = File(workDir, "$stemName.pcm")
        val result = AudioDecoder(context).decode(
            entry.uri, out, { f -> _ui.update { it.copy(phase = AnalysisPhase.Working("Lecture de la piste…", 0.3f * f)) } },
            { false }, preferFloat = false, pcm16 = true,
        )
        if (result.peak < 1e-4f) {
            throw IOException(
                "La piste « $stemName » est muette. Elle date peut-être d'une ancienne version : " +
                    "supprimez les pistes de ce morceau et séparez-le de nouveau.",
            )
        }
        return out
    }

    /** Mélange les deux canaux en un seul, en flottants. */
    private fun readMono(file: File): FloatArray {
        Pcm16File(file).use { pcm ->
            val frames = pcm.frames.toInt()
            val mono = FloatArray(frames)
            val l = FloatArray(CHUNK)
            val r = FloatArray(CHUNK)
            var pos = 0
            while (pos < frames) {
                val n = minOf(CHUNK, frames - pos)
                pcm.read(pos.toLong(), n, l, r)
                for (i in 0 until n) mono[pos + i] = 0.5f * (l[i] + r[i])
                pos += n
            }
            return mono
        }
    }

    private companion object {
        const val TAG = "StudioTab-Analyse"
        const val CHUNK = 65_536
    }
}
