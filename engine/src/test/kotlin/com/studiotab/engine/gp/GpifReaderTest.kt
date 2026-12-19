package com.studiotab.engine.gp

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * `sample7.gp` est écrit à la main par `tools/gen_gpif_fixture.py` d'après la structure GPIF documentée par d'autres lecteurs :
 * ce n'est pas un fichier de Guitar Pro. Ces tests vérifient que la structure décrite est bien lue ; ils ne prouvent pas
 * que tous les fichiers de Guitar Pro 7/8 le seront.
 */
class GpifReaderTest {
    private fun resource(name: String): ByteArray =
        javaClass.getResourceAsStream("/gp/$name")?.readBytes() ?: error("ressource absente : $name")

    private fun dump(song: GpSong): List<String> {
        val out = ArrayList<String>()
        out += "SONG\t${song.title}\t${song.artist}\t${song.tempo}"
        for (h in song.headers) {
            out += "M\t${h.number}\t${h.numerator}\t${h.denominator}\t${if (h.repeatOpen) 1 else 0}\t${h.repeatClose}\t${h.repeatAlternative}\t${h.lengthTicks}\t${h.marker ?: ""}"
        }
        for ((ti, t) in song.tracks.withIndex()) {
            out += "T\t$ti\t${t.name}\t${if (t.percussion) 1 else 0}\t${t.tuning.joinToString(",")}"
        }
        for ((ti, t) in song.tracks.withIndex()) for (v in 0 until t.voiceCount) for (m in 0 until t.measureCount) {
            for (b in t.voiceBeats(v, m)) {
                val notes = b.notes.joinToString(";") {
                    "${it.string}:${it.fret}:${when (it.kind) { NoteKind.NORMAL -> "n"; NoteKind.TIE -> "t"; NoteKind.DEAD -> "x" }}:${if (it.ghost) 1 else 0}"
                }
                out += "B\t$ti\t$v\t$m\t${b.startTick}\t${b.durationTicks}\t${if (b.rest) 1 else 0}\t${b.tempo ?: ""}\t$notes"
            }
        }
        return out
    }

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return bytes.toByteArray()
    }

    @Test fun `un fichier gp est lu comme prevu`() {
        val expected = String(resource("sample7.gp.expected.txt")).trimEnd('\n').lines()
        val actual = dump(GuitarProParser.parse(resource("sample7.gp")))
        for (i in 0 until minOf(expected.size, actual.size)) {
            if (expected[i] != actual[i]) fail("ligne ${i + 1}\n  attendu : ${expected[i]}\n  obtenu  : ${actual[i]}")
        }
        assertEquals(expected.size, actual.size)
    }

    @Test fun `la piste de piano sans cordes est ignoree`() {
        val song = GuitarProParser.parse(resource("sample7.gp"))
        assertEquals(listOf("Guitare", "Basse"), song.tracks.map { it.name })
    }

    @Test fun `une archive sans partition est refusee avec un message`() {
        try {
            GuitarProParser.parse(zip(mapOf("autre.txt" to "x".toByteArray())))
            fail("devait échouer")
        } catch (e: GpFormatException) {
            assertTrue(e.message!!, e.message!!.contains("score.gpif"))
        }
    }

    @Test fun `un XML casse est refuse avec un message`() {
        try {
            GuitarProParser.parse(zip(mapOf("Content/score.gpif" to "<GPIF><Score>".toByteArray())))
            fail("devait échouer")
        } catch (e: GpFormatException) {
            assertTrue(e.message!!, e.message!!.contains("XML"))
        }
    }

    @Test fun `une entite externe n'est pas lue`() {
        val evil = """<?xml version="1.0"?><!DOCTYPE GPIF [<!ENTITY x SYSTEM "file:///etc/passwd">]><GPIF><Score><Title>&x;</Title></Score></GPIF>"""
        try {
            val song = GuitarProParser.parse(zip(mapOf("Content/score.gpif" to evil.toByteArray())))
            assertTrue("le contenu d'un fichier local ne doit jamais ressortir", !song.title.contains("root:"))
        } catch (e: GpFormatException) {
            // refusé : très bien aussi
        }
    }

    @Test fun `une partition sans piste a cordes est expliquee`() {
        val xml = """<GPIF><MasterTrack><Tracks>0</Tracks></MasterTrack><Tracks><Track id="0"><Name>Piano</Name></Track></Tracks>
            <MasterBars><MasterBar><Time>4/4</Time><Bars>0</Bars></MasterBar></MasterBars><Bars><Bar id="0"><Voices>-1 -1 -1 -1</Voices></Bar></Bars></GPIF>"""
        try {
            GuitarProParser.parse(zip(mapOf("Content/score.gpif" to xml.toByteArray())))
            fail("devait échouer")
        } catch (e: GpFormatException) {
            assertTrue(e.message!!, e.message!!.contains("cordes"))
        }
    }

    @Test fun `les mesures lues sont pleines`() {
        // Les deux lecteurs rendent le même modèle pour la même musique : durées d'une mesure pleines.
        val song = GuitarProParser.parse(resource("sample7.gp"))
        for (t in song.tracks) for (m in 0 until t.measureCount) {
            assertEquals("${t.name} mesure ${m + 1}", song.headers[m].lengthTicks, t.voiceBeats(0, m).sumOf { it.durationTicks })
        }
        // Les triolets ne s'écrivent pas encore en GP5 : l'écrivain le dit au lieu d'écrire un fichier faux.
        try { GpWriter.write(song); fail("devait refuser les triolets") } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("320")) }
    }
}
