package com.studiotab.app.profiles

import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.plugpro.PresetFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class ProfileStoreTest {
    private lateinit var dir: File
    private lateinit var store: ProfileStore

    @Before
    fun setUp() {
        dir = File.createTempFile("profiles", "").also { it.delete(); it.mkdirs() }
        store = ProfileStore(File(dir, "profiles"))
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun file(name: String, master: Int = 50) =
        PresetFile(name, "guitare", "note", PlugProPreset.defaults().also { it.master = master })

    @Test
    fun slugIsSafe() {
        assertEquals("muse-hysteria-basse", ProfileStore.slug("Muse – Hysteria (basse)"))
        assertEquals("eleve-ete", ProfileStore.slug("Élevé été"))
        assertEquals("profil", ProfileStore.slug("***"))
        assertEquals("etc", ProfileStore.slug("../../etc"))
        assertTrue(ProfileStore.slug("a".repeat(200)).length <= 50)
    }

    @Test
    fun addListAndReadBack() {
        assertTrue(store.list().isEmpty())
        store.add(file("Zébulon", 61))
        store.add(file("alpha", 40))
        val l = store.list()
        assertEquals(listOf("alpha", "Zébulon"), l.map { it.file.name })
        assertEquals(61, l[1].file.preset.master)
        assertEquals("note", l[1].file.notes)
    }

    @Test
    fun sameNameIsNeverOverwritten() {
        val a = store.add(file("Son", 10))
        val b = store.add(file("son", 20))
        val c = store.add(file("Son", 30))
        assertEquals("Son", a.file.name)
        assertEquals("son (2)", b.file.name)
        assertEquals("Son (3)", c.file.name)
        assertEquals(3, store.list().size)
        assertEquals(3, store.list().map { it.id }.toSet().size)
        assertEquals(10, store.list().first { it.file.name == "Son" }.file.preset.master)
    }

    @Test
    fun deleteOnlyRemovesThatProfile() {
        val a = store.add(file("A"))
        store.add(file("B"))
        store.delete(a.id)
        assertEquals(listOf("B"), store.list().map { it.file.name })
        // Un identifiant qui ressemble à un chemin ne supprime rien.
        File(dir, "keep.json").writeText("x")
        store.delete("../keep")
        assertTrue(File(dir, "keep.json").exists())
    }

    @Test
    fun damagedFilesAreIgnored() {
        store.add(file("Bon"))
        File(dir, "profiles/abime.json").writeText("{ pas du json")
        File(dir, "profiles/vide.json").writeText("")
        assertEquals(listOf("Bon"), store.list().map { it.file.name })
    }
}
