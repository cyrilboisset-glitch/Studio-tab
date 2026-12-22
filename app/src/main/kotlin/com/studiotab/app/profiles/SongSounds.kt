package com.studiotab.app.profiles

import com.studiotab.engine.plugpro.PresetFile
import com.studiotab.engine.plugpro.SongMatch

/**
 * Les presets Plug Pro d'un morceau : un pour la guitare, un pour la basse.
 *
 * Un choix fait à la main (dans le lecteur) l'emporte. Sinon, on prend le profil dont le champ `morceau`
 * est le nom du morceau et dont l'instrument correspond ; s'il y en a plusieurs, le plus récent.
 */
object SongSounds {
    class Pick(val item: ProfileItem, /** Vrai si choisi à la main, faux si trouvé par le nom du morceau. */ val pinned: Boolean)

    /**
     * Ce que l'écran affiche pour un morceau : le profil retenu par instrument, tous les profils au choix,
     * l'instrument choisi à la main (null : automatique), l'envoi automatique, et ce qui sera envoyé au Plug Pro.
     */
    class Ui(
        val base: String?,
        val picks: Map<String, Pick?>,
        val items: List<ProfileItem>,
        val played: String? = null,
        val autoSend: Boolean = true,
        /** « guitare » ou « basse » : l'instrument dont le preset part au Plug Pro, ou null s'il n'y en a pas. */
        val target: String? = null,
    ) {
        companion object {
            val EMPTY = Ui(null, SongMatch.SLOTS.associateWith { null }, emptyList())
        }
    }

    /**
     * Quel preset envoyer au Plug Pro. [played] est l'instrument choisi à la main (null : automatique).
     * En automatique : la piste coupée dans le mix indique ce que l'on joue (basse coupée : on joue la basse) ;
     * sans indice, la guitare ; s'il n'y a qu'un seul preset, c'est lui.
     */
    fun targetSlot(picks: Map<String, Pick?>, played: String?, bassSilent: Boolean, guitarSilent: Boolean): String? {
        val guitar = picks[SongMatch.GUITAR] != null
        val bass = picks[SongMatch.BASS] != null
        if (played != null) return played.takeIf { picks[it] != null }
        return when {
            guitar && !bass -> SongMatch.GUITAR
            bass && !guitar -> SongMatch.BASS
            !guitar && !bass -> null
            bassSilent && !guitarSilent -> SongMatch.BASS
            else -> SongMatch.GUITAR
        }
    }

    /** Vrai si [stored] est le nom [wanted], éventuellement suivi du numéro ajouté quand le nom existait déjà. */
    fun sameName(stored: String, wanted: String): Boolean =
        stored.startsWith(wanted, ignoreCase = true) && stored.substring(wanted.length).matches(Regex("( \\(\\d+\\))?"))

    /** Résultat du collage d'un JSON pour un morceau et un instrument. */
    sealed interface PastePick {
        class Ok(val file: PresetFile, val note: String?) : PastePick
        class Fail(val reason: String) : PastePick
    }

    /**
     * Choisit dans un texte importé le preset à ranger pour [base] et [slot] : celui marqué pour cet instrument,
     * sinon l'unique preset du texte. Le preset gardé porte le morceau et l'instrument de l'endroit où on l'a collé.
     */
    fun pickForSlot(presets: List<PresetFile>, slot: String, base: String): PastePick {
        val matching = presets.filter { SongMatch.slotOf(it.instrument) == slot }
        val chosen = matching.firstOrNull() ?: presets.singleOrNull()
            ?: return PastePick.Fail(
                "Le texte contient ${presets.size} presets et aucun n'est marqué « $slot ». " +
                    "Ajoutez \"instrument\": \"$slot\" au bon preset, ou ne collez que celui-là.",
            )
        val note = when {
            matching.size > 1 -> "Le texte contient plusieurs presets « $slot » : le premier est retenu."
            matching.isEmpty() && SongMatch.slotOf(chosen.instrument) != null ->
                "Ce preset était marqué « ${chosen.instrument} » : il est rangé en $slot, comme demandé."
            else -> null
        }
        return PastePick.Ok(PresetFile(chosen.name, slot, chosen.notes, chosen.preset, base), note)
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

    /** La piste [name] ne s'entend pas dans le mix : coupée, ou une autre est en solo. Les prises enregistrées ne comptent pas. */
    fun silent(tracks: List<com.studiotab.app.player.TrackUi>, name: String): Boolean {
        val stems = tracks.filter { !it.take }
        val t = stems.firstOrNull { it.name == name } ?: return false
        return t.muted || (stems.any { it.solo } && !t.solo)
    }

    fun ui(base: String?, profiles: ProfilesUi, bassSilent: Boolean = false, guitarSilent: Boolean = false): Ui {
        if (base == null) return Ui.EMPTY
        val picks = resolve(base, profiles.items, profiles.links)
        val played = profiles.links[base]?.get(ProfileStore.PLAYED)
        return Ui(base, picks, profiles.items, played, profiles.autoSend, targetSlot(picks, played, bassSilent, guitarSilent))
    }
}
