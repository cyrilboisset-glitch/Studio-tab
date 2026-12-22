package com.studiotab.app.setlists

import com.studiotab.app.profiles.SongSounds
import com.studiotab.engine.practice.Setlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SetlistStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `les listes se relisent apres enregistrement`() {
        val file = File(folder.root, "setlists.json")
        assertEquals(emptyList<Setlist>(), SetlistStore(file).load())
        val lists = listOf(Setlist("l1", "Répétition du jeudi", listOf("Muse - Hysteria", "AC/DC - Back in Black")))
        SetlistStore(file).save(lists)
        assertEquals(lists, SetlistStore(file).load())
    }

    @Test
    fun `un fichier abime est mis de cote et non ecrase`() {
        val file = File(folder.root, "setlists.json")
        file.writeText("[ oups")
        assertEquals(emptyList<Setlist>(), SetlistStore(file).load())
        assertEquals("[ oups", File(file.path + ".illisible").readText())
    }

    @Test
    fun `un preset renomme avec un numero est reconnu`() {
        assertTrue(SongSounds.sameName("Plug In Baby - guitare (2)", "Plug in Baby - guitare"))
        assertTrue(SongSounds.sameName("Creep - basse", "Creep - basse"))
        assertFalse(SongSounds.sameName("Creep - basse bis", "Creep - basse"))
        assertFalse(SongSounds.sameName("Creep", "Creep - basse"))
    }
}
