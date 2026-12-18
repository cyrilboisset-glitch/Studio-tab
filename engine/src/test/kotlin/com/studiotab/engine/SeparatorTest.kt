package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class SeparatorTest {

    private class MemorySource(val l: FloatArray, val r: FloatArray) : PcmSource {
        override val frames: Long = l.size.toLong()
        override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
            for (i in 0 until count) {
                val p = start + i
                left[i] = if (p < frames) l[p.toInt()] else 0f
                right[i] = if (p < frames) r[p.toInt()] else 0f
            }
        }
    }

    private class MemorySink : StemSink {
        val l = ArrayList<Float>()
        val r = ArrayList<Float>()
        override fun write(left: FloatArray, right: FloatArray, count: Int) {
            for (i in 0 until count) { l += left[i]; r += right[i] }
        }
        override fun close() {}
    }

    /** « Modèle » factice : répartit le signal sur les 6 pistes (1/2, 1/4, 1/8, 1/16, 1/32, 1/32 → somme = 1). */
    private class SplitRunner(val segment: Int) : ChunkRunner {
        val shares = floatArrayOf(0.5f, 0.25f, 0.125f, 0.0625f, 0.03125f, 0.03125f)
        override fun run(input: FloatArray, output: FloatArray) {
            for (s in 0 until 6) for (ch in 0 until 2) for (n in 0 until segment) {
                output[(s * 2 + ch) * segment + n] = input[ch * segment + n] * shares[s]
            }
        }
    }

    private fun check(frames: Int, segment: Int) {
        val rnd = Random(frames.toLong())
        val l = FloatArray(frames) { rnd.nextFloat() * 2 - 1 }
        val r = FloatArray(frames) { rnd.nextFloat() * 2 - 1 }
        val sinks = List(6) { MemorySink() }
        val chunksSeen = ArrayList<Int>()
        val separator = Separator(SplitRunner(segment), segment)
        separator.separate(MemorySource(l, r), sinks, { done, total -> chunksSeen += done; assertTrue(done <= total) })

        assertEquals("nombre de segments", separator.chunkCount(frames.toLong()), chunksSeen.size)
        for (s in 0 until 6) {
            assertEquals("longueur piste $s ($frames échantillons)", frames, sinks[s].l.size)
        }
        for (n in 0 until frames) {
            var sumL = 0f
            var sumR = 0f
            for (s in 0 until 6) { sumL += sinks[s].l[n]; sumR += sinks[s].r[n] }
            assertEquals("gauche @$n ($frames)", l[n], sumL, 1e-5f)
            assertEquals("droite @$n ($frames)", r[n], sumR, 1e-5f)
        }
        // La piste 0 doit valoir exactement la moitié du signal : le raccord entre segments ne crée aucun saut.
        for (n in 0 until frames) assertEquals(l[n] * 0.5f, sinks[0].l[n], 1e-5f)
    }

    @Test fun `un seul segment incomplet`() = check(frames = 700, segment = 1000)
    @Test fun `exactement un segment`() = check(frames = 1000, segment = 1000)
    @Test fun `un echantillon de plus qu'un segment`() = check(frames = 1001, segment = 1000)
    @Test fun `plusieurs segments`() = check(frames = 3300, segment = 1000)
    @Test fun `fin pile sur un raccord`() = check(frames = 1000 + 750 * 2, segment = 1000)

    @Test fun `annulation`() {
        val separator = Separator(SplitRunner(1000), 1000)
        val src = MemorySource(FloatArray(5000), FloatArray(5000))
        var calls = 0
        try {
            separator.separate(src, List(6) { MemorySink() }, { _, _ -> calls++ }, isCancelled = { calls >= 2 })
            throw AssertionError("aurait dû être annulé")
        } catch (e: SeparationCancelled) {
            assertEquals(2, calls)
        }
    }

    @Test fun `nombre de segments avec les vraies tailles`() {
        val s = Separator(SplitRunner(Htdemucs.SEGMENT))
        assertEquals(1, s.chunkCount(1))
        assertEquals(1, s.chunkCount(Htdemucs.SEGMENT.toLong()))
        assertEquals(2, s.chunkCount(Htdemucs.SEGMENT + 1L))
        // 4 minutes = 10 584 000 échantillons
        assertEquals(41, s.chunkCount(44_100L * 240))
    }
}
