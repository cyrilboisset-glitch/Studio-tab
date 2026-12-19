package com.studiotab.engine.gp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpTimelineTest {
    private fun header(n: Int, open: Boolean = false, close: Int = 0, alt: Int = 0) =
        GpMeasureHeader(n, 4, 4, open, close, alt, null)

    @Test fun `sans reprise l'ordre est celui de la partition`() {
        assertEquals(listOf(0, 1, 2), GpPlayOrder.expand(List(3) { header(it + 1) }))
    }

    @Test fun `une reprise simple repasse une fois`() {
        val h = listOf(header(1), header(2, open = true), header(3, close = 1), header(4))
        assertEquals(listOf(0, 1, 2, 1, 2, 3), GpPlayOrder.expand(h))
    }

    @Test fun `plusieurs passages`() {
        val h = listOf(header(1, open = true, close = 2), header(2))
        assertEquals(listOf(0, 0, 0, 1), GpPlayOrder.expand(h))
    }

    @Test fun `fins alternees 1 et 2`() {
        // mesure 4 = 1re fin (+ barre de reprise), mesure 5 = 2e fin
        val h = listOf(header(1), header(2, open = true), header(3), header(4, close = 1, alt = 1), header(5, alt = 2), header(6))
        assertEquals(listOf(0, 1, 2, 3, 1, 2, 4, 5), GpPlayOrder.expand(h))
    }

    @Test fun `deux reprises successives gardent chacune leur compte`() {
        val h = listOf(header(1, open = true, close = 1), header(2, open = true, close = 1), header(3))
        assertEquals(listOf(0, 0, 1, 1, 2), GpPlayOrder.expand(h))
    }

    @Test fun `une reprise mal formee ne boucle pas a l'infini`() {
        val h = listOf(header(1, close = 3), header(2, close = 3))
        assertTrue(GpPlayOrder.expand(h).size < 1000)
    }

    private fun rock() = GuitarProParser.parse(javaClass.getResourceAsStream("/gp/rock51.gp5")!!.readBytes())

    @Test fun `la partition de test suit son ordre de reprises`() {
        val tl = GpTimeline(rock())
        // mesures imprimées : 1 2 3 4(1re fin, reprise) 5(2e fin) 6…12
        assertEquals(listOf(0, 1, 2, 3, 1, 2, 4, 5, 6, 7, 8, 9, 10, 11), tl.segments.map { it.measure })
    }

    @Test fun `les durees suivent le tempo et ses changements`() {
        val song = rock()
        val tl = GpTimeline(song)
        val ms = 60000.0 / 93.0
        // première mesure : 4 noires à 93
        assertEquals(4 * ms, tl.segments[0].endMs - tl.segments[0].startMs, 0.01)
        // 7 mesures 4/4 puis une mesure 3/4 à 93 : la mesure 7 imprimée commence à 31 noires
        val m7 = tl.segments.first { it.measure == 6 }
        assertEquals(31 * ms, m7.startMs, 0.01)
        // elle change le tempo à 120 dès son premier temps : 3 noires à 500 ms
        assertEquals(1500.0, m7.endMs - m7.startMs, 0.01)
        // la mesure 12 change de tempo au milieu (70) alors que le tempo courant est 120
        val last = tl.segments.last()
        val change = song.tracks.flatMap { it.allBeats(11) }.first { it.tempo == 70 }
        val expected = change.startTick * 60000.0 / (120 * GP_QUARTER_TICKS) + (3840 - change.startTick) * 60000.0 / (70 * GP_QUARTER_TICKS)
        assertEquals(expected, last.endMs - last.startMs, 0.01)
    }

    @Test fun `locate retrouve la mesure et le temps`() {
        val song = rock()
        val tl = GpTimeline(song)
        val at = tl.locate(1000.0)!!
        assertEquals(0, at.measure)
        assertEquals((1000.0 / (60000.0 / 93.0) * GP_QUARTER_TICKS).toInt(), at.tick)
        // deuxième passage de la mesure 2 (indice 1) : même mesure imprimée, segment différent
        val seg = tl.segments[4]
        val again = tl.locate(seg.startMs + 10)!!
        assertEquals(1, again.measure)
        assertEquals(4, again.segment)
        assertNull(tl.locate(-1.0))
        assertNull(tl.locate(tl.totalMs + 1))
        assertNotNull(tl.locate(tl.totalMs - 1))
    }

    @Test fun `startMsOfMeasure donne la premiere lecture`() {
        val tl = GpTimeline(rock())
        assertEquals(0.0, tl.startMsOfMeasure(0)!!, 0.001)
        assertEquals(tl.segments[1].startMs, tl.startMsOfMeasure(1)!!, 0.001)
    }

    @Test fun `le temps joue est trouve par son tick`() {
        val song = rock()
        val tl = GpTimeline(song)
        val guitar = song.tracks[0]
        val beats = guitar.beats(0)
        assertEquals(0, tl.beatIndex(guitar, 0, 0))
        val last = beats.last()
        assertEquals(beats.size - 1, tl.beatIndex(guitar, 0, last.startTick + last.durationTicks - 1))
    }
}
