package com.studiotab.app.player

import com.studiotab.app.data.storage.StemVersion
import com.studiotab.app.domain.Naming
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PreparedStoreTest {
    private lateinit var root: File
    private lateinit var store: PreparedStore

    @Before
    fun setUp() {
        root = File.createTempFile("prepared", "").apply { delete(); mkdirs() }
        store = PreparedStore(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private data class V(override val size: Long, override val modified: Long) : StemVersion

    private fun stems(modified: Long = 1000L): List<StemVersion> = Naming.STEM_NAMES.indices.map { i -> V(100L + i, modified) }

    /** Simule une préparation terminée : crée les 6 fichiers puis écrit le repère. */
    private fun prepare(base: String, st: List<StemVersion>, bytes: Int = 10) {
        val wanted = store.wantedFiles(base, st)
        store.workDir(base, wanted)
        wanted.forEach { it.writeBytes(ByteArray(bytes) { 1 }) }
        store.commit(base, st)
    }

    @Test
    fun `un morceau sans repere n'est pas pret`() {
        val st = stems()
        val wanted = store.wantedFiles("A - B", st)
        store.workDir("A - B", wanted)
        wanted.forEach { it.writeBytes(ByteArray(10)) }
        assertNull("sans repere", store.readyFiles("A - B", st))
        assertTrue(store.readyBases().isEmpty())
    }

    @Test
    fun `apres commit le morceau est pret et les fichiers suivent l'ordre du lecteur`() {
        val st = stems()
        prepare("A - B", st)
        val files = store.readyFiles("A - B", st)
        assertNotNull(files)
        assertEquals(6, files!!.size)
        Naming.STEM_NAMES.forEachIndexed { i, n -> assertTrue(files[i].name.startsWith(n + "_")) }
        assertEquals(setOf("A - B"), store.readyBases())
    }

    @Test
    fun `une nouvelle separation invalide la preparation`() {
        prepare("A - B", stems(1000L))
        assertNull(store.readyFiles("A - B", stems(2000L)))
    }

    @Test
    fun `un fichier manquant ou vide rend le morceau non pret`() {
        val st = stems()
        prepare("A - B", st)
        store.wantedFiles("A - B", st)[3].writeBytes(ByteArray(0))
        assertNull(store.readyFiles("A - B", st))
    }

    @Test
    fun `recommencer retire le repere et les fichiers d'une ancienne version`() {
        val old = stems(1000L)
        prepare("A - B", old)
        val oldFiles = store.wantedFiles("A - B", old)
        val fresh = stems(2000L)
        store.workDir("A - B", store.wantedFiles("A - B", fresh))
        assertTrue(oldFiles.none { it.exists() })
        assertTrue("le repere est retire pendant le travail", store.readyBases().isEmpty())
    }

    @Test
    fun `adopt reprend les fichiers de la separation et prepare le morceau`() {
        val st = stems()
        val tmp = File(root, "tmp").apply { mkdirs() }
        val byName = Naming.STEM_NAMES.associateWith { n -> File(tmp, "$n.pcm").apply { writeBytes(ByteArray(8) { 2 }) } }
        assertTrue(store.adopt("A - B", st, byName))
        assertTrue(byName.values.none { it.exists() })
        assertNotNull(store.readyFiles("A - B", st))
    }

    @Test
    fun `adopt echoue sans rien declarer pret s'il manque une piste`() {
        val st = stems()
        val tmp = File(root, "tmp").apply { mkdirs() }
        val byName = Naming.STEM_NAMES.drop(1).associateWith { n -> File(tmp, "$n.pcm").apply { writeBytes(ByteArray(8)) } }
        assertFalse(store.adopt("A - B", st, byName))
        assertNull(store.readyFiles("A - B", st))
    }

    @Test
    fun `evict supprime d'abord le moins recemment utilise et protege le morceau ouvert`() {
        val st = stems()
        prepare("vieux", st, bytes = 100)
        prepare("milieu", st, bytes = 100)
        prepare("recent", st, bytes = 100)
        File(root, "x").mkdirs()
        // dates de repere : vieux < milieu < recent
        val now = System.currentTimeMillis()
        fun mark(base: String, t: Long) = root.walkTopDown().first { it.name == "ready.txt" && it.readLines()[0] == base }.setLastModified(t)
        mark("vieux", now - 30_000); mark("milieu", now - 20_000); mark("recent", now - 10_000)

        store.evict(limitBytes = 1500L, keep = setOf("vieux"))
        assertTrue("le morceau protege reste", "vieux" in store.readyBases())
        assertFalse("le suivant le plus ancien part", "milieu" in store.readyBases())
        assertTrue("assez de place libere : le recent reste", "recent" in store.readyBases())
    }

    @Test
    fun `touch rend un morceau plus recent`() {
        val st = stems()
        prepare("a", st, bytes = 100)
        prepare("b", st, bytes = 100)
        val now = System.currentTimeMillis()
        fun mark(base: String, t: Long) = root.walkTopDown().first { it.name == "ready.txt" && it.readLines()[0] == base }.setLastModified(t)
        mark("a", now - 20_000); mark("b", now - 10_000)
        store.touch("a")
        store.evict(limitBytes = 700L, keep = emptySet())
        assertEquals(setOf("a"), store.readyBases())
    }

    @Test
    fun `clear garde les morceaux proteges`() {
        val st = stems()
        prepare("a", st); prepare("b", st)
        store.clear(keep = setOf("b"))
        assertEquals(setOf("b"), store.readyBases())
        store.delete("b")
        assertTrue(store.readyBases().isEmpty())
        assertEquals(0L, store.usedBytes())
    }
}
