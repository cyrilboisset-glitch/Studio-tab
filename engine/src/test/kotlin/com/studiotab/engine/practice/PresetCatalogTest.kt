package com.studiotab.engine.practice

import com.studiotab.engine.plugpro.PresetImport
import com.studiotab.engine.plugpro.PresetJson
import com.studiotab.engine.plugpro.SongMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetCatalogTest {

    private val text = javaClass.getResourceAsStream("/catalogue/presets.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `tout le catalogue se lit sans erreur ni avertissement`() {
        when (val r = PresetJson.parse(text)) {
            is PresetImport.Failed -> throw AssertionError(r.errors.joinToString("\n"))
            is PresetImport.Ok -> {
                assertEquals("avertissements", emptyList<String>(), r.warnings)
                assertTrue("le catalogue est vide", r.presets.size > 40)
                // Chaque preset doit pouvoir être rattaché à son morceau : un nom « Artiste - Titre » et un instrument.
                for (p in r.presets) {
                    assertTrue(p.name, p.song != null && " - " in p.song!!)
                    assertTrue(p.name, SongMatch.slotOf(p.instrument) != null)
                    assertTrue("${p.name} : un ampli allumé", p.preset.module("amp").enabled)
                    assertTrue("${p.name} : un baffle allumé", p.preset.module("cab").enabled)
                }
                val keys = r.presets.map { SongMatch.key(it.song!!) to SongMatch.slotOf(it.instrument) }
                assertEquals("un seul preset par morceau et par instrument", keys.size, keys.toSet().size)
                assertEquals("aucun preset perdu au regroupement", r.presets.size, PresetCatalog.songs.sumOf { it.presets.size })
            }
        }
    }

    @Test
    fun `la basse utilise un ampli de basse et un baffle de basse`() {
        val basses = PresetCatalog.songs.flatMap { it.presets }.filter { SongMatch.slotOf(it.instrument) == SongMatch.BASS }
        val amps = setOf("Bass Mate", "AGL", "MLD")
        val cabs = setOf("AGL_DB810", "AMP_SV212", "AMP_SV410", "AMP_SV810", "BASSGUY410", "EDEN410", "MKB410")
        assertTrue(basses.isNotEmpty())
        for (p in basses) {
            assertTrue(p.name, p.preset.module("amp").effect.name in amps)
            assertTrue(p.name, p.preset.module("cab").effect.name in cabs)
        }
    }

    @Test
    fun `la recherche ignore la casse et la ponctuation`() {
        assertTrue(PresetCatalog.search("muse").size >= 5)
        assertEquals(listOf("Plug in Baby"), PresetCatalog.search("MUSE plug-in").map { it.title })
        assertEquals("guns", "Guns N' Roses", PresetCatalog.search("guns n roses").single().artist)
        assertEquals("tout", PresetCatalog.songs.size, PresetCatalog.search("  ").size)
        assertTrue(PresetCatalog.search("zzzz").isEmpty())
    }

    @Test
    fun `un morceau de la bibliotheque retrouve son entree`() {
        assertEquals("Plug in Baby", PresetCatalog.forSong("Muse - Plug In Baby").single().title)
        assertEquals("Hysteria", PresetCatalog.forSong("Muse - Hysteria (live)").single().title)
        assertTrue(PresetCatalog.forSong("Muse - Inconnu").isEmpty())
        assertEquals("guitare avant basse", listOf("guitare", "basse"), PresetCatalog.forSong("Muse - New Born").single().presets.map { it.instrument })
    }
}
