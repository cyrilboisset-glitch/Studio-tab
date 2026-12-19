package com.studiotab.engine.gp

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GpWriterTest {
    private val q = GP_QUARTER_TICKS

    private fun beat(start: Int, dur: Int, vararg notes: GpNote, tempo: Int? = null) =
        GpBeat(start, dur, notes.toList(), tempo)

    private fun n(string: Int, fret: Int, kind: NoteKind = NoteKind.NORMAL, ghost: Boolean = false) = GpNote(string, fret, kind, ghost)

    /** Deux pistes (guitare 6 cordes, basse 4 cordes), 3 mesures dont une en 3/4 et une avec reprise. */
    fun sample(): GpSong {
        val headers = listOf(
            GpMeasureHeader(1, 4, 4, repeatOpen = true, repeatClose = 0, repeatAlternative = 0, marker = "Intro"),
            GpMeasureHeader(2, 4, 4, repeatOpen = false, repeatClose = 1, repeatAlternative = 0, marker = null),
            GpMeasureHeader(3, 3, 4, repeatOpen = false, repeatClose = 0, repeatAlternative = 0, marker = null),
        )
        val guitar = GpTrack(
            "Guitare", listOf(64, 59, 55, 50, 45, 40), false,
            listOf(
                listOf(
                    listOf(
                        beat(0, q, n(1, 0), n(2, 0), n(3, 1), n(4, 2), n(5, 2), n(6, 0)),
                        beat(q, q / 2, n(5, 3)),
                        beat(q + q / 2, q / 2),
                        beat(2 * q, q * 3 / 2, n(4, 5, ghost = true)),
                        beat(2 * q + q * 3 / 2, q / 4, n(3, 12, NoteKind.DEAD)),
                        beat(2 * q + q * 3 / 2 + q / 4, q / 4, n(3, 12, NoteKind.TIE)),
                    ),
                    listOf(beat(0, 4 * q)),
                    listOf(beat(0, q, n(2, 7)), beat(q, 2 * q, n(1, 10))),
                ),
            ),
        )
        val bass = GpTrack(
            "Basse", listOf(43, 38, 33, 28), false,
            listOf(
                listOf(
                    listOf(beat(0, 2 * q, n(4, 0)), beat(2 * q, 2 * q, n(3, 3))),
                    listOf(beat(0, 4 * q, n(2, 12))),
                    listOf(beat(0, 3 * q, n(1, 1))),
                ),
            ),
        )
        return GpSong("Titre é", "Artiste", "Album", 120, headers, listOf(guitar, bass), "5.10")
    }

    /** Même format texte que `GuitarProParserTest` et les fichiers `.oracle.txt`. */
    private fun dump(song: GpSong): List<String> {
        val out = ArrayList<String>()
        out += "SONG\t${song.title}\t${song.artist}\t${song.tempo}"
        for (h in song.headers) {
            out += "M\t${h.number}\t${h.numerator}\t${h.denominator}\t${if (h.repeatOpen) 1 else 0}\t${h.repeatClose}\t${h.repeatAlternative}\t${h.lengthTicks}\t${h.marker ?: ""}"
        }
        for ((ti, t) in song.tracks.withIndex()) {
            out += "T\t$ti\t${t.name}\t${if (t.percussion) 1 else 0}\t${t.tuning.joinToString(",")}"
            for (v in 0 until 2) for (m in 0 until t.measureCount) {
                if (v >= t.voiceCount) continue
                for (b in t.voiceBeats(v, m)) {
                    val notes = b.notes.joinToString(";") {
                        "${it.string}:${it.fret}:${when (it.kind) { NoteKind.NORMAL -> "n"; NoteKind.TIE -> "t"; NoteKind.DEAD -> "x" }}:${if (it.ghost) 1 else 0}"
                    }
                    out += "B\t$ti\t$v\t$m\t${b.startTick}\t${b.durationTicks}\t${if (b.rest) 1 else 0}\t${b.tempo ?: ""}\t$notes"
                }
            }
        }
        return out
    }

    @Test fun `ecrit puis relu par notre lecteur donne le meme morceau`() {
        val song = sample()
        val read = GuitarProParser.parse(GpWriter.write(song))
        val a = dump(song)
        val b = dump(read)
        // La voix 2 vide écrite par le fichier n'apparaît pas dans le lecteur ; on compare tout le reste.
        assertEquals(a.size, b.size)
        for (i in a.indices) assertEquals("ligne ${i + 1}", a[i], b[i])
    }

    @Test fun `les durees courantes et pointees sont encodees`() {
        assertEquals(Pair(4, false), GpWriter.encodeDuration(q))
        assertEquals(Pair(4, true), GpWriter.encodeDuration(q * 3 / 2))
        assertEquals(Pair(1, false), GpWriter.encodeDuration(4 * q))
        assertEquals(Pair(16, false), GpWriter.encodeDuration(q / 4))
        assertEquals(Pair(32, false), GpWriter.encodeDuration(q / 8))
        assertNull("un triolet n'est pas encodable ici", GpWriter.encodeDuration(q / 3))
    }

    @Test fun `un fichier ecrit est lisible par la bibliotheque de reference`() {
        // Régénère le fichier lu par PyGuitarPro (voir docs/gp-writer.md) et compare au dump de référence.
        val expected = javaClass.getResourceAsStream("/gp/written.gp5.oracle.txt")?.readBytes()?.let { String(it) }
        assertNotNull("ressource absente : written.gp5.oracle.txt", expected)
        val actual = dump(GuitarProParser.parse(GpWriter.write(sample())))
        val exp = expected!!.trimEnd('\n').lines()
        assertEquals(exp.size, actual.size)
        for (i in exp.indices) if (exp[i] != actual[i]) fail("ligne ${i + 1}\n  attendu : ${exp[i]}\n  obtenu  : ${actual[i]}")
        val stored = javaClass.getResourceAsStream("/gp/written.gp5")?.readBytes()
        assertNotNull(stored)
        assertTrue("le fichier de référence doit être identique à ce que le code écrit", stored!!.contentEquals(GpWriter.write(sample())))
    }

    @Test fun `ecrit un fichier pour la bibliotheque de reference`() {
        val dir = File("build/gpwriter").also { it.mkdirs() }
        File(dir, "written.gp5").writeBytes(GpWriter.write(sample()))
    }

    @Test fun `une duree impossible est refusee`() {
        val bad = GpTrack("X", listOf(64), false, listOf(listOf(listOf(beat(0, q / 3, n(1, 0))))))
        val song = GpSong("t", "", "", 100, listOf(GpMeasureHeader(1, 4, 4, false, 0, 0, null)), listOf(bad), "5.10")
        try { GpWriter.write(song); fail("devait échouer") } catch (e: IllegalArgumentException) { assertTrue(e.message!!.isNotBlank()) }
    }

    @Test fun `deux notes sur la meme corde sont refusees`() {
        val bad = GpTrack("X", listOf(64, 59), false, listOf(listOf(listOf(beat(0, 4 * q, n(1, 0), n(1, 3))))))
        val song = GpSong("t", "", "", 100, listOf(GpMeasureHeader(1, 4, 4, false, 0, 0, null)), listOf(bad), "5.10")
        try { GpWriter.write(song); fail("devait échouer") } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("corde")) }
    }
}
