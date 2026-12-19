package com.studiotab.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TabSyncTest {
    @Test fun `le calage survit a l'enregistrement`() {
        val s = TabSync(offsetMs = -2500, scale = 0.775, track = 2)
        assertEquals(s, TabSync.decode(s.encode()))
        assertEquals(TabSync(), TabSync.decode(TabSync().encode()))
    }

    @Test fun `un calage abime est refuse ou ramene dans les limites`() {
        assertNull(TabSync.decode("n'importe quoi"))
        assertNull(TabSync.decode("1|2"))
        assertNull(TabSync.decode("x|1.0|0"))
        val clamped = TabSync.decode("99999999|9.0|-3")!!
        assertEquals(TabSync.MAX_OFFSET_MS, clamped.offsetMs)
        assertEquals(TabSync.MAX_SCALE, clamped.scale, 0.0)
        assertEquals(0, clamped.track)
    }

    @Test fun `les fichiers Guitar Pro comptent comme tablature`() {
        assertEquals(true, "gp5" in Naming.TAB_EXTENSIONS)
        assertEquals(true, Naming.extension("Hysteria.GP5") in Naming.GUITAR_PRO_EXTENSIONS)
        assertEquals(false, "gpx" in Naming.GUITAR_PRO_EXTENSIONS)
    }
}
