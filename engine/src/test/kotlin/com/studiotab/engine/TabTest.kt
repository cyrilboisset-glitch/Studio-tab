package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class TabTest {
    private fun ev(step: Int, vararg midi: Int, len: Int = 2) = GridEvent(step, midi.map { GridNote(it, step + len, 0.8f) })

    private fun score(events: List<PlannedEvent>, tuning: Tuning = Tunings.bass[0], instrument: Instrument = Instrument.BASS, bpm: Double = 120.0) =
        TabScore(instrument, tuning, bpm, 0.0, events, 0)

    // ───────── Placement sur le manche ─────────

    @Test fun `chaque note jouee donne la bonne hauteur`() {
        val t = Tunings.bass[0]
        val notes = listOf(28, 28, 31, 33, 35, 36, 38, 40, 43, 45, 47, 48, 50, 52, 55)
        val plan = FretPlanner.plan(notes.mapIndexed { i, m -> ev(i * 2, m) }, t, 24)
        assertEquals(notes.size, plan.events.size)
        for ((e, m) in plan.events.zip(notes)) {
            val f = e.notes.single()
            assertEquals(m, t.open[f.string] + f.fret)
            assertTrue(f.fret in 0..24)
        }
    }

    @Test fun `les cordes a vide sont preferees pour une phrase de basse simple`() {
        val plan = FretPlanner.plan(listOf(ev(0, 28), ev(2, 33), ev(4, 38), ev(6, 43)), Tunings.bass[0], 24)
        assertEquals(listOf(0, 1, 2, 3), plan.events.map { it.notes.single().string })
        assertTrue(plan.events.all { it.notes.single().fret == 0 })
    }

    @Test fun `une phrase dans une position reste dans cette position`() {
        // Mi, Sol, La, Si♭, Si, Do sur la corde de La/Mi : la main ne doit pas sauter d'un bout à l'autre du manche.
        val plan = FretPlanner.plan(listOf(40, 43, 45, 46, 47, 48).mapIndexed { i, m -> ev(i * 2, m) }, Tunings.bass[0], 24)
        val frets = plan.events.map { it.notes.single().fret }.filter { it > 0 }
        assertTrue("cases $frets", frets.max() - frets.min() <= 5)
    }

    @Test fun `accord de guitare jouable`() {
        val t = Tunings.guitar[0]
        // Sol majeur ouvert : 3 2 0 0 0 3 (de la corde grave à l'aiguë)
        val plan = FretPlanner.plan(listOf(ev(0, 43, 47, 50, 55, 59, 67, len = 4)), t, 22)
        val e = plan.events.single()
        assertEquals(6, e.notes.size)
        assertEquals(6, e.notes.map { it.string }.toSet().size)
        for (n in e.notes) assertEquals(n.midi, t.open[n.string] + n.fret)
        val fretted = e.notes.filter { it.fret > 0 }.map { it.fret }
        assertTrue(fretted.max() - fretted.min() <= 4)
    }

    @Test fun `accord injouable perd sa note la plus faible`() {
        val t = Tunings.bass[0] // 4 cordes : 5 notes simultanées impossibles
        val notes = listOf(GridNote(40, 2, 0.9f), GridNote(44, 2, 0.8f), GridNote(47, 2, 0.8f), GridNote(52, 2, 0.7f), GridNote(55, 2, 0.1f))
        val plan = FretPlanner.plan(listOf(GridEvent(0, notes)), t, 24)
        assertEquals(4, plan.events.single().notes.size)
        assertTrue(plan.events.single().notes.none { it.midi == 55 })
    }

    @Test fun `une note sous la corde la plus grave est montee d'une octave`() {
        val plan = FretPlanner.plan(listOf(ev(0, 20)), Tunings.bass[0], 24)
        assertEquals(1, plan.adjusted)
        val f = plan.events.single().notes.single()
        assertEquals(32, Tunings.bass[0].open[f.string] + f.fret)
    }

    @Test fun `accordage drop D`() {
        val plan = FretPlanner.plan(listOf(ev(0, 26), ev(2, 28)), Tunings.bass[1], 24)
        val first = plan.events[0].notes.single()
        assertEquals(0, first.string)
        assertEquals(0, first.fret) // Ré grave à vide
    }

    // ───────── Quantification ─────────

    @Test fun `quantification sur la grille de doubles-croches`() {
        // 120 BPM : une double-croche = 0,125 s.
        val notes = listOf(
            NoteEvent((1.0 * BasicPitch.FRAME_RATE).toInt(), (1.25 * BasicPitch.FRAME_RATE).toInt(), 40, 0.8f),
            NoteEvent((1.5 * BasicPitch.FRAME_RATE).toInt(), (1.75 * BasicPitch.FRAME_RATE).toInt(), 43, 0.8f),
        )
        val (events, origin) = Quantizer.toGrid(notes, 120.0, 0.0, true)
        assertEquals(0.0, origin, 1e-9)
        assertEquals(listOf(8, 12), events.map { it.step })
        assertEquals(10, events[0].notes.single().endStep)
    }

    @Test fun `la mesure 1 commence au 1 qui precede la premiere note`() {
        val n = NoteEvent((10.0 * BasicPitch.FRAME_RATE).toInt(), (10.2 * BasicPitch.FRAME_RATE).toInt(), 40, 0.8f)
        val (events, origin) = Quantizer.toGrid(listOf(n), 120.0, 0.0, true)
        // Mesures de 2 s : 10 s est au début de la mesure 6 ; origine = 10 s, première note au pas 0.
        assertEquals(10.0, origin, 0.01)
        assertEquals(0, events.single().step)
    }

    @Test fun `basse monophonique et accord de guitare`() {
        val f = BasicPitch.FRAME_RATE
        val chord = listOf(
            NoteEvent((1.0 * f).toInt(), (1.5 * f).toInt(), 40, 0.8f),
            NoteEvent((1.0 * f).toInt() + 1, (1.5 * f).toInt(), 47, 0.7f),
        )
        val (guitar, _) = Quantizer.toGrid(chord, 120.0, 0.0, false)
        assertEquals(2, guitar.single().notes.size)
        val (bass, _) = Quantizer.toGrid(chord, 120.0, 0.0, true)
        assertEquals(1, bass.single().notes.size)
    }

    // ───────── Exports ─────────

    private fun sampleScore(): TabScore {
        // Une basse sur 3 mesures, avec une note qui franchit la barre de mesure et une note à durée irrégulière.
        val events = listOf(
            PlannedEvent(0, 4, listOf(Fingering(28, 0, 0, 4)), false),
            PlannedEvent(4, 4, listOf(Fingering(40, 1, 7, 8)), false),
            PlannedEvent(14, 7, listOf(Fingering(43, 3, 0, 21)), false), // franchit la mesure 1 -> 2, durée 7
            PlannedEvent(32, 5, listOf(Fingering(45, 1, 12, 37)), false), // mesure 3, durée 5
        )
        return score(events)
    }

    @Test fun `tablature texte`() {
        val s = sampleScore()
        val text = AsciiTab.render(s, "Test - Titre", measuresPerRow = 2)
        val lines = text.lines()
        assertTrue(text.contains("120.0 BPM"))
        // Quatre lignes de cordes par rangée, largeur : étiquette + | + 2 × (48 + |).
        val stringLines = lines.filter { it.startsWith("E|") || it.startsWith("A|") || it.startsWith("D|") || it.startsWith("G|") }
        assertEquals(8, stringLines.size) // 2 rangées (3 mesures, 2 par rangée)
        assertEquals(2 + 49 * 2 - 1 + 1 - 1 + 1, stringLines.first().length) // « G| » + 2 × (48 + « | »)
        val g = stringLines.first { it.startsWith("G|") }
        assertTrue(g.substring(2).startsWith("---")) // pas de note à vide sur le Sol au pas 0
        val e = stringLines.first { it.startsWith("E|") }
        assertTrue(e.substring(2).startsWith("0--"))
    }

    @Test fun `MusicXML bien forme et mesures completes`() {
        val s = sampleScore()
        val xml = MusicXml.render(s, "Test & <titre>")
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
        val measures = doc.getElementsByTagName("measure")
        assertEquals(s.barCount, measures.length)
        var carryTie = false
        for (m in 0 until measures.length) {
            val measure = measures.item(m) as Element
            var total = 0
            val notes = measure.getElementsByTagName("note")
            for (i in 0 until notes.length) {
                val note = notes.item(i) as Element
                val isChord = note.getElementsByTagName("chord").length > 0
                if (!isChord) total += note.getElementsByTagName("duration").item(0).textContent.toInt()
            }
            assertEquals("durée de la mesure ${m + 1}", 16, total)
        }
        // Chaque liaison ouverte est refermée.
        val starts = xml.split("<tie type=\"start\"/>").size - 1
        val stops = xml.split("<tie type=\"stop\"/>").size - 1
        assertEquals(starts, stops)
        assertTrue(starts >= 2)
        // Cordes : la basse a 4 cordes, la corde de Mi grave est la numéro 4.
        assertTrue(xml.contains("<string>4</string><fret>0</fret>"))
        assertTrue(xml.contains("<per-minute>120.0</per-minute>"))
        assertTrue(xml.contains("Test &amp; &lt;titre&gt;"))
    }

    @Test fun `decoupage des durees`() {
        assertEquals(listOf(4, 1), MusicXml.split(5))
        assertEquals(listOf(6, 1), MusicXml.split(7))
        assertEquals(listOf(12, 3), MusicXml.split(15))
        assertEquals(listOf(16), MusicXml.split(16))
        for (d in 1..40) assertEquals(d, MusicXml.split(d).sum())
    }

    @Test fun `fichier MIDI valide`() {
        val s = sampleScore()
        val bytes = MidiFile.write(listOf(MidiFile.Track("Basse", 0, 33, s)), 120.0)
        assertEquals("MThd", String(bytes, 0, 4))
        assertEquals(1, ((bytes[8].toInt() and 0xFF) shl 8) or (bytes[9].toInt() and 0xFF)) // format 1
        assertEquals(2, ((bytes[10].toInt() and 0xFF) shl 8) or (bytes[11].toInt() and 0xFF)) // 2 pistes
        // Compte les « note on » de la 2e piste.
        var pos = 14
        var track = 0
        var noteOns = 0
        var lastNoteOnTick = 0
        while (pos < bytes.size) {
            assertEquals("MTrk", String(bytes, pos, 4))
            val len = ((bytes[pos + 4].toInt() and 0xFF) shl 24) or ((bytes[pos + 5].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 6].toInt() and 0xFF) shl 8) or (bytes[pos + 7].toInt() and 0xFF)
            if (track == 1) {
                var p = pos + 8
                val end = p + len
                var tick = 0
                var status = 0
                while (p < end) {
                    var delta = 0
                    while (true) { val b = bytes[p++].toInt() and 0xFF; delta = (delta shl 7) or (b and 0x7F); if (b and 0x80 == 0) break }
                    tick += delta
                    val b = bytes[p].toInt() and 0xFF
                    if (b == 0xFF) { p += 3 + (bytes[p + 2].toInt() and 0xFF); continue }
                    status = b
                    p++
                    when (status and 0xF0) {
                        0x90 -> { noteOns++; lastNoteOnTick = tick; p += 2 }
                        0x80 -> p += 2
                        0xC0 -> p += 1
                    }
                }
            }
            pos += 8 + len
            track++
        }
        assertEquals(4, noteOns)
        assertEquals(32 * 120, lastNoteOnTick) // pas 32 × 120 ticks
    }
}

class MonoAudioTest {
    private class SineSource(override val frames: Long, val hz: Double) : PcmSource {
        override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
            for (i in 0 until count) {
                val v = (0.5 * kotlin.math.sin(2 * Math.PI * hz * (start + i) / 44100.0)).toFloat()
                left[i] = v
                right[i] = v
            }
        }
    }

    @org.junit.Test fun `stereo 44,1 kHz vers mono 22,05 kHz`() {
        val out = MonoAudio.to22k(SineSource(44100L * 3, 220.0))
        org.junit.Assert.assertEquals(22050 * 3.0, out.size.toDouble(), 64.0)
        // Le niveau est conservé (hors bords du filtre) et la fréquence aussi : ~220 passages par zéro montants par seconde.
        val mid = out.copyOfRange(2000, out.size - 2000)
        org.junit.Assert.assertEquals(0.5, mid.max().toDouble(), 0.03)
        var crossings = 0
        for (i in 1 until mid.size) if (mid[i - 1] < 0f && mid[i] >= 0f) crossings++
        org.junit.Assert.assertEquals(220.0 * mid.size / 22050.0, crossings.toDouble(), 2.0)
    }
}
