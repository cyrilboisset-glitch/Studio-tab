package com.studiotab.engine.analysis

import com.studiotab.engine.analysis.SyntheticTone.SR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetPlannerTest {
    private fun plan(x: DoubleArray, inst: Instrument) =
        PresetPlanner.plan(ToneAnalyzer.analyze(SyntheticTone.toFloat(x), SR, inst))

    private val ampNames = com.studiotab.engine.plugpro.PlugProCatalog.modules.first { it.key == "amp" }.effects.map { it.name }

    @Test
    fun cleanGuitarGetsACleanAmpAndNoGate() {
        val p = plan(SyntheticTone.mutedPhrase(Instrument.GUITAR), Instrument.GUITAR).preset
        assertTrue(p.module("amp").effect.name in listOf("Twin Reverb", "Jazz Clean", "Deluxe Rvb"))
        assertFalse(p.module("gate").enabled)
        assertFalse(p.module("efx").enabled)
    }

    @Test
    fun saturatedGuitarGetsAHighGainAmpAndAGate() {
        val x = SyntheticTone.drive(SyntheticTone.mutedPhrase(Instrument.GUITAR), 32.0)
        val p = plan(x, Instrument.GUITAR).preset
        assertTrue(p.module("amp").effect.name in listOf("Slo 100", "Dual Rect", "Uber HiGain"))
        assertTrue(p.module("gate").enabled)
        val gain = p.module("amp").effect.params.indexOfFirst { it.name == "Gain" }
        assertTrue("gain élevé", p.module("amp").values[gain] >= 60)
    }

    @Test
    fun saturatedBassUsesAFuzzIntoACleanBassAmp() {
        val x = SyntheticTone.drive(SyntheticTone.mutedPhrase(Instrument.BASS), 32.0)
        val p = plan(x, Instrument.BASS).preset
        assertEquals("Bass Mate", p.module("amp").effect.name)
        assertTrue(p.module("efx").enabled)
        assertEquals("Muff Fuzz", p.module("efx").effect.name)
        assertTrue("baffle de basse", p.module("cab").effect.category?.contains("Bass") == true ||
            p.module("cab").effect.name in listOf("BS410", "AMP_SV410", "AGL_DB810"))
    }

    @Test
    fun reverbAndDelayAreOnlyEnabledWhenMeasured() {
        val dry = SyntheticTone.mutedPhrase(Instrument.GUITAR)
        val pDry = plan(dry, Instrument.GUITAR).preset
        assertFalse(pDry.module("reverb").enabled)
        assertFalse(pDry.module("delay").enabled)
        val wet = SyntheticTone.delay(SyntheticTone.reverb(dry, 1.0, 0.3), 450, 0.3, 0.3)
        val plan = plan(wet, Instrument.GUITAR)
        val p = plan.preset
        assertTrue(p.module("reverb").enabled)
        assertTrue(p.module("delay").enabled)
        // le temps de delay du curseur correspond à ≈ 450 ms
        val m = p.module("delay")
        val i = m.effect.params.indexOfFirst { it.name == "Time" }
        val ms = com.studiotab.engine.plugpro.PlugProValues.delaySeconds(m.effect.params[i].kind, m.values[i]) * 1000
        assertEquals(450.0, ms, 30.0)
        assertTrue(plan.items.any { it.title == "Modulation" })
    }

    @Test
    fun everyProposedValueIsValidAndSendable() {
        for (inst in Instrument.values()) for (g in listOf(1.0, 4.0, 16.0, 64.0)) {
            val base = SyntheticTone.mutedPhrase(inst)
            val x = if (g == 1.0) base else SyntheticTone.drive(base, g)
            val plan = plan(x, inst)
            assertTrue(plan.preset.module("amp").effect.name in ampNames)
            for (m in plan.preset.modules) for ((i, pd) in m.effect.params.withIndex()) {
                assertTrue("${m.effect.name}/${pd.name} = ${m.values[i]}", m.values[i] in 0..com.studiotab.engine.plugpro.PlugProValues.max(pd))
            }
            // tous les messages se construisent sans erreur (valeurs et CC dans les limites MIDI)
            assertTrue(plan.preset.messagesFull().isNotEmpty())
            assertTrue(plan.items.size >= 6)
        }
    }

    @Test
    fun brighterToneRaisesTheTrebleKnob() {
        val dry = SyntheticTone.mutedPhrase(Instrument.GUITAR)
        fun treble(x: DoubleArray): Int {
            val p = plan(x, Instrument.GUITAR).preset
            val amp = p.module("amp")
            val i = amp.effect.params.indexOfFirst { it.name == "Treble" || it.name == "Tone" }
            return amp.values[i]
        }
        val dark = treble(SyntheticTone.tilt(dry, 4.0, -8.0))
        val bright = treble(SyntheticTone.tilt(dry, -4.0, 8.0))
        println("aigus : sombre $dark, clair $bright")
        assertTrue(bright > dark + 10)
    }
}
