package com.studiotab.app.correction

import android.content.Context
import android.util.Log
import com.studiotab.app.analysis.AnalysisController
import com.studiotab.app.analysis.AnalysisPhase
import com.studiotab.app.plugpro.PlugProController
import com.studiotab.app.sim.LiveRig
import com.studiotab.app.sim.SimController
import com.studiotab.engine.analysis.Correction
import com.studiotab.engine.analysis.CorrectionAdvisor
import com.studiotab.engine.analysis.ToneAnalyzer
import com.studiotab.engine.analysis.ToneReport
import com.studiotab.engine.plugpro.PlugProPreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Où se trouve le son à corriger. */
enum class CorrectionTarget(val label: String) {
    PLUG_PRO("Plug Pro (USB-C, mode Normal)"),
    SIMULATOR("Simulateur de l'appli"),
}

sealed interface CorrectionPhase {
    data object Idle : CorrectionPhase
    data class Recording(val elapsed: Double, val total: Int, val peak: Float) : CorrectionPhase
    data object Analyzing : CorrectionPhase
    class Done(val correction: Correction, val take: ToneReport) : CorrectionPhase
    data class Failed(val message: String) : CorrectionPhase
}

data class CorrectionUi(
    val target: CorrectionTarget = CorrectionTarget.PLUG_PRO,
    val selectedInput: Int? = null,
    val seconds: Int = 30,
    val round: Int = 1,
    val phase: CorrectionPhase = CorrectionPhase.Idle,
    val applied: Boolean = false,
)

/**
 * Boucle de correction : enregistre ce que vous jouez à travers le preset, le compare à la piste d'origine
 * (déjà analysée) et propose des corrections, tour après tour. Tout reste sur le téléphone.
 */
class CorrectionController(
    context: Context,
    private val analysis: AnalysisController,
    private val rig: LiveRig,
    private val sim: SimController,
    private val plugPro: PlugProController,
) {
    private val capture = AudioCapture(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _ui = MutableStateFlow(CorrectionUi())
    val ui: StateFlow<CorrectionUi> = _ui
    private var job: Job? = null
    @Volatile private var stopRequested = false

    /** Rapport de la piste d'origine, tel que mesuré à l'écran d'analyse. */
    private fun reference(): ToneReport? = (analysis.ui.value.phase as? AnalysisPhase.Done)?.report

    fun inputs() = rig.inputDevices()

    fun setTarget(t: CorrectionTarget) = _ui.update { it.copy(target = t, phase = CorrectionPhase.Idle, applied = false) }
    fun selectInput(id: Int) = _ui.update { it.copy(selectedInput = id) }
    fun setSeconds(s: Int) = _ui.update { it.copy(seconds = s.coerceIn(10, 90)) }
    fun reset() { stopRequested = true; job?.cancel(); _ui.value = CorrectionUi(target = _ui.value.target, selectedInput = _ui.value.selectedInput, seconds = _ui.value.seconds) }

    private fun currentPreset(): PlugProPreset? = when (_ui.value.target) {
        CorrectionTarget.PLUG_PRO -> plugPro.ui.value.draft
        CorrectionTarget.SIMULATOR -> sim.ui.value.preset
    }

    /** Enregistre une prise (ou arrête celle en cours : le début enregistré est alors analysé) puis la compare. */
    fun record() {
        val ref = reference()
        val preset = currentPreset()
        if (ref == null) { fail("Analysez d'abord une piste (écran « Analyse du son »)."); return }
        if (preset == null) { fail(if (_ui.value.target == CorrectionTarget.PLUG_PRO) "Connectez le Plug Pro et ouvrez son éditeur." else "Preset du simulateur indisponible."); return }
        job?.cancel()
        stopRequested = false
        val st = _ui.value
        _ui.update { it.copy(phase = CorrectionPhase.Recording(0.0, st.seconds, 0f), applied = false) }
        job = scope.launch {
            try {
                val rate = capture.sampleRate
                val samples: FloatArray = if (st.target == CorrectionTarget.SIMULATOR) {
                    if (!rig.ui.value.running) throw IllegalStateException("Démarrez le simulateur (écran Simulateur) avant d'enregistrer.")
                    rig.beginTap(st.seconds, rig.ui.value.sampleRate)
                    while (rig.tapSeconds < st.seconds && !stopRequested) {
                        if (!rig.ui.value.running) break
                        _ui.update { it.copy(phase = CorrectionPhase.Recording(rig.tapSeconds, st.seconds, rig.ui.value.outPeak)) }
                        delay(100)
                    }
                    rig.endTap() ?: FloatArray(0)
                } else {
                    val device = rig.inputDevices().firstOrNull { it.id == st.selectedInput }
                    capture.record(device, st.seconds, { stopRequested }) { elapsed, peak ->
                        _ui.update { it.copy(phase = CorrectionPhase.Recording(elapsed, st.seconds, peak)) }
                    }
                }
                analyzeTake(samples, if (st.target == CorrectionTarget.SIMULATOR) rig.ui.value.sampleRate.coerceAtLeast(8000) else rate, ref, preset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Prise impossible", e)
                fail(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Arrête l'enregistrement en cours : ce qui a été capté jusque-là est analysé (au moins 10 s). */
    fun stopRecording() {
        if (_ui.value.phase is CorrectionPhase.Recording) stopRequested = true
    }

    private fun analyzeTake(samples: FloatArray, rate: Int, ref: ToneReport, preset: PlugProPreset) {
        _ui.update { it.copy(phase = CorrectionPhase.Analyzing) }
        if (samples.size < rate * 6) throw IllegalStateException("Prise trop courte (${samples.size / rate} s) : jouez au moins 10 secondes.")
        val take = ToneAnalyzer.analyze(samples, rate, ref.instrument)
        val correction = CorrectionAdvisor.advise(ref, take, preset)
        _ui.update { it.copy(phase = CorrectionPhase.Done(correction, take)) }
    }

    /** Applique le preset corrigé sur la cible (en direct, sans rien enregistrer dans le Plug Pro). */
    fun applyCorrection() {
        val done = _ui.value.phase as? CorrectionPhase.Done ?: return
        when (_ui.value.target) {
            CorrectionTarget.PLUG_PRO -> plugPro.applyDraft(done.correction.preset)
            CorrectionTarget.SIMULATOR -> sim.replace(done.correction.preset)
        }
        _ui.update { it.copy(applied = true, round = it.round + 1, phase = CorrectionPhase.Idle) }
    }

    private fun fail(msg: String) = _ui.update { it.copy(phase = CorrectionPhase.Failed(msg)) }

    companion object { private const val TAG = "StudioTab-Correction" }

}
