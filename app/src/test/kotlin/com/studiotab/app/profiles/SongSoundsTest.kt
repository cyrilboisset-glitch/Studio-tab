package com.studiotab.app.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongSoundsTest {
    private fun item(id: String, instrument: String?, song: String?, modified: Long = 1) =
        ProfileItem(id, id, instrument, null, "résumé", song, modified)

    private val items = listOf(
        item("hysteria-guitare", "guitare", "Muse - Hysteria"),
        item("hysteria-basse", "basse", "Muse – Hystéria"),
        item("autre", "guitare", "Daft Punk - Get Lucky"),
        item("sans-morceau", "guitare", null),
    )

    @Test
    fun foundByTheSongNameAndInstrument() {
        val r = SongSounds.resolve("Muse - Hysteria", items, emptyMap())
        assertEquals("hysteria-guitare", r["guitare"]?.item?.id)
        assertEquals("hysteria-basse", r["basse"]?.item?.id) // tiret, accents et casse ignorés
        assertFalse(r["guitare"]!!.pinned)
    }

    @Test
    fun unknownSongHasNothing() {
        val r = SongSounds.resolve("Quelqu'un - Autre chose", items, emptyMap())
        assertNull(r["guitare"])
        assertNull(r["basse"])
    }

    @Test
    fun aHandMadeChoiceBeatsTheNameMatch() {
        val links = mapOf("Muse - Hysteria" to mapOf("guitare" to "autre"))
        val r = SongSounds.resolve("Muse - Hysteria", items, links)
        assertEquals("autre", r["guitare"]?.item?.id)
        assertTrue(r["guitare"]!!.pinned)
        assertEquals("hysteria-basse", r["basse"]?.item?.id) // l'autre instrument reste automatique
    }

    @Test
    fun noneMeansNoPresetEvenIfOneMatches() {
        val links = mapOf("Muse - Hysteria" to mapOf("basse" to ProfileStore.NONE))
        val r = SongSounds.resolve("Muse - Hysteria", items, links)
        assertNull(r["basse"])
        assertEquals("hysteria-guitare", r["guitare"]?.item?.id)
    }

    @Test
    fun aChoiceOnAMissingProfileFallsBackToTheNameMatch() {
        val links = mapOf("Muse - Hysteria" to mapOf("guitare" to "supprime"))
        assertEquals("hysteria-guitare", SongSounds.resolve("Muse - Hysteria", items, links)["guitare"]?.item?.id)
    }

    @Test
    fun theNewestProfileWinsWhenSeveralMatch() {
        val many = items + item("hysteria-guitare-v2", "Guitare", "muse - hysteria", modified = 99)
        assertEquals("hysteria-guitare-v2", SongSounds.resolve("Muse - Hysteria", many, emptyMap())["guitare"]?.item?.id)
    }

    @Test
    fun aProfileWithoutKnownInstrumentIsNeverMatched() {
        val odd = listOf(item("banjo", "banjo", "Muse - Hysteria"))
        val r = SongSounds.resolve("Muse - Hysteria", odd, emptyMap())
        assertNull(r["guitare"])
        assertNull(r["basse"])
    }

    @Test
    fun uiWithoutASongIsEmpty() {
        val u = SongSounds.ui(null, ProfilesUi(items = items))
        assertNull(u.base)
        assertTrue(u.picks.values.all { it == null })
    }

    // ------------------------------------------------------------------ quel instrument envoyer

    private fun picks(guitar: Boolean, bass: Boolean): Map<String, SongSounds.Pick?> = mapOf(
        "guitare" to if (guitar) SongSounds.Pick(item("g", "guitare", null), true) else null,
        "basse" to if (bass) SongSounds.Pick(item("b", "basse", null), true) else null,
    )

    @Test
    fun theOnlyPresetIsTheOneSent() {
        assertEquals("guitare", SongSounds.targetSlot(picks(true, false), null, bassSilent = true, guitarSilent = false))
        assertEquals("basse", SongSounds.targetSlot(picks(false, true), null, bassSilent = false, guitarSilent = true))
        assertNull(SongSounds.targetSlot(picks(false, false), null, false, false))
    }

    @Test
    fun theMutedTrackSaysWhichInstrumentYouPlay() {
        val both = picks(true, true)
        assertEquals("basse", SongSounds.targetSlot(both, null, bassSilent = true, guitarSilent = false))
        assertEquals("guitare", SongSounds.targetSlot(both, null, bassSilent = false, guitarSilent = true))
        // Pas d'indice, ou les deux coupées : la guitare.
        assertEquals("guitare", SongSounds.targetSlot(both, null, bassSilent = false, guitarSilent = false))
        assertEquals("guitare", SongSounds.targetSlot(both, null, bassSilent = true, guitarSilent = true))
    }

    @Test
    fun aHandMadeInstrumentChoiceWinsAndIsNeverReplacedByTheOtherOne() {
        val both = picks(true, true)
        assertEquals("guitare", SongSounds.targetSlot(both, "guitare", bassSilent = true, guitarSilent = false))
        assertEquals("basse", SongSounds.targetSlot(both, "basse", bassSilent = false, guitarSilent = true))
        // « Je joue la basse » sans preset basse : on n'envoie pas la guitare à la place.
        assertNull(SongSounds.targetSlot(picks(true, false), "basse", false, false))
    }

    @Test
    fun uiCarriesTheChoicesAndTheTarget() {
        val ui = ProfilesUi(
            items = items,
            links = mapOf("Muse - Hysteria" to mapOf("joue" to "basse")),
            autoSend = false,
        )
        val u = SongSounds.ui("Muse - Hysteria", ui)
        assertEquals("basse", u.played)
        assertEquals("basse", u.target)
        assertFalse(u.autoSend)
        val muted = SongSounds.ui("Muse - Hysteria", ProfilesUi(items = items), bassSilent = true)
        assertEquals("basse", muted.target)
        assertNull(muted.played)
    }

    // ------------------------------------------------------------------ coller un JSON pour un morceau

    private fun file(name: String, instrument: String?, song: String? = null) =
        com.studiotab.engine.plugpro.PresetFile(name, instrument, "note", com.studiotab.engine.plugpro.PlugProPreset.defaults(), song)

    @Test
    fun pastedPresetTakesTheSongAndInstrumentOfThePlaceItWasPastedIn() {
        val r = SongSounds.pickForSlot(listOf(file("Mon son", null, "Autre - Morceau")), "guitare", "Muse - Hysteria")
        r as SongSounds.PastePick.Ok
        assertEquals("guitare", r.file.instrument)
        assertEquals("Muse - Hysteria", r.file.song)
        assertEquals("Mon son", r.file.name)
        assertNull(r.note)
    }

    @Test
    fun aBundleGivesThePresetOfTheRightInstrument() {
        val bundle = listOf(file("G", "guitare"), file("B", "basse"))
        assertEquals("B", (SongSounds.pickForSlot(bundle, "basse", "X - Y") as SongSounds.PastePick.Ok).file.name)
        assertEquals("G", (SongSounds.pickForSlot(bundle, "guitare", "X - Y") as SongSounds.PastePick.Ok).file.name)
    }

    @Test
    fun aSinglePresetOfTheOtherInstrumentIsAcceptedWithANote() {
        val r = SongSounds.pickForSlot(listOf(file("B", "basse")), "guitare", "X - Y") as SongSounds.PastePick.Ok
        assertEquals("guitare", r.file.instrument)
        assertTrue(r.note!!.contains("basse") && r.note!!.contains("guitare"))
    }

    @Test
    fun anAmbiguousBundleIsRefused() {
        val r = SongSounds.pickForSlot(listOf(file("A", null), file("B", "piano")), "basse", "X - Y")
        assertTrue(r is SongSounds.PastePick.Fail)
        assertTrue((r as SongSounds.PastePick.Fail).reason.contains("basse"))
    }

    @Test
    fun severalPresetsForTheSameInstrumentTakeTheFirstWithANote() {
        val r = SongSounds.pickForSlot(listOf(file("G1", "guitare"), file("G2", "guitare")), "guitare", "X - Y") as SongSounds.PastePick.Ok
        assertEquals("G1", r.file.name)
        assertTrue(r.note!!.contains("premier"))
    }
}
