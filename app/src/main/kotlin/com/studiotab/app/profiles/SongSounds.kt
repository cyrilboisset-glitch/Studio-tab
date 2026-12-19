package com.studiotab.app.profiles

import com.studiotab.engine.plugpro.SongMatch

/**
 * Les presets Plug Pro d'un morceau : un pour la guitare, un pour la basse.
 *
 * Un choix fait à la main (dans le lecteur) l'emporte. Sinon, on prend le profil dont le champ `morceau`
 * est le nom du morceau et dont l'instrument correspond ; s'il y en a plusieurs, le plus récent.
 */
object SongSounds {
    class Pick(val item: ProfileItem, /** Vrai si choisi à la main, faux si trouvé par le nom du morceau. */ val pinned: Boolean)

    /** Ce que le lecteur affiche pour un morceau : le profil retenu par instrument, et tous les profils au choix. */
    class Ui(val base: String?, val picks: Map<String, Pick?>, val items: List<ProfileItem>) {
        companion object {
            val EMPTY = Ui(null, SongMatch.SLOTS.associateWith { null }, emptyList())
        }
    }

    fun resolve(base: String, items: List<ProfileItem>, links: Map<String, Map<String, String>>): Map<String, Pick?> =
        SongMatch.SLOTS.associateWith { slot ->
            val link = links[base]?.get(slot)
            when {
                link == ProfileStore.NONE -> null
                link != null && items.any { it.id == link } -> Pick(items.first { it.id == link }, pinned = true)
                else -> items
                    .filter { it.song != null && SongMatch.slotOf(it.instrument) == slot && SongMatch.key(it.song) == SongMatch.key(base) }
                    .maxByOrNull { it.modified }
                    ?.let { Pick(it, pinned = false) }
            }
        }

    fun ui(base: String?, profiles: ProfilesUi): Ui =
        if (base == null) Ui.EMPTY else Ui(base, resolve(base, profiles.items, profiles.links), profiles.items)
}
