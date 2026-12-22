package com.studiotab.app.profiles

import android.content.ContentResolver
import android.net.Uri
import com.studiotab.app.player.PlayerController
import com.studiotab.app.player.PlayerPhase
import com.studiotab.app.plugpro.PlugProController
import com.studiotab.app.plugpro.PlugProLink
import com.studiotab.engine.plugpro.PresetFile
import com.studiotab.engine.plugpro.PresetImport
import com.studiotab.engine.plugpro.PresetJson
import com.studiotab.engine.plugpro.SongMatch
import com.studiotab.engine.plugpro.summaryLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProfileItem(
    val id: String,
    val name: String,
    val instrument: String?,
    val notes: String?,
    val summary: String,
    /** Morceau visé (« Artiste - Titre »), si le fichier en nommait un. */
    val song: String? = null,
    /** Date d'ajout, pour départager deux profils du même morceau : le plus récent gagne. */
    val modified: Long = 0,
)

/** Compte rendu d'un import, montré dans une fenêtre : ce qui est entré, ou ce qui ne va pas. */
data class ImportReport(val ok: Boolean, val title: String, val lines: List<String>)

data class ProfilesUi(
    val items: List<ProfileItem> = emptyList(),
    /** Envoyer tout seul au Plug Pro le preset du morceau quand on l'ouvre dans le lecteur. */
    val autoSend: Boolean = true,
    /** Choix faits à la main : morceau → instrument → identifiant du profil. */
    val links: Map<String, Map<String, String>> = emptyMap(),
    val report: ImportReport? = null,
    val message: String? = null,
)

/** Profils de presets Plug Pro : import et export en JSON, chargement dans l'éditeur. */
class ProfileController(
    private val store: ProfileStore,
    private val plugPro: PlugProController,
    private val player: PlayerController,
    private val resolver: ContentResolver,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _ui = MutableStateFlow(ProfilesUi())
    val ui: StateFlow<ProfilesUi> = _ui

    /** Ce que l'on sait du lecteur : le morceau ouvert, s'il est prêt, et si la basse ou la guitare sont coupées dans le mix. */
    private data class PlayCtx(val base: String?, val ready: Boolean, val bassSilent: Boolean, val guitarSilent: Boolean)

    /** Le preset déjà envoyé au Plug Pro pour le morceau ouvert, pour ne pas le renvoyer ni changer de son en cours de morceau. */
    private class Applied(val base: String, val slot: String, val itemId: String, val played: String?)

    private var applied: Applied? = null

    init {
        refresh()
        scope.launch {
            combine(
                player.state.map { st ->
                    PlayCtx(st.base, st.phase == PlayerPhase.READY, SongSounds.silent(st.tracks, "basse"), SongSounds.silent(st.tracks, "guitare"))
                }.distinctUntilChanged(),
                // Le Plug Pro est prêt une fois connecté ET ses presets lus : on ne mélange pas nos envois avec cette lecture.
                plugPro.ui.map { it.link is PlugProLink.State.Ready && !it.loadingPresets }.distinctUntilChanged(),
                _ui.map { it.copy(report = null, message = null) }.distinctUntilChanged(),
            ) { ctx, plugReady, ui -> Triple(ctx, plugReady, ui) }
                .collect { (ctx, plugReady, ui) -> autoSend(ctx, plugReady, ui) }
        }
    }

    /**
     * Envoie au Plug Pro (en direct, sans rien enregistrer dedans) le preset du morceau ouvert : à l'ouverture du lecteur,
     * à la connexion du Plug Pro, et quand on change ou remplace le preset du morceau. Le choix guitare ou basse
     * est fait à l'ouverture et ne bouge plus tant que vous ne le changez pas, même si vous coupez une piste ensuite.
     */
    private fun autoSend(ctx: PlayCtx, plugReady: Boolean, ui: ProfilesUi) {
        val base = ctx.base
        if (base == null || !ctx.ready || !plugReady || !ui.autoSend) { applied = null; return }
        val picks = SongSounds.resolve(base, ui.items, ui.links)
        val played = ui.links[base]?.get(ProfileStore.PLAYED)
        val prev = applied?.takeIf { it.base == base && it.played == played }
        val slot = prev?.slot ?: SongSounds.targetSlot(picks, played, ctx.bassSilent, ctx.guitarSilent)
        val pick = slot?.let { picks[it] }
        if (slot == null || pick == null) { applied = null; return }
        if (prev != null && prev.itemId == pick.item.id) return
        val preset = store.list().firstOrNull { it.id == pick.item.id }?.file?.preset ?: return
        plugPro.applyDraft(preset.copy())
        applied = Applied(base, slot, pick.item.id, played)
        say("Son « ${pick.item.name} » (${slot}) envoyé au Plug Pro pour ce morceau. Rien n'est enregistré dans l'appareil.")
    }

    private fun refresh() {
        val items = store.list().map {
            ProfileItem(it.id, it.file.name, it.file.instrument, it.file.notes, it.file.preset.summaryLine(), it.file.song, it.modified)
        }
        _ui.update { it.copy(items = items, links = store.links(), autoSend = store.autoSend()) }
    }

    fun clearReport() = _ui.update { it.copy(report = null) }
    fun clearMessage() = _ui.update { it.copy(message = null) }
    private fun say(text: String) = _ui.update { it.copy(message = text) }

    // ------------------------------------------------------------------ import

    /** Importe le texte JSON collé. Rien n'est gardé si une seule erreur est trouvée. */
    fun importText(text: String) {
        if (text.length > MAX_CHARS) {
            _ui.update { it.copy(report = ImportReport(false, "Texte trop long", listOf("Plus de ${MAX_CHARS / 1_000_000} Mo : ce n'est pas un fichier de presets."))) }
            return
        }
        scope.launch {
            when (val r = PresetJson.parse(text)) {
                is PresetImport.Failed -> _ui.update {
                    it.copy(report = ImportReport(false, "Import refusé : rien n'a été ajouté", r.errors))
                }
                is PresetImport.Ok -> {
                    val kept = try {
                        r.presets.map { store.add(it) }
                    } catch (e: Exception) {
                        _ui.update { it.copy(report = ImportReport(false, "Enregistrement impossible", listOf(e.message ?: "Erreur d'écriture."))) }
                        refresh()
                        return@launch
                    }
                    refresh()
                    val lines = kept.zip(r.presets).map { (k, original) ->
                        val renamed = if (k.file.name != original.name) " (renommé, le nom existait déjà)" else ""
                        val song = k.file.song?.let { s -> SongMatch.slotOf(k.file.instrument)?.let { slot -> " → $slot de « $s »" } }.orEmpty()
                        "« ${k.file.name} »$renamed$song : ${k.file.preset.summaryLine()}"
                    } + r.warnings
                    _ui.update {
                        it.copy(report = ImportReport(true, if (kept.size == 1) "1 profil importé" else "${kept.size} profils importés", lines))
                    }
                }
            }
        }
    }

    fun importUri(uri: Uri) {
        scope.launch {
            val text = try {
                resolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readNBytes(MAX_CHARS + 1)
                    if (bytes.size > MAX_CHARS) null else String(bytes, Charsets.UTF_8)
                }
            } catch (e: Exception) {
                say("Lecture impossible : ${e.message ?: "fichier illisible"}.")
                return@launch
            }
            if (text == null) say("Ce fichier est trop gros ou illisible : ce n'est pas un fichier de presets.")
            else importText(text)
        }
    }

    // ------------------------------------------------------------------ export

    /** JSON de tous les profils, ou de ceux de [ids]. Null s'il n'y en a aucun. */
    fun exportText(ids: Set<String>? = null): String? {
        val list = store.list().filter { ids == null || it.id in ids }.map { it.file }
        return if (list.isEmpty()) null else PresetJson.write(list)
    }

    /** JSON du brouillon de l'éditeur (ce que le Plug Pro joue en ce moment), ou null s'il n'y en a pas. */
    fun exportDraftText(name: String): String? {
        val draft = plugPro.ui.value.draft ?: return null
        return PresetJson.write(listOf(PresetFile(name.trim().ifEmpty { "Mon preset" }, null, null, draft.copy())))
    }

    fun exportToUri(uri: Uri, text: String) {
        scope.launch {
            try {
                resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    ?: throw java.io.IOException("destination fermée")
                say("Fichier enregistré.")
            } catch (e: Exception) {
                say("Écriture impossible : ${e.message ?: "erreur"}.")
            }
        }
    }

    // ------------------------------------------------------------------ profils

    /** Garde le brouillon de l'éditeur comme profil. */
    fun saveDraftAs(name: String) {
        val draft = plugPro.ui.value.draft
        if (draft == null) {
            say("L'éditeur est vide : connectez le Plug Pro pour y charger un preset.")
            return
        }
        scope.launch {
            try {
                val kept = store.add(PresetFile(name.trim().ifEmpty { "Mon preset" }.take(80), null, null, draft.copy()))
                refresh()
                say("Profil « ${kept.file.name} » enregistré.")
            } catch (e: Exception) {
                say(e.message ?: "Enregistrement impossible.")
            }
        }
    }

    /**
     * Colle un JSON pour un morceau et un instrument : le preset est gardé et choisi pour ce morceau, même sans Plug Pro
     * et même si le texte ne cite pas le morceau. Un texte avec plusieurs presets : celui de cet instrument est retenu.
     */
    fun importForSong(base: String, slot: String, text: String) {
        if (slot !in SongMatch.SLOTS) return
        if (text.length > MAX_CHARS) {
            _ui.update { it.copy(report = ImportReport(false, "Texte trop long", listOf("Plus de ${MAX_CHARS / 1_000_000} Mo : ce n'est pas un preset."))) }
            return
        }
        scope.launch {
            when (val r = PresetJson.parse(text)) {
                is PresetImport.Failed -> _ui.update {
                    it.copy(report = ImportReport(false, "Collage refusé : rien n'a été ajouté", r.errors))
                }
                is PresetImport.Ok -> when (val pick = SongSounds.pickForSlot(r.presets, slot, base)) {
                    is SongSounds.PastePick.Fail -> _ui.update {
                        it.copy(report = ImportReport(false, "Collage refusé : rien n'a été ajouté", listOf(pick.reason)))
                    }
                    is SongSounds.PastePick.Ok -> try {
                        val kept = store.add(pick.file)
                        store.setLink(base, slot, kept.id)
                        refresh()
                        val extra = listOfNotNull(pick.note) + r.warnings.filterNot { it.contains("morceau") }
                        if (extra.isEmpty()) say("Preset ${slot} « ${kept.file.name} » enregistré pour ce morceau.")
                        else _ui.update {
                            it.copy(report = ImportReport(true, "Preset $slot enregistré pour ce morceau", listOf("« ${kept.file.name} » : ${kept.file.preset.summaryLine()}") + extra))
                        }
                    } catch (e: Exception) {
                        _ui.update { it.copy(report = ImportReport(false, "Enregistrement impossible", listOf(e.message ?: "Erreur d'écriture."))) }
                    }
                }
            }
        }
    }

    /**
     * Ajoute un preset du catalogue à vos profils. Avec [base], il est aussi choisi pour ce morceau et cet instrument.
     * Ajouter deux fois le même preset ne crée pas de doublon.
     */
    fun addFromCatalog(file: PresetFile, base: String?) {
        val slot = SongMatch.slotOf(file.instrument) ?: return
        scope.launch {
            try {
                val wanted = PresetFile(file.name, slot, file.notes, file.preset, base ?: file.song)
                val text = PresetJson.write(listOf(wanted))
                val kept = store.list().firstOrNull { p ->
                    val f = p.file
                    SongSounds.sameName(f.name, wanted.name) &&
                        PresetJson.write(listOf(PresetFile(wanted.name, f.instrument, f.notes, f.preset, f.song))) == text
                } ?: store.add(wanted)
                if (base != null) store.setLink(base, slot, kept.id)
                refresh()
                say(if (base != null) "Preset $slot « ${kept.file.name} » choisi pour ce morceau." else "« ${kept.file.name} » ajouté à vos profils.")
            } catch (e: Exception) {
                say(e.message ?: "Ajout impossible.")
            }
        }
    }

    /** L'instrument que l'on joue sur ce morceau : « guitare », « basse », ou null pour laisser l'appli décider d'après la piste coupée. */
    fun setPlayed(base: String, slot: String?) {
        scope.launch {
            try {
                store.setPlayed(base, slot)
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Choix impossible.")
            }
        }
    }

    fun setAutoSend(on: Boolean) {
        scope.launch {
            try {
                store.setAutoSend(on)
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Réglage impossible.")
            }
        }
    }

    /** Choisit le profil d'un morceau pour la guitare ou la basse ([id] null : retour au choix automatique, [ProfileStore.NONE] : aucun). */
    fun setSongProfile(base: String, slot: String, id: String?) {
        scope.launch {
            try {
                store.setLink(base, slot, id)
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Choix impossible.")
            }
        }
    }

    /**
     * Le morceau change de nom : ses presets le suivent. Ceux trouvés par le nom sont fixés d'abord,
     * sinon ils seraient perdus avec l'ancien nom.
     */
    suspend fun songRenamed(oldBase: String, newBase: String) = withContext(Dispatchers.IO) {
        try {
            val before = SongSounds.resolve(oldBase, _ui.value.items, _ui.value.links)
            store.moveLinks(oldBase, newBase)
            for ((slot, pick) in before) if (pick != null && !pick.pinned) store.setLink(newBase, slot, pick.item.id)
            refresh()
        } catch (_: Exception) {
            // Le renommage du morceau ne doit pas échouer à cause d'un fichier de choix illisible.
        }
    }

    fun delete(id: String) {
        scope.launch {
            store.delete(id)
            refresh()
        }
    }

    /**
     * Charge le profil dans l'éditeur du Plug Pro : on l'entend tout de suite, mais rien n'est gardé dans
     * l'appareil tant que vous n'avez pas confirmé l'enregistrement du preset réservé.
     */
    fun load(id: String): Boolean {
        val p = store.list().firstOrNull { it.id == id } ?: return false
        if (plugPro.ui.value.link !is PlugProLink.State.Ready) {
            say("Connectez d'abord le Plug Pro (onglet Connexion).")
            return false
        }
        plugPro.applyDraft(p.file.preset.copy())
        say("« ${p.file.name} » est dans l'éditeur. Rien n'est enregistré dans le Plug Pro tant que vous ne confirmez pas.")
        return true
    }

    private companion object {
        const val MAX_CHARS = 2_000_000
    }
}
