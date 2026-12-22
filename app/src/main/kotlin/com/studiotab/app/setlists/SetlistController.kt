package com.studiotab.app.setlists

import android.util.Log
import com.studiotab.app.data.library.LibraryRepository
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.player.PlayerController
import com.studiotab.engine.practice.Setlist
import com.studiotab.engine.practice.Setlists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SetlistsUi(
    val lists: List<Setlist> = emptyList(),
    /** La liste que l'on est en train de jouer, ou null. */
    val playingId: String? = null,
    /** Charger le morceau suivant quand un morceau se termine. */
    val autoAdvance: Boolean = true,
    val message: String? = null,
) {
    val playing: Setlist? get() = lists.firstOrNull { it.id == playingId }
}

/** Les listes de morceaux et l'enchaînement pendant qu'on en joue une. Les appels viennent du fil principal. */
class SetlistController(
    private val store: SetlistStore,
    private val player: PlayerController,
    private val settings: SettingsRepository,
    library: LibraryRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(SetlistsUi(lists = store.load()))
    val ui: StateFlow<SetlistsUi> = _ui

    /** Morceaux que le lecteur peut ouvrir : ceux dont les pistes sont séparées. */
    private var playable: Set<String> = emptySet()

    init {
        scope.launch { library.observeSongs().collect { songs -> playable = songs.filter { it.hasStems }.map { it.baseName }.toSet() } }
        scope.launch { settings.autoAdvance.collect { on -> _ui.update { it.copy(autoAdvance = on) } } }
    }

    fun create(name: String): String? {
        val (lists, created) = Setlists.create(_ui.value.lists, name) ?: run {
            say("Liste non créée : nom vide, ou ${Setlists.MAX_LISTS} listes déjà gardées.")
            return null
        }
        commit(lists)
        return created.id
    }

    fun rename(id: String, name: String) = commit(Setlists.rename(_ui.value.lists, id, name))
    fun delete(id: String) = commit(Setlists.delete(_ui.value.lists, id))
    fun add(id: String, base: String) = commit(Setlists.add(_ui.value.lists, id, base))
    fun remove(id: String, base: String) = commit(Setlists.remove(_ui.value.lists, id, base))
    fun move(id: String, index: Int, delta: Int) = commit(Setlists.move(_ui.value.lists, id, index, delta))
    fun songRenamed(oldBase: String, newBase: String) = commit(Setlists.songRenamed(_ui.value.lists, oldBase, newBase))

    fun setAutoAdvance(on: Boolean) {
        scope.launch { settings.setAutoAdvance(on) }
    }

    /** Commence à jouer la liste : ouvre [from] (ou le premier morceau jouable) dans le lecteur. Faux si rien n'est jouable. */
    fun start(id: String, from: String? = null): Boolean {
        val list = _ui.value.lists.firstOrNull { it.id == id } ?: return false
        val first = from?.takeIf { it in playable } ?: list.songs.firstOrNull { it in playable }
        if (first == null) {
            say("Aucun morceau de cette liste n'a ses pistes séparées : le lecteur ne peut pas encore les ouvrir.")
            return false
        }
        _ui.update { it.copy(playingId = id) }
        player.load(first)
        return true
    }

    fun leave() = _ui.update { it.copy(playingId = null) }

    /** Morceau voisin dans la liste en cours, ou null (pas de liste, ou bout de liste). */
    fun neighbour(step: Int): String? {
        val list = _ui.value.playing ?: return null
        return Setlists.neighbour(list.songs, player.state.value.base, step) { it in playable }
    }

    /** Charge le morceau suivant (1) ou précédent (-1) de la liste, à l'arrêt. */
    fun step(delta: Int) {
        if (_ui.value.playing == null) {
            say("Ouvrez d'abord un morceau depuis une liste.")
            return
        }
        val next = neighbour(delta)
        if (next == null) say(if (delta > 0) "Fin de la liste." else "Début de la liste.") else player.load(next)
    }

    fun songEnded(base: String) {
        val ui = _ui.value
        if (!ui.autoAdvance || ui.playing == null || player.state.value.base != base) return
        neighbour(1)?.let(player::load)
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    private fun say(text: String) = _ui.update { it.copy(message = text) }

    private fun commit(lists: List<Setlist>) {
        _ui.update { ui -> ui.copy(lists = lists, playingId = ui.playingId?.takeIf { id -> lists.any { it.id == id } }) }
        try {
            store.save(lists)
        } catch (e: Exception) {
            Log.e("Setlists", "Enregistrement impossible", e)
            say(e.message ?: "Impossible d'enregistrer les listes.")
        }
    }
}
