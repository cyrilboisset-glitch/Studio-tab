package com.studiotab.engine.analysis

import com.studiotab.engine.analysis.SyntheticTone.SR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ces tests utilisent des signaux de synthèse dont les réglages sont connus. Ils prouvent que les mesures
 * retrouvent ces réglages ; ils ne prouvent pas que la mesure est juste sur un vrai morceau mixé.
 */
class ToneAnalyzerTest {
    private fun analyze(x: DoubleArray, inst: Instrument = Instrument.GUITAR) =
        ToneAnalyzer.analyze(SyntheticTone.toFloat(x), SR, inst)

    @Test
    fun driveGrowsWithGain() {
        for (inst in Instrument.values()) {
            val dry = SyntheticTone.mutedPhrase(inst)
            val scores = listOf(1.0, 4.0, 16.0, 64.0).map { g ->
                val x = if (g == 1.0) dry else SyntheticTone.drive(dry, g)
                val r = analyze(x, inst)
                println("${inst.label} gain $g : pente ${r.sustainSlopeDbPerS?.let { "%.1f".format(it) }} dB/s, ${r.isolatedNotes} notes, saturation %.0f (${r.driveClass.label})".format(r.drive))
                r
            }
            for (i in 1 until scores.size) assertTrue("${inst.label} : la saturation doit croître", scores[i].drive > scores[i - 1].drive)
            assertEquals(DriveClass.CLEAN, scores.first().driveClass)
            assertEquals(DriveClass.SATURATED, scores.last().driveClass)
            assertTrue("assez de notes isolées", scores.first().isolatedNotes >= 12)
        }
    }

    @Test
    fun reverbDecayIsRecovered() {
        val dry = SyntheticTone.mutedPhrase(Instrument.GUITAR)
        val r0 = analyze(dry).reverb
        println("sec : détectée=${r0.detected} queue=${r0.tailDb} offsets=${r0.offsets}")
        assertFalse("pas de réverbération sur le signal sec", r0.detected)
        for ((rt, mix) in listOf(0.6 to 0.3, 1.0 to 0.3, 2.0 to 0.2)) {
            val r = analyze(SyntheticTone.reverb(dry, rt, mix)).reverb
            println("RT $rt mix $mix : détectée=${r.detected} durée=${r.decaySeconds} queue=${r.tailDb} offsets=${r.offsets}")
            assertTrue("réverb RT $rt détectée", r.detected)
            val d = r.decaySeconds
            assertNotNull(d)
            assertTrue("RT $rt estimé $d", d!! > rt * 0.6 && d < rt * 1.5)
        }
    }

    @Test
    fun delayTimeIsRecovered() {
        val dry = SyntheticTone.mutedPhrase(Instrument.GUITAR)
        val d0 = analyze(dry).delay
        println("sec : détecté=${d0.detected} force=${d0.strength}")
        assertFalse("pas de delay sur le signal sec", d0.detected)
        for (ms in listOf(250, 300, 450, 600)) {
            val r = analyze(SyntheticTone.delay(dry, ms, 0.3, 0.3)).delay
            println("delay $ms ms : détecté=${r.detected} temps=${r.timeSeconds} force=${r.strength}")
            assertTrue("delay $ms ms détecté", r.detected)
            assertEquals(ms / 1000.0, r.timeSeconds!!, 0.02)
        }
    }

    @Test
    fun otherEffectsAreNotMistakenForDelay() {
        val dry = SyntheticTone.mutedPhrase(Instrument.GUITAR)
        assertFalse(analyze(SyntheticTone.reverb(dry, 1.0, 0.3)).delay.detected)
        assertFalse(analyze(SyntheticTone.drive(dry, 16.0)).delay.detected)
    }

    @Test
    fun brightnessShowsInTheBands() {
        val dry = SyntheticTone.mutedPhrase(Instrument.GUITAR)
        val flat = analyze(dry).bands.dbRelMid
        val bright = analyze(SyntheticTone.tilt(dry, -6.0, 6.0)).bands.dbRelMid
        val dark = analyze(SyntheticTone.tilt(dry, 6.0, -6.0)).bands.dbRelMid
        println("plat ${flat.toList().map { "%.1f".format(it) }} clair ${bright.toList().map { "%.1f".format(it) }} sombre ${dark.toList().map { "%.1f".format(it) }}")
        assertTrue("les aigus montent", bright[2] > flat[2] + 4)
        assertTrue("les graves montent", dark[0] > flat[0] + 3)
        assertTrue(bright[2] > dark[2] + 8)
    }

    @Test
    fun silenceIsRefused() {
        try {
            ToneAnalyzer.analyze(FloatArray(SR * 5), SR, Instrument.GUITAR)
            org.junit.Assert.fail("une piste silencieuse doit être refusée")
        } catch (_: IllegalArgumentException) {
        }
    }
}
