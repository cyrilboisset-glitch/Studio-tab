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

    @Test
    fun songLinksAreSavedMovedAndPurged() {
        val a = store.add(file("A"))
        val b = store.add(file("B"))
        assertTrue(store.links().isEmpty())

        store.setLink("Muse - Hysteria", "guitare", a.id)
        store.setLink("Muse - Hysteria", "basse", ProfileStore.NONE)
        assertEquals(mapOf("guitare" to a.id, "basse" to "-"), store.links()["Muse - Hysteria"])

        // Le morceau est renommé : ses choix le suivent.
        store.moveLinks("Muse - Hysteria", "Muse - Hysteria (live)")
        assertTrue("Muse - Hysteria" !in store.links())
        assertEquals(a.id, store.links()["Muse - Hysteria (live)"]?.get("guitare"))

        // Revenir au choix automatique efface la ligne, puis le morceau s'il ne reste rien.
        store.setLink("Muse - Hysteria (live)", "basse", null)
        store.setLink("Muse - Hysteria (live)", "guitare", b.id)
        store.delete(b.id)
        assertTrue(store.links().isEmpty())
    }

    @Test
    fun invalidLinksAreRefusedAndADamagedLinksFileIsIgnored() {
        var refused = 0
        try { store.setLink("X", "piano", "a") } catch (_: IllegalArgumentException) { refused++ }
        try { store.setLink("X", "guitare", "../etc/passwd") } catch (_: IllegalArgumentException) { refused++ }
        assertEquals(2, refused)
        File(dir, "profiles").mkdirs()
        File(dir, "profiles/liens.txt").writeText("{ abîmé")
        assertTrue(store.links().isEmpty())
        store.add(file("Bon")) // le fichier de choix abîmé ne gêne pas les profils
        assertEquals(1, store.list().size)
    }

    @Test
    fun theSongFieldSurvivesStorage() {
        store.add(PresetFile("Hysteria", "basse", null, PlugProPreset.defaults(), song = "Muse - Hysteria"))
        assertEquals("Muse - Hysteria", store.list().single().file.song)
    }

    @Test
    fun playedInstrumentIsRememberedMovedAndNotMistakenForAProfile() {
        // Un profil dont l'identifiant est « guitare » ne doit pas être confondu avec le choix « je joue la guitare ».
        val g = store.add(file("Guitare"))
        assertEquals("guitare", g.id)
        store.setLink("Morceau", "basse", g.id)
        store.setPlayed("Morceau", "guitare")
        assertEquals("guitare", store.links()["Morceau"]?.get("joue"))

        store.delete(g.id)
        assertEquals(mapOf("joue" to "guitare"), store.links()["Morceau"])

        store.moveLinks("Morceau", "Morceau (2)")
        assertEquals("guitare", store.links()["Morceau (2)"]?.get("joue"))

        store.setPlayed("Morceau (2)", null)
        assertTrue(store.links().isEmpty())
        var refused = false
        try { store.setPlayed("X", "piano") } catch (_: IllegalArgumentException) { refused = true }
        assertTrue(refused)
    }

    @Test
    fun autoSendIsOnByDefaultAndRemembered() {
        assertTrue(store.autoSend())
        store.setAutoSend(false)
        assertTrue(!store.autoSend())
        store.setAutoSend(true)
        assertTrue(store.autoSend())
        File(dir, "profiles/options.txt").writeText("pas du json")
        assertTrue(store.autoSend()) // fichier abîmé : retour à la valeur par défaut
    }
}
