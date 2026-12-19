package com.studiotab.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MixTest {
    private val names = Naming.STEM_NAMES

    @Test fun `un reglage survit a l'enregistrement`() {
        val m = MixSettings(listOf(1f, 0.5f, 0.25f, 1f, 1.2f, 0f), listOf(false, true, false, false, false, false),
            listOf(false, false, true, false, false, false), 0.75f)
        assertEquals(m, MixSettings.decode(m.encode(), 6))
    }

    @Test fun `le compte a rebours et le tempo survivent a l'enregistrement`() {
        val m = MixSettings.default(6).copy(countIn = true, bpm = 93.5)
        val back = MixSettings.decode(m.encode(), 6)
        assertEquals(m, back)
        val sans = MixSettings.default(6).copy(countIn = true, bpm = null)
        assertEquals(sans, MixSettings.decode(sans.encode(), 6))
    }

    @Test fun `un ancien reglage a 4 champs reste lisible sans compte a rebours`() {
        val old = MixSettings.decode("1.000,1.000,1.000,1.000,1.000,1.000|010000|000000|0.750", 6)!!
        assertEquals(false, old.countIn)
        assertNull(old.bpm)
        assertEquals(0.75f, old.speed)
        assertEquals(listOf(false, true, false, false, false, false), old.muted)
    }

    @Test fun `un tempo invalide est ignore`() {
        val m = MixSettings.decode("1,1,1,1,1,1|000000|000000|1.000|1|9999", 6)!!
        assertEquals(true, m.countIn)
        assertNull(m.bpm)
        assertNull(MixSettings.decode("1,1,1,1,1,1|000000|000000|1.000|1", 6))
    }

    @Test fun `un reglage abime est refuse`() {
        assertNull(MixSettings.decode("n'importe quoi", 6))
        assertNull(MixSettings.decode("1,1|000000|000000|1.0", 6))
        assertNull(MixSettings.decode("1,1,1,1,1,x|000000|000000|1.0", 6))
    }

    @Test fun `nom sans basse`() {
        val audible = names.map { it != "basse" }
        assertEquals("sans basse", MixNaming.label(names, audible, false, true))
        assertEquals("Muse - Hysteria - sans basse.m4a", MixNaming.fileName("Muse - Hysteria", "sans basse") + ".m4a")
    }

    @Test fun `noms avec plusieurs pistes`() {
        assertEquals("sans batterie et basse", MixNaming.label(names, names.map { it != "basse" && it != "batterie" }, false, true))
        assertEquals("sans batterie, basse et voix", MixNaming.label(names, names.map { it !in setOf("batterie", "basse", "voix") }, false, true))
        assertEquals("solo guitare", MixNaming.label(names, names.map { it == "guitare" }, true, true))
        assertEquals("solo guitare et piano", MixNaming.label(names, names.map { it == "guitare" || it == "piano" }, true, true))
    }

    @Test fun `complet, mix et rien d'audible`() {
        assertEquals("complet", MixNaming.label(names, names.map { true }, false, true))
        assertEquals("mix", MixNaming.label(names, names.map { true }, false, false))
        assertNull(MixNaming.label(names, names.map { false }, false, true))
    }

    @Test fun `copie numerotee`() {
        assertEquals("A - B - sans basse (2)", MixNaming.fileName("A - B", "sans basse", 2))
    }
}
