package com.studiotab.app.sim

import android.content.Context
import android.media.AudioDeviceInfo
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.plugpro.PresetCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InputChoice(val id: Int, val label: String, val builtInMic: Boolean)

data class SimUi(
    val preset: PlugProPreset = PlugProPreset.defaults(),
    /** Compteur : change à chaque modification, pour que l'écran se redessine (le preset est modifiable). */
    val version: Int = 0,
    val inputs: List<InputChoice> = emptyList(),
    val selectedInput: Int? = null,
    val inputGainDb: Int = 0,
    val message: String? = null,
)

/** Le preset du simulateur d'ampli, son entrée audio, et le moteur temps réel [LiveRig]. */
class SimController(
    context: Context,
    private val settings: SettingsRepository,
    val rig: LiveRig,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _ui = MutableStateFlow(SimUi())
    val ui: StateFlow<SimUi> = _ui

    private val pending = Channel<PlugProPreset>(Channel.CONFLATED)
    private var saveJob: Job? = null
    private var devices: List<AudioDeviceInfo> = emptyList()

    init {
        // La préparation des blocs (calibrage de volume) se fait hors du fil d'interface.
        scope.launch { for (p in pending) rig.apply(p) }
        scope.launch {
            val saved = settings.loadSimPreset()?.let(PresetCodec::decode)
            val gain = settings.loadSimInputGain()
            _ui.update { it.copy(preset = saved ?: defaultPreset(), version = it.version + 1, inputGainDb = gain) }
            rig.inputGainDb = gain.toDouble()
        }
    }

    /** Preset de départ : un ampli clair avec son baffle, un peu de réverbération. */
    private fun defaultPreset(): PlugProPreset = PlugProPreset.defaults()

    fun refreshInputs() {
        devices = rig.inputDevices()
        val choices = devices.map { InputChoice(it.id, LiveRig.deviceName(it), it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) }
            .sortedBy { it.builtInMic } // les entrées USB / prise d'abord, le micro du téléphone en dernier
        _ui.update { st ->
            val keep = st.selectedInput?.takeIf { id -> choices.any { it.id == id } }
            st.copy(inputs = choices, selectedInput = keep ?: choices.firstOrNull()?.id)
        }
    }

    fun selectInput(id: Int) = _ui.update { it.copy(selectedInput = id) }

    fun start() {
        refreshInputs()
        val st = _ui.value
        val device = devices.firstOrNull { it.id == st.selectedInput }
        rig.start(device, st.preset.copy())
    }

    fun stop() = rig.stop()

    fun setInputGain(db: Int) {
        _ui.update { it.copy(inputGainDb = db) }
        rig.inputGainDb = db.toDouble()
        scope.launch { settings.saveSimInputGain(db) }
    }

    fun setParam(module: String, index: Int, value: Int) = change { it.setValue(module, index, value) }
    fun setEffect(module: String, pos: Int) = change { it.selectEffect(module, pos) }
    fun setEnabled(module: String, on: Boolean) = change { it.module(module).enabled = on }
    fun setMaster(value: Int) = change { it.master = value.coerceIn(0, 100) }

    /** Remplace tout le preset (copié du Plug Pro, ou proposé par l'analyse du son). */
    fun replace(preset: PlugProPreset) = change(copyFrom = preset) { }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    private fun change(copyFrom: PlugProPreset? = null, edit: (PlugProPreset) -> Unit) {
        val next = (copyFrom ?: _ui.value.preset).copy().also(edit)
        _ui.update { it.copy(preset = next, version = it.version + 1) }
        pending.trySend(next.copy())
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(600)
            settings.saveSimPreset(PresetCodec.encode(next))
        }
    }

    @Suppress("unused")
    private val keepContext = appContext
}
