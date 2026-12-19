package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.exp

class TempoTest {
    private val sr = TempoEstimator.SAMPLE_RATE

    /** Pistes de percussions : une rafale de bruit à chaque temps (plus forte tous les 4 temps), éventuellement des croches faibles. */
    private fun beats(bpm: Double, seconds: Int, eighths: Boolean = false, rate: Int = sr): FloatArray {
        val out = FloatArray(seconds * rate)
        val rnd = Random(7)
        val period = 60.0 / bpm
        var k = 0
        while (true) {
            val t0 = 0.4 + k * period / (if (eighths) 2 else 1)
            if (t0 >= seconds - 0.1) break
            val strong = if (eighths) k % 2 == 0 else true
            val accent = if ((if (eighths) k / 2 else k) % 4 == 0) 1.0 else 0.6
            val amp = (if (strong) 0.8 else 0.3) * accent
            val start = (t0 * rate).toInt()
            for (i in 0 until (0.06 * rate).toInt()) {
                val j = start + i
                if (j >= out.size) break
                out[j] += (amp * exp(-i / (0.012 * rate)) * (rnd.nextDouble() * 2 - 1)).toFloat()
            }
            k++
        }
        return out
    }

    @Test fun `trouve 93 battements par minute`() {
        val e = TempoEstimator.estimate(beats(93.0, 60), sr)
        assertNotNull(e)
        assertEquals(93.0, e!!.bpm, 0.6)
    }

    @Test fun `trouve 120 et 100 battements par minute`() {
        assertEquals(120.0, TempoEstimator.estimate(beats(120.0, 50), sr)!!.bpm, 0.6)
        assertEquals(100.0, TempoEstimator.estimate(beats(100.0, 50), sr)!!.bpm, 0.6)
    }

    @Test fun `des croches ne doublent pas le tempo`() {
        assertEquals(93.0, TempoEstimator.estimate(beats(93.0, 60, eighths = true), sr)!!.bpm, 0.8)
    }

    @Test fun `un tempo hors plage est ramene par 2`() {
        // 170 → 85 (le tempo est replié dans 72..150), à corriger au besoin avec × 2.
        val bpm = TempoEstimator.estimate(beats(170.0, 50), sr)!!.bpm
        assertTrue("replié : $bpm", bpm in TempoEstimator.FOLD_MIN..TempoEstimator.FOLD_MAX)
        assertTrue("85 ou 170 : $bpm", Math.abs(bpm - 85.0) < 1.0 || Math.abs(bpm - 170.0) < 2.0)
    }

    @Test fun `le silence ne donne aucun tempo`() {
        assertNull(TempoEstimator.estimate(FloatArray(sr * 30), sr))
    }

    @Test fun `le tempo se lit aussi sur des pistes stereo 44,1 kHz`() {
        val mono = beats(93.0, 60, rate = 44100)
        val src = object : PcmSource {
            override val frames = mono.size.toLong()
            override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
                for (i in 0 until count) {
                    val f = (start + i).toInt()
                    val v = if (f in mono.indices) mono[f] else 0f
                    left[i] = v
                    right[i] = v
                }
            }
        }
        val e = TempoEstimator.estimate(listOf(src to 1f))
        assertNotNull(e)
        assertEquals(93.0, e!!.bpm, 0.6)
    }
}
