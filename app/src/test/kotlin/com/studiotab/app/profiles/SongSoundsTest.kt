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
}
