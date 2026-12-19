package com.studiotab.engine.gp

import com.studiotab.engine.plugpro.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PdfTabTest {
    @Suppress("UNCHECKED_CAST")
    private fun load(name: String): Pair<PdfPageContent, Any?> {
        val text = javaClass.getResourceAsStream("/pdf/$name")?.readBytes()?.let { String(it) } ?: error("ressource absente : $name")
        val root = MiniJson.parse(text) as Map<String, Any?>
        fun f(m: Map<String, Any?>, k: String) = (m.getValue(k) as Number).toFloat()
        val glyphs = (root["glyphs"] as List<Map<String, Any?>>).map {
            PdfGlyph(f(it, "x"), f(it, "cy"), f(it, "w"), f(it, "size"), it["t"] as String)
        }
        val segs = (root["segments"] as List<Map<String, Any?>>).map { PdfSegment(f(it, "x1"), f(it, "y1"), f(it, "x2"), f(it, "y2")) }
        return PdfPageContent(glyphs, segs) to root["truth"]
    }

    private fun ok(outcome: PdfTabOutcome) = outcome as? PdfTabOutcome.Ok ?: fail("échec : " + (outcome as PdfTabOutcome.Failed).reason).let { error("") }

    /** (tick, [(corde, case)…]) de chaque mesure d'une piste, silences ignorés. */
    private fun played(track: GpTrack): List<List<Pair<Int, List<Pair<Int, Int>>>>> =
        (0 until track.measureCount).map { m ->
            track.voiceBeats(0, m).filter { !it.rest }.map { b -> b.startTick to b.notes.map { it.string to it.fret }.sortedBy { it.first } }
        }

    @Test fun `tablature gravee - notes, rythme, signature et tempo`() {
        val (page, truth) = load("engraved.json")
        val out = ok(PdfTab.convert(listOf(page), PdfTabOptions(title = "T")))
        val song = out.song
        assertEquals(1, song.tracks.size)
        assertEquals(6, song.tracks[0].stringCount)
        assertEquals(4, song.headers.size)
        assertEquals("4/4", out.report.signature)
        assertTrue("signature lue dans le PDF", out.report.signatureFromPdf)
        assertEquals(120, song.tempo)
        assertTrue("tempo lu dans le PDF", out.report.tempoFromPdf)
        @Suppress("UNCHECKED_CAST")
        val expected = (truth as List<List<List<Any?>>>).map { measure ->
            measure.map { e ->
                (e[0] as Number).toInt() to (e[1] as List<List<Number>>).map { it[0].toInt() to it[1].toInt() }.sortedBy { it.first }
            }
        }
        assertEquals(expected, played(song.tracks[0]))
        assertEquals(0, out.report.dropped)
    }

    @Test fun `chaque mesure obtenue est pleine et s'ecrit en Guitar Pro puis se relit`() {
        val (page, _) = load("engraved.json")
        val song = ok(PdfTab.convert(listOf(page))).song
        for (m in 0 until song.tracks[0].measureCount) {
            assertEquals("mesure ${m + 1}", song.headers[m].lengthTicks, song.tracks[0].voiceBeats(0, m).sumOf { it.durationTicks })
        }
        val bytes = GpWriter.write(song)
        val read = GuitarProParser.parse(bytes)
        assertEquals(song.tracks[0].measureCount, read.tracks[0].measureCount)
        assertEquals(played(song.tracks[0]), played(read.tracks[0]))
    }

    @Test fun `tablature en texte - une basse a quatre cordes`() {
        val (page, _) = load("ascii.json")
        val out = ok(PdfTab.convert(listOf(page), PdfTabOptions(numerator = 4, denominator = 4, tempo = 90)))
        val track = out.song.tracks.single()
        assertEquals(4, track.stringCount)
        assertEquals("Basse", track.name)
        assertEquals(2, track.measureCount)
        // Cordes : G=1, D=2, A=3, E=4 ; une colonne = une double-croche (240 ticks).
        val expected = listOf(
            listOf(480 to listOf(3 to 0), 960 to listOf(2 to 0), 1920 to listOf(3 to 3), 3360 to listOf(1 to 0, 2 to 0, 4 to 0)),
            listOf(480 to listOf(1 to 3, 2 to 3, 3 to 1), 1440 to listOf(3 to 1), 1920 to listOf(4 to 3), 2640 to listOf(4 to 0)),
        )
        assertEquals(expected, played(track))
        assertEquals(90, out.song.tempo)
        assertTrue(out.report.warnings.any { it.contains("signature") })
    }

    @Test fun `un PDF sans texte est refuse avec une explication`() {
        val outcome = PdfTab.convert(listOf(PdfPageContent(emptyList(), emptyList())))
        assertTrue(outcome is PdfTabOutcome.Failed)
        assertTrue((outcome as PdfTabOutcome.Failed).reason.contains("scan"))
    }

    @Test fun `un PDF de texte sans tablature est refuse`() {
        val g = "Bonjour".mapIndexed { i, c -> PdfGlyph(50f + i * 6, 100f, 6f, 10f, c.toString()) }
        val outcome = PdfTab.convert(listOf(PdfPageContent(g, emptyList())))
        assertTrue(outcome is PdfTabOutcome.Failed)
    }

    // --- pages construites à la main --------------------------------------------------------------------------------

    private class PageBuilder {
        val glyphs = ArrayList<PdfGlyph>()
        val segments = ArrayList<PdfSegment>()

        /** Une portée de [strings] lignes, [bars] barres, et des notes (x, corde 0.., case). */
        fun staff(top: Float, strings: Int, bars: List<Float>, notes: List<Triple<Float, Int, String>>, spacing: Float = 8f) {
            for (k in 0 until strings) segments += PdfSegment(bars.first(), top + k * spacing, bars.last(), top + k * spacing)
            for (x in bars) segments += PdfSegment(x, top, x, top + (strings - 1) * spacing)
            for ((x, string, text) in notes) {
                text.forEachIndexed { i, c -> glyphs += PdfGlyph(x - 2.2f * text.length + i * 4.4f, top + string * spacing, 4.4f, 8f, c.toString()) }
            }
        }
    }

    @Test fun `guitare et basse dans le meme systeme donnent deux pistes`() {
        val b = PageBuilder()
        for (sys in 0 until 2) {
            val y = 100f + sys * 220f
            // Guitare : mesure 1 = A0 à 0, E2 à la blanche ; basse (4 lignes) : un seul accord.
            b.staff(y, 6, listOf(60f, 260f, 460f), listOf(Triple(70f, 5, "0"), Triple(170f, 4, "12"), Triple(270f, 0, "3")))
            b.staff(y + 90f, 4, listOf(60f, 260f, 460f), listOf(Triple(70f, 3, "0"), Triple(270f, 2, "5")))
        }
        val out = ok(PdfTab.convert(listOf(PdfPageContent(b.glyphs, b.segments))))
        assertEquals(listOf("Guitare", "Basse"), out.song.tracks.map { it.name })
        assertEquals(listOf(6, 4), out.song.tracks.map { it.stringCount })
        assertEquals(4, out.song.headers.size)
        // Les deux pistes ont le même nombre de mesures ; le « 12 » est bien lu comme une seule case.
        assertTrue(out.song.tracks[0].voiceBeats(0, 0).any { b2 -> b2.notes.any { it.fret == 12 && it.string == 5 } })
        assertEquals(10, out.report.notes)
    }

    @Test fun `des doigtes hors des lignes ne sont pas pris pour des cases`() {
        val b = PageBuilder()
        b.staff(100f, 5, listOf(60f, 260f), emptyList())
        // Doigtés entre les lignes d'une portée de notation ordinaire.
        for (i in 0 until 4) b.glyphs += PdfGlyph(80f + i * 30, 100f + 4f + (i % 3) * 8f, 4.4f, 8f, "${i + 1}")
        val outcome = PdfTab.convert(listOf(PdfPageContent(b.glyphs, b.segments)))
        assertTrue(outcome is PdfTabOutcome.Failed)
    }

    @Test fun `plus de notes que de places dans une mesure ne casse pas la mesure`() {
        val b = PageBuilder()
        // 40 notes serrées dans une seule mesure de 4/4 : plus qu'une triple-croche chacune ne le permet.
        val notes = (0 until 40).map { Triple(70f + it * 11f, 2, "${it % 10}") }
        b.staff(100f, 6, listOf(60f, 560f), notes)
        val out = ok(PdfTab.convert(listOf(PdfPageContent(b.glyphs, b.segments))))
        assertEquals(out.song.headers[0].lengthTicks, out.song.tracks[0].voiceBeats(0, 0).sumOf { it.durationTicks })
        // Et le fichier s'écrit.
        GpWriter.write(out.song)
    }
}
