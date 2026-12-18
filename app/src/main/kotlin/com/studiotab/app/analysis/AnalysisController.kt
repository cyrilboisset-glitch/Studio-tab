package com.studiotab.app.analysis

import android.util.Log
import com.studiotab.app.player.PreparationManager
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

/**
 * Mesure une piste séparée (guitare ou basse) et prépare le preset proposé. Tout reste sur le téléphone.
 * La piste vient des pistes préparées (voir [PreparationManager]) : si elles ne le sont pas encore, la préparation est
 * lancée en arrière-plan et l'analyse reprend toute seule à sa fin. Chaque morceau garde son propre état :
 * on peut quitter l'écran, ouvrir un autre morceau, et retrouver son résultat plus tard.
 */
class AnalysisController(
    private val preparation: PreparationManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _ui = MutableStateFlow(AnalysisUi())
    val ui: StateFlow<AnalysisUi> = _ui

    private val perSong = HashMap<String, AnalysisUi>()
    private val jobs = HashMap<String, Job>()
    private var current: String? = null

    /** Met à jour l'état d'un morceau, et l'écran si c'est le morceau affiché. */
    private fun update(base: String, change: (AnalysisUi) -> AnalysisUi) {
        val next = synchronized(perSong) { change(perSong[base] ?: AnalysisUi(base = base)).also { perSong[base] = it } }
        if (current == base) _ui.value = next
    }

    fun open(base: String) {
        current = base
        _ui.value = synchronized(perSong) { perSong[base] } ?: AnalysisUi(base = base)
    }

    fun setInstrument(instrument: Instrument) {
        val base = current ?: return
        if (_ui.value.phase is AnalysisPhase.Working) return
        update(base) { it.copy(instrument = instrument, phase = AnalysisPhase.Idle) }
    }

    fun reset() {
        val base = current ?: return
        jobs.remove(base)?.cancel()
        update(base) { it.copy(phase = AnalysisPhase.Idle) }
    }

    fun analyze() {
        val base = current ?: return
        val instrument = _ui.value.instrument
        jobs.remove(base)?.cancel()
        update(base) { it.copy(instrument = instrument, phase = AnalysisPhase.Working("Préparation des pistes…", 0f)) }
        jobs[base] = scope.launch {
            try {
                val t0 = System.nanoTime()
                val stemFile = stemFile(base, instrument)
                update(base) { it.copy(phase = AnalysisPhase.Working("Lecture de la piste…", 0.3f)) }
                val mono = readMono(stemFile)
                if (mono.isEmpty() || mono.all { it == 0f }) {
                    throw IOException(
                        "La piste « ${stemName(instrument)} » est muette. Elle date peut-être d'une ancienne version : " +
                            "supprimez les pistes de ce morceau et séparez-le de nouveau.",
                    )
                }
                val report = ToneAnalyzer.analyze(mono, Htdemucs.SAMPLE_RATE, instrument) { f ->
                    update(base) { it.copy(phase = AnalysisPhase.Working("Mesure du son…", 0.35f + 0.65f * f)) }
                }
                val plan = PresetPlanner.plan(report)
                val ms = (System.nanoTime() - t0) / 1_000_000
                update(base) { it.copy(phase = AnalysisPhase.Done(report, plan, ms)) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Analyse impossible : $base", e)
                update(base) { it.copy(phase = AnalysisPhase.Failed(e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    private fun stemName(instrument: Instrument) = if (instrument == Instrument.GUITAR) "guitare" else "basse"

    /** Le fichier PCM préparé de la piste : la préparation est lancée et attendue si besoin. */
    private suspend fun stemFile(base: String, instrument: Instrument): File {
        val files = preparation.awaitReady(base) { fraction, note ->
            update(base) { it.copy(phase = AnalysisPhase.Working(note ?: "Préparation des pistes…", 0.3f * fraction)) }
        }
        return files[Naming.STEM_NAMES.indexOf(stemName(instrument))]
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
