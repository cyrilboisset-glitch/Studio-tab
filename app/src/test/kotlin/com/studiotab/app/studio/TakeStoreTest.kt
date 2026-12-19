package com.studiotab.app.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TakeStoreTest {
    private fun store() = TakeStore(Files.createTempDirectory("takes").toFile().also { it.deleteOnExit() })

    private fun take(id: String, name: String = "Prise 1", created: Long = 1L) =
        Take(id, name, startFrame = -4410L, compensationMs = 80, amp = false, volume = 0.8f, muted = true, createdAt = created, channel = "right")

    private fun TakeStore.complete(base: String, t: Take) {
        save(base, t)
        diFile(base, t.id).writeBytes(ByteArray(10))
    }

    @Test fun roundTripKeepsEverything() {
        val s = store()
        val t = take("a1")
        s.complete("Muse - Hysteria", t)
        assertEquals(listOf(t), s.list("Muse - Hysteria"))
    }

    @Test fun aTakeWithoutAudioFileIsIgnored() {
        val s = store()
        s.save("x", take("a1"))
        assertTrue(s.list("x").isEmpty())
    }

    @Test fun takesAreListedOldestFirstAndSeparatedBySong() {
        val s = store()
        s.complete("A", take("b", "Prise 2", created = 20))
        s.complete("A", take("a", "Prise 1", created = 10))
        s.complete("B", take("c", "Prise 1", created = 5))
        assertEquals(listOf("a", "b"), s.list("A").map { it.id })
        assertEquals(listOf("c"), s.list("B").map { it.id })
    }

    @Test fun deleteRemovesAllFilesOfTheTake() {
        val s = store()
        s.complete("A", take("a"))
        s.ampFile("A", "a").writeBytes(ByteArray(4))
        s.rawFile("A", "a").writeBytes(ByteArray(4))
        s.delete("A", "a")
        assertTrue(s.list("A").isEmpty())
        assertFalse(s.diFile("A", "a").exists() || s.ampFile("A", "a").exists() || s.rawFile("A", "a").exists())
    }

    @Test fun renamingASongMovesItsTakes() {
        val s = store()
        s.complete("Ancien", take("a"))
        s.move("Ancien", "Nouveau")
        assertTrue(s.list("Ancien").isEmpty())
        assertEquals(listOf("a"), s.list("Nouveau").map { it.id })
    }

    @Test fun namesDoNotReuseANumber() {
        val s = store()
        assertEquals("Prise 1", s.nextName(emptyList()))
        assertEquals("Prise 3", s.nextName(listOf(take("a", "Prise 1"), take("b", "Prise 2"))))
        assertEquals("Prise 4", s.nextName(listOf(take("b", "Prise 3"))))
    }

    @Test fun cleanupRemovesOrphansOnly() {
        val s = store()
        s.complete("A", take("a"))
        s.rawFile("A", "zzz").writeBytes(ByteArray(4))
        s.diFile("A", "yyy").writeBytes(ByteArray(4))
        s.cleanup("A")
        assertFalse(s.rawFile("A", "zzz").exists())
        assertFalse(s.diFile("A", "yyy").exists())
        assertTrue(s.diFile("A", "a").exists())
        assertEquals(1, s.list("A").size)
    }

    @Test fun oddSongNamesGiveDistinctSafeFolders() {
        val s = store()
        val a = s.dir("AC/DC - Back In Black")
        val b = s.dir("AC_DC - Back In Black")
        assertFalse(a.name.contains('/'))
        assertTrue(a != b)
        assertTrue(File(a.name).name == a.name)
    }
}
