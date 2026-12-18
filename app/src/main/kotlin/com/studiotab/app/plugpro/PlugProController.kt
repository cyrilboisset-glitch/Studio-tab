package com.studiotab.app.plugpro

import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.engine.plugpro.BleMidi
import com.studiotab.engine.plugpro.BleMidiParser
import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.plugpro.PlugProProtocol
import com.studiotab.engine.plugpro.PlugProProtocol.Incoming
import com.studiotab.engine.plugpro.PresetAssembler
import com.studiotab.engine.plugpro.SaveGuard
import com.studiotab.engine.plugpro.TunerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Ce que l'accordeur affiche. [cents] : 50 = juste, 0 à 100. */
data class TunerUi(
    val on: Boolean = false,
    val note: Int = 0,
    val string: Int = 0,
    val cents: Int = 50,
    val mode: TunerMode = TunerMode.GUITAR_STANDARD,
    val referencePitch: Int = 10,
    val muted: Boolean = false,
    val lastReadingAt: Long = 0L,
)

data class PlugProUi(
    val link: PlugProLink.State = PlugProLink.State.Disconnected,
    val firmware: String? = null,
    /** Preset actif sur l'appareil (0 à 6), s'il est connu. */
    val current: Int? = null,
    /** Presets lus sur l'appareil (tels qu'enregistrés). */
    val presets: Map<Int, PlugProPreset> = emptyMap(),
    val loadingPresets: Boolean = false,
    val reservedSlot: Int = 6,
    /** Brouillon du preset réservé : ce que l'on est en train d'éditer. */
    val draft: PlugProPreset? = null,
    val dirty: Boolean = false,
    /** Compteur : change à chaque modification, pour que l'écran se redessine (le brouillon est modifiable). */
    val draftVersion: Int = 0,
    val saving: Boolean = false,
    val tuner: TunerUi = TunerUi(),
    val message: String? = null,
)

/**
 * Chef d'orchestre du pont Plug Pro : lit les presets, applique les réglages en direct, enregistre dans le
 * preset réservé après confirmation, pilote l'accordeur.
 *
 * Règle de sécurité : la seule commande qui écrit dans la mémoire de l'appareil est
 * [PlugProProtocol.savePreset], et elle ne part que via [SaveGuard] (preset réservé + confirmation).
 */
class PlugProController(
    private val link: PlugProLink,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _ui = MutableStateFlow(PlugProUi())
    val ui: StateFlow<PlugProUi> = _ui
    val found get() = link.found

    private val parser = BleMidiParser()
    private val assembler = PresetAssembler()
    private var loadJob: Job? = null
    private var orderOnDevice: List<Int>? = null

    init {
        scope.launch { link.state.collect(::onLinkState) }
        scope.launch {
            link.incoming.collect { packet ->
                for (event in parser.feed(packet)) onIncoming(PlugProProtocol.decode(event))
            }
        }
        scope.launch {
            settings.data.collect { s ->
                val old = _ui.value.reservedSlot
                _ui.update { it.copy(reservedSlot = s.plugProSlot) }
                if (old != s.plugProSlot) resetDraftFromDevice()
            }
        }
    }

    // ------------------------------------------------------------------ connexion

    fun isSupported() = link.isSupported()
    fun hasPermissions() = link.hasPermissions()
    fun isBluetoothOn() = link.isBluetoothOn()
    fun scan() = link.startScan()
    fun stopScan() = link.stopScan()

    fun connect(address: String, name: String) {
        parser.reset()
        link.connect(address, name)
        scope.launch { settings.setPlugProDevice(address, name) }
    }

    fun disconnect() {
        stopTuner()
        link.disconnect()
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    private fun onLinkState(s: PlugProLink.State) {
        _ui.update { it.copy(link = s) }
        if (s is PlugProLink.State.Ready) {
            loadJob?.cancel()
            loadJob = scope.launch { initialLoad() }
        } else if (s is PlugProLink.State.Disconnected || s is PlugProLink.State.Failed) {
            loadJob?.cancel()
            _ui.update { it.copy(loadingPresets = false, current = null, tuner = it.tuner.copy(on = false)) }
        }
    }

    /** Séquence de connexion : bonjour, lecture des 7 presets, preset actif. */
    private suspend fun initialLoad() {
        _ui.update { it.copy(loadingPresets = true) }
        link.send(PlugProProtocol.requestFirmware())
        delay(300)
        for (i in 0 until PlugProProtocol.PRESET_COUNT) {
            val before = _ui.value.presets[i]
            link.send(PlugProProtocol.requestPreset(i))
            withTimeoutOrNull(3_000) {
                while (_ui.value.presets[i] === before) delay(40)
            }
        }
        link.send(PlugProProtocol.requestModuleOrder())
        link.send(PlugProProtocol.requestCurrentPreset())
        delay(400)
        _ui.update { it.copy(loadingPresets = false) }
        if (_ui.value.presets.isEmpty()) {
            _ui.update {
                it.copy(message = "Le Plug Pro est connecté mais n'a pas envoyé ses presets. Fermez l'appli MightyAmp et reconnectez-vous.")
            }
        }
    }

    fun reloadPresets() {
        if (_ui.value.link !is PlugProLink.State.Ready) return
        loadJob?.cancel()
        loadJob = scope.launch { initialLoad() }
    }

    // ------------------------------------------------------------------ réception

    private fun onIncoming(m: Incoming) {
        when (m) {
            is Incoming.PresetPiece -> assembler.add(m)?.let { (index, payload) ->
                val p = PlugProPreset.fromPayload(payload) ?: return
                _ui.update { u ->
                    val presets = u.presets + (index to p)
                    // Le brouillon part du preset réservé lu sur l'appareil, tant qu'il n'est pas modifié.
                    val draft = if (index == u.reservedSlot && !u.dirty) p.copy() else u.draft
                    u.copy(presets = presets, draft = draft, draftVersion = u.draftVersion + 1)
                }
            }
            is Incoming.CurrentPreset -> _ui.update { it.copy(current = m.preset) }
            is Incoming.Firmware -> _ui.update { it.copy(firmware = m.text) }
            is Incoming.ModuleOrder -> orderOnDevice = m.order
            is Incoming.TunerSettings ->
                _ui.update { it.copy(tuner = it.tuner.copy(mode = m.mode, referencePitch = m.referencePitch, muted = m.muted)) }
            is Incoming.TunerReading -> _ui.update { u ->
                val t = u.tuner
                val now = System.currentTimeMillis()
                u.copy(
                    tuner = when (m.kind) {
                        PlugProProtocol.TunerField.STATE -> t.copy(on = m.value == 1)
                        PlugProProtocol.TunerField.NOTE -> t.copy(note = m.value.coerceIn(0, 11), lastReadingAt = now)
                        PlugProProtocol.TunerField.STRING -> t.copy(string = m.value, lastReadingAt = now)
                        PlugProProtocol.TunerField.CENTS -> t.copy(cents = m.value.coerceIn(0, 100), lastReadingAt = now)
                    },
                )
            }
            is Incoming.Cc, is Incoming.Unknown -> Unit
        }
    }

    // ------------------------------------------------------------------ presets

    /** Choisit un preset sur l'appareil (change seulement le preset actif, n'écrit rien). */
    fun selectPreset(index: Int) {
        if (_ui.value.link !is PlugProLink.State.Ready) return
        link.send(PlugProProtocol.selectPreset(index))
        _ui.update { it.copy(current = index) }
        // Le brouillon non enregistré reste appliqué à l'appareil quand on revient sur le preset réservé.
        val u = _ui.value
        if (index == u.reservedSlot && u.dirty) u.draft?.let { sendDraftFull(it) }
    }

    fun setReservedSlot(slot: Int) {
        scope.launch { settings.setPlugProSlot(slot) }
    }

    private fun resetDraftFromDevice() {
        _ui.update { u ->
            u.copy(draft = u.presets[u.reservedSlot]?.copy(), dirty = false, draftVersion = u.draftVersion + 1)
        }
    }

    // ------------------------------------------------------------------ édition en direct

    /**
     * L'éditeur ne travaille que sur le preset réservé. Au premier geste, on le sélectionne sur l'appareil :
     * les autres presets ne sont donc jamais modifiés, même provisoirement.
     */
    private fun ensureReservedSelected(): PlugProPreset? {
        val u = _ui.value
        if (u.link !is PlugProLink.State.Ready) {
            _ui.update { it.copy(message = "Connectez d'abord le Plug Pro.") }
            return null
        }
        val draft = u.draft ?: u.presets[u.reservedSlot]?.copy() ?: PlugProPreset.defaults()
        if (u.current != u.reservedSlot) {
            link.send(PlugProProtocol.selectPreset(u.reservedSlot))
            _ui.update { it.copy(current = it.reservedSlot, draft = draft) }
            // Le preset enregistré vient d'être chargé dans l'appareil : on lui applique notre brouillon.
            if (u.dirty || u.draft == null) sendDraftFull(draft)
        } else if (u.draft == null) {
            _ui.update { it.copy(draft = draft) }
        }
        return draft
    }

    private fun sendDraftFull(p: PlugProPreset) {
        link.sendAll(p.messagesFull(includeOrder = p.order != orderOnDevice)) { msg ->
            if (msg.size == 5 && (msg[2].toInt() and 0xFF) == BleMidi.STATUS_CC) msg[3].toInt() else null
        }
    }

    private fun touched() = _ui.update { it.copy(dirty = true, draftVersion = it.draftVersion + 1) }

    fun setParam(moduleKey: String, paramIndex: Int, value: Int) {
        val d = ensureReservedSelected() ?: return
        val m = d.module(moduleKey)
        if (paramIndex !in m.effect.params.indices) return
        d.setValue(moduleKey, paramIndex, value)
        val p = m.effect.params[paramIndex]
        link.send(PlugProProtocol.setParam(p, m.values[paramIndex]), key = p.cc)
        touched()
    }

    fun setEffect(moduleKey: String, pos: Int) {
        val d = ensureReservedSelected() ?: return
        d.selectEffect(moduleKey, pos)
        val m = d.module(moduleKey)
        link.sendAll(d.messagesForModule(m)) { msg -> msg[3].toInt() }
        touched()
    }

    fun setEnabled(moduleKey: String, on: Boolean) {
        val d = ensureReservedSelected() ?: return
        val m = d.module(moduleKey)
        m.enabled = on
        link.send(PlugProProtocol.setModuleHead(m.def, m.effect.index, on), key = m.def.head)
        touched()
    }

    fun setMaster(value: Int) {
        val d = ensureReservedSelected() ?: return
        d.master = value.coerceIn(0, 100)
        link.send(PlugProProtocol.setMasterLevel(d.master), key = PlugProProtocol.CC_MASTER)
        touched()
    }

    /** Remplace le brouillon (utilisé par l'analyse de son, phase 6) et l'applique en direct. */
    fun applyDraft(preset: PlugProPreset) {
        if (ensureReservedSelected() == null) return
        _ui.update { it.copy(draft = preset) }
        sendDraftFull(preset)
        touched()
    }

    /** Abandonne les modifications : revient au preset tel qu'enregistré dans l'appareil. */
    fun revertDraft() {
        resetDraftFromDevice()
        val d = _ui.value.draft ?: return
        if (_ui.value.link is PlugProLink.State.Ready && _ui.value.current == _ui.value.reservedSlot) sendDraftFull(d)
    }

    // ------------------------------------------------------------------ enregistrement

    /**
     * Enregistre le brouillon dans le preset réservé. [confirmed] doit être vrai : l'écran n'appelle cette
     * fonction qu'après la confirmation de l'utilisateur. Le garde-fou refuse tout autre emplacement.
     */
    fun saveDraft(confirmed: Boolean) {
        val u = _ui.value
        val draft = u.draft ?: return
        if (u.link !is PlugProLink.State.Ready) {
            _ui.update { it.copy(message = "Connectez d'abord le Plug Pro.") }
            return
        }
        val slot = u.reservedSlot
        val save = try {
            SaveGuard(slot).saveMessage(slot, confirmed)
        } catch (e: IllegalStateException) {
            _ui.update { it.copy(message = e.message) }
            return
        }
        _ui.update { it.copy(saving = true) }
        scope.launch {
            // 1. On sélectionne le preset réservé et on lui applique tout le brouillon.
            link.send(PlugProProtocol.selectPreset(slot))
            delay(300)
            sendDraftFull(draft)
            link.awaitIdle()
            // 2. Enregistrement dans la mémoire permanente, uniquement du preset réservé.
            link.send(save, withResponse = true)
            link.awaitIdle()
            delay(500)
            // 3. On relit le preset pour montrer ce que l'appareil a vraiment gardé.
            link.send(PlugProProtocol.requestPreset(slot))
            _ui.update {
                it.copy(
                    saving = false, dirty = false, current = slot,
                    message = "Preset ${slot + 1} enregistré sur le Plug Pro.",
                )
            }
        }
    }

    // ------------------------------------------------------------------ accordeur

    fun startTuner() {
        if (_ui.value.link !is PlugProLink.State.Ready) return
        val t = _ui.value.tuner
        link.send(PlugProProtocol.requestTunerSettings())
        link.send(PlugProProtocol.setTuner(true, t.mode, t.referencePitch, t.muted))
        _ui.update { it.copy(tuner = it.tuner.copy(on = true)) }
    }

    fun stopTuner() {
        val u = _ui.value
        if (u.link is PlugProLink.State.Ready && u.tuner.on) {
            link.send(PlugProProtocol.setTuner(false, u.tuner.mode, u.tuner.referencePitch, u.tuner.muted))
        }
        _ui.update { it.copy(tuner = it.tuner.copy(on = false)) }
    }

    fun setTunerMode(mode: TunerMode) = updateTuner { it.copy(mode = mode) }
    fun setTunerReference(value: Int) = updateTuner { it.copy(referencePitch = value.coerceIn(0, 20)) }
    fun setTunerMuted(muted: Boolean) = updateTuner { it.copy(muted = muted) }

    private fun updateTuner(change: (TunerUi) -> TunerUi) {
        _ui.update { it.copy(tuner = change(it.tuner)) }
        val t = _ui.value.tuner
        if (_ui.value.link is PlugProLink.State.Ready && t.on) {
            link.send(PlugProProtocol.setTuner(true, t.mode, t.referencePitch, t.muted))
        }
    }
}
