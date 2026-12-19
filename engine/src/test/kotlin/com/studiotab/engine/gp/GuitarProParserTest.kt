package com.studiotab.engine.gp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Les fichiers de `resources/gp` ont été produits avec une bibliothèque Guitar Pro indépendante (PyGuitarPro) : une partition
 * aléatoire riche (3 pistes, reprises avec fins alternées, signatures changeantes, triolets, accords, effets, tempos,
 * deux voix), écrite en GP3, GP4, GP5.00 et GP5.10. Les fichiers `.oracle.txt` sont ce que cette même bibliothèque relit.
 */
class GuitarProParserTest {
    private fun resource(name: String): ByteArray =
        javaClass.getResourceAsStream("/gp/$name")?.readBytes() ?: error("ressource absente : $name")

    /** Décrit le morceau lu dans le même format texte que les fichiers `.oracle.txt`. */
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

    private fun check(file: String) {
        val expected = String(resource("$file.oracle.txt")).trimEnd('\n').lines()
        val actual = dump(GuitarProParser.parse(resource(file)))
        val limit = minOf(expected.size, actual.size)
        for (i in 0 until limit) {
            if (expected[i] != actual[i]) fail("$file ligne ${i + 1}\n  attendu : ${expected[i]}\n  obtenu  : ${actual[i]}")
        }
        assertEquals("$file : nombre de lignes", expected.size, actual.size)
    }

    @Test fun `GP5 5-10 relu comme la bibliotheque de reference`() = check("rock51.gp5")
    @Test fun `GP5 5-00 relu comme la bibliotheque de reference`() = check("rock50.gp5")
    @Test fun `GP4 relu comme la bibliotheque de reference`() = check("rock4.gp4")
    @Test fun `GP3 relu comme la bibliotheque de reference`() = check("rock3.gp3")

    @Test fun `les mesures de la partition de test sont pleines`() {
        val song = GuitarProParser.parse(resource("rock51.gp5"))
        for (t in song.tracks) for (m in 0 until t.measureCount) {
            val beats = t.voiceBeats(0, m).ifEmpty { t.voiceBeats(1, m) }
            assertEquals("piste ${t.name} mesure ${m + 1}", song.headers[m].lengthTicks, beats.sumOf { it.durationTicks })
        }
    }

    @Test fun `la voix 2 est lue quand la voix 1 est vide`() {
        val song = GuitarProParser.parse(resource("rock51.gp5"))
        val guitar = song.tracks[0]
        assertTrue(guitar.voiceBeats(0, 2).isEmpty())
        assertTrue(guitar.beats(2).isNotEmpty())
        assertEquals(guitar.voiceBeats(1, 2), guitar.beats(2))
    }

    @Test fun `les formats non pris en charge donnent un message clair`() {
        // Une archive illisible (.gp) donne un message, jamais un plantage.
        val gp7 = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 0, 0, 0, 0, 0, 0)
        val e1 = runCatching { GuitarProParser.parse(gp7) }.exceptionOrNull()
        assertTrue("$e1", e1 is GpFormatException)
        val gpx = "BCFZ".toByteArray() + ByteArray(20)
        val e2 = runCatching { GuitarProParser.parse(gpx) }.exceptionOrNull()
        assertTrue(e2 is GpFormatException && e2.message!!.contains("Guitar Pro 6"))
        val junk = ByteArray(200) { (it * 7).toByte() }
        assertTrue(runCatching { GuitarProParser.parse(junk) }.exceptionOrNull() is GpFormatException)
    }

    @Test fun `un fichier tronque ne plante pas`() {
        val bytes = resource("rock51.gp5")
        for (cut in listOf(10, 100, 700, 1500, bytes.size / 2, bytes.size - 200)) {
            val e = runCatching { GuitarProParser.parse(bytes.copyOf(cut)) }.exceptionOrNull()
            assertTrue("coupé à $cut : ${e?.javaClass}", e is GpFormatException)
        }
    }
}
