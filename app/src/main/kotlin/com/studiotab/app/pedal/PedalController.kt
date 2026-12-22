package com.studiotab.app.pedal

import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.player.PlayerController
import com.studiotab.app.player.PlayerPhase
import com.studiotab.app.setlists.SetlistController
import com.studiotab.app.studio.StudioController
import com.studiotab.engine.practice.PedalAction
import com.studiotab.engine.practice.PedalMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PedalUi(
    val map: PedalMap = PedalMap.DEFAULT,
    /** Action dont on attend la touche (écran de réglage), ou null. */
    val learning: PedalAction? = null,
    /** Dernière touche reçue pendant que l'écran de réglage est ouvert, pour vérifier la pédale. */
    val lastKey: Int? = null,
)

/**
 * La pédale Bluetooth : un « clavier » qui envoie des touches. Elles ne sont prises en compte que sur les écrans de jeu
 * ([playing]) et sur l'écran de réglage ([configuring]), pour ne pas gêner le reste de l'appli.
 */
class PedalController(
    private val settings: SettingsRepository,
    private val player: PlayerController,
    private val setlists: SetlistController,
    private val studio: StudioController,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(PedalUi())
    val ui: StateFlow<PedalUi> = _ui

    var playing = false
    var configuring = false
        set(value) {
            field = value
            if (!value) _ui.update { it.copy(learning = null, lastKey = null) }
        }

    /** Touches dont on a pris l'appui : leur relâchement doit aussi être pris. */
    private val held = HashSet<Int>()

    init {
        scope.launch { settings.pedal.collect { map -> _ui.update { it.copy(map = map) } } }
    }

    /** Vrai si la touche est pour la pédale : l'écran ne doit alors pas la recevoir. */
    fun onKey(keyCode: Int, down: Boolean, repeat: Int): Boolean {
        if (!down) return held.remove(keyCode)
        if (keyCode in PedalMap.RESERVED || (!playing && !configuring)) return false
        val first = repeat == 0
        if (configuring) {
            val learning = _ui.value.learning
            if (learning != null) {
                if (first) {
                    val updated = _ui.value.map.assign(keyCode, learning)
                    _ui.update { it.copy(map = updated, learning = null, lastKey = keyCode) }
                    scope.launch { settings.savePedal(updated) }
                }
            } else {
                // Sur l'écran de réglage, une touche affectée est montrée mais n'agit pas ; les autres gardent leur rôle.
                if (_ui.value.map.action(keyCode) == null) return false
                _ui.update { it.copy(lastKey = keyCode) }
            }
        } else {
            val action = _ui.value.map.action(keyCode) ?: return false
            // Une touche maintenue ne répète pas l'action.
            if (first) run(keyCode, action)
        }
        held.add(keyCode)
        return true
    }

    /** Une commande reçue hors écran (boutons « suivant » et « précédent » du système). */
    fun press(keyCode: Int) {
        _ui.value.map.action(keyCode)?.let { run(keyCode, it) }
    }

    private fun run(keyCode: Int, action: PedalAction) {
        // Les touches « lecture » et « pause » séparées (casques) gardent leur sens au lieu de basculer.
        val playing = player.state.value.playing
        val redundant = action == PedalAction.PLAY_PAUSE &&
            ((keyCode == PedalMap.KEY_MEDIA_PLAY && playing) || (keyCode == PedalMap.KEY_MEDIA_PAUSE && !playing))
        if (!redundant) perform(action)
    }

    private fun perform(action: PedalAction) {
        // Pendant une prise, seule la lecture reste commandable : changer de morceau ou de position gâcherait la prise.
        if (studio.ui.value.recording) return
        if (player.state.value.phase != PlayerPhase.READY && action != PedalAction.NEXT_SONG && action != PedalAction.PREVIOUS_SONG) return
        when (action) {
            PedalAction.PLAY_PAUSE -> player.togglePlay()
            PedalAction.RESTART -> player.restart()
            PedalAction.NEXT_LOOP -> player.nextLoop()
            PedalAction.LOOP_POINT -> player.cycleLoopPoint()
            PedalAction.NEXT_SONG -> setlists.step(1)
            PedalAction.PREVIOUS_SONG -> setlists.step(-1)
        }
    }

    fun learn(action: PedalAction?) = _ui.update { it.copy(learning = action) }

    fun clear(action: PedalAction) {
        val updated = _ui.value.map.clear(action)
        _ui.update { it.copy(map = updated, learning = null) }
        scope.launch { settings.savePedal(updated) }
    }

    fun reset() {
        _ui.update { it.copy(map = PedalMap.DEFAULT, learning = null) }
        scope.launch { settings.savePedal(null) }
    }
}
