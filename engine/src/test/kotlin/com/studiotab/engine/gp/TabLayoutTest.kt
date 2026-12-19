package com.studiotab.engine.gp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TabLayoutTest {
    private fun track(vararg beats: GpBeat) =
        GpTrack("Basse", listOf(43, 38, 33, 28), false, listOf(listOf(beats.toList())))

    private fun note(s: Int, f: Int, k: NoteKind = NoteKind.NORMAL, ghost: Boolean = false) = GpNote(s, f, k, ghost)

    @Test fun `les cordes sont nommees de la plus aigue a la plus grave`() {
        assertEquals(listOf("G", "D", "A", "E"), TabLayout.stringLabels(track()))
    }

    @Test fun `une mesure de quatre noires`() {
        val t = track(
            GpBeat(0, 960, listOf(note(4, 3)), null), GpBeat(960, 960, listOf(note(3, 12)), null),
            GpBeat(1920, 960, emptyList(), null), GpBeat(2880, 960, listOf(note(1, 0, NoteKind.DEAD)), null),
        )
        val m = TabLayout.measure(t, 0, 80)
        assertEquals(4, m.lines.size)
        assertTrue("toutes les lignes ont la même largeur", m.lines.all { it.length == m.width })
        assertTrue(m.lines[3].startsWith("-3-"))   // corde 4 (grave), case 3
        assertTrue(m.lines[2].contains("12"))
        assertTrue(m.lines[0].contains("x"))
        assertEquals(4, m.beatStart.size)
        // les colonnes des temps se suivent sans trou
        for (i in 1 until 4) assertEquals(m.beatEnd[i - 1], m.beatStart[i])
        assertEquals(m.width, m.beatEnd.last())
    }

    @Test fun `les notes liees et fantomes sont entre parentheses`() {
        val t = track(GpBeat(0, 3840, listOf(note(4, 5, NoteKind.TIE), note(3, 7, ghost = true)), null))
        val m = TabLayout.measure(t, 0, 80)
        assertTrue(m.lines[3].contains("(5)"))
        assertTrue(m.lines[2].contains("(7)"))
    }

    @Test fun `une mesure trop large est resserree`() {
        val beats = (0 until 16).map { GpBeat(it * 240, 240, listOf(note(4, 10 + it % 3)), null) }
        val wide = TabLayout.measure(track(*beats.toTypedArray()), 0, 200)
        val narrow = TabLayout.measure(track(*beats.toTypedArray()), 0, 40)
        assertTrue(narrow.width <= wide.width)
        assertTrue(narrow.width >= 16 * 3) // jamais plus étroit que les nombres eux-mêmes
        // les chiffres à deux chiffres ne sont jamais coupés
        assertTrue(narrow.lines[3].contains("10") && narrow.lines[3].contains("12"))
    }

    @Test fun `une mesure vide reste affichable`() {
        val m = TabLayout.measure(GpTrack("x", listOf(40, 45), false, listOf(listOf(emptyList()))), 0, 60)
        assertEquals(2, m.lines.size)
        assertTrue(m.width > 0)
    }

    @Test fun `la mise en page de la partition de test ne perd aucune note`() {
        val song = GuitarProParser.parse(javaClass.getResourceAsStream("/gp/rock51.gp5")!!.readBytes())
        for (t in song.tracks.filter { !it.percussion }) for (mi in 0 until t.measureCount) {
            val m = TabLayout.measure(t, mi, 120)
            val digits = m.lines.joinToString("").count { it.isDigit() || it == 'x' }
            val expected = t.beats(mi).sumOf { b -> b.notes.sumOf { n -> if (n.kind == NoteKind.DEAD) 1 else n.fret.toString().length } }
            assertEquals("piste ${t.name} mesure ${mi + 1}", expected, digits)
        }
    }
}
