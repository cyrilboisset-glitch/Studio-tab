package com.studiotab.engine.sim

import com.studiotab.engine.analysis.Instrument
import com.studiotab.engine.analysis.ToneAnalyzer
import com.studiotab.engine.plugpro.PlugProCatalog
import com.studiotab.engine.plugpro.PlugProPreset
import kotlin.math.abs
import kotlin.math.log10
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AmpSimTest {
    private val sr = 48000
    private val guitar = TestSignals.plucks(sr, 6.0)

    private fun db(x: Double) = 20 * log10(x.coerceAtLeast(1e-9))

    private fun preset(vararg sel: Pair<String, String>, enable: Set<String> = emptySet()): PlugProPreset {
        val p = PlugProPreset.defaults()
        for ((key, name) in sel) {
            val m = p.module(key)
            p.selectEffect(key, m.def.effects.indexOfFirst { it.name == name }.also { require(it >= 0) { name } })
            p.module(key).enabled = true
        }
        for (k in enable) p.module(k).enabled = true
        return p
    }

    @Test
    fun everyEffectProducesFiniteReasonableAudio() {
        val sim = AmpSim(sr)
        val report = StringBuilder()
        for (mod in PlugProCatalog.modules) {
            for ((pos, eff) in mod.effects.withIndex()) {
                val p = PlugProPreset.defaults()
                p.module("gate").enabled = false
                p.module("amp").enabled = mod.key == "amp"
                p.module("cab").enabled = mod.key == "cab"
                p.module("eq").enabled = mod.key == "eq"
                for (k in listOf("comp", "efx", "mod", "delay", "reverb")) p.module(k).enabled = false
                p.selectEffect(mod.key, pos)
                p.module(mod.key).enabled = true
                val out = sim.render(guitar, p)
                val peak = out.maxOf { abs(it) }
                assertTrue("${mod.key}/${eff.name} : valeurs non finies", out.all { it.isFinite() })
                assertTrue("${mod.key}/${eff.name} : crête $peak", peak < 1.5f)
                val rms = TestSignals.rms(out, sr / 2)
                report.append("%-8s %-16s rms %6.1f dB  crête %5.2f%n".format(mod.key, eff.name, db(rms), peak))
                // Le gate, les effets coupés par défaut ou les delays et réverbérations très discrets peuvent être faibles,
                // mais jamais muets.
                assertTrue("${mod.key}/${eff.name} : sortie quasi muette (${db(rms)} dB)", rms > 1e-3)
            }
        }
        println(report)
    }

    @Test
    fun gainSweepRaisesMeasuredSaturation() {
        val sim = AmpSim(sr)
        for (amp in listOf("Twin Reverb", "Plexi 45", "Slo 100", "Bass Mate")) {
            val bass = amp == "Bass Mate"
            val inp = TestSignals.plucks(sr, 12.0, if (bass) TestSignals.BASS_NOTES else TestSignals.GUITAR_NOTES, 0.7, 0.4)
            val drives = ArrayList<Double>()
            val notes = ArrayList<Int>()
            for (gain in listOf(10, 35, 60, 85)) {
                val p = preset("amp" to amp, "cab" to (if (bass) "BS410" else "M1960AX"))
                p.module("amp").values[0] = gain
                // Seuls l'ampli et le baffle comptent ici : la réverbération par défaut brouillerait la mesure.
                for (k in listOf("reverb", "eq", "gate")) p.module(k).enabled = false
                val out = sim.render(inp, p)
                val rep = ToneAnalyzer.analyze(out, sr, if (bass) Instrument.BASS else Instrument.GUITAR)
                println("%-12s gain %2d -> saturation %5.1f %% (%s) notes=%d rms=%.1f dB%n".format(amp, gain, rep.drive, rep.driveClass.label, rep.isolatedNotes, db(TestSignals.rms(out))))
                drives += rep.drive
                notes += rep.isolatedNotes
            }
            // À fort gain, les notes sont si compressées que l'analyseur n'y voit plus d'attaques : on ne compare
            // que les mesures faites sur des notes isolées, plus la classe atteinte au gain maximal.
            val reliable = drives.filterIndexed { i, _ -> notes[i] >= 6 }
            assertTrue("$amp: la saturation baisse avec le gain : $drives", reliable.zipWithNext().all { (a, b) -> b >= a - 8 })
            assertTrue("$amp: gain mini et maxi trop proches : $drives", drives.last() > drives.first() + 12)
        }
    }

    @Test
    fun digitalDelayEchoesAtTheDisplayedTime() {
        val sim = AmpSim(sr)
        val p = preset("delay" to "Digital Delay")
        for (k in listOf("amp", "cab", "gate")) p.module(k).enabled = false
        p.module("delay").values[1] = 50 // E.Level, Time, Feedback
        val kind = p.module("delay").effect.params[1].kind
        val wanted = com.studiotab.engine.plugpro.PlugProValues.delaySeconds(kind, p.module("delay").values[1])
        val click = FloatArray(sr * 2).also { it[1000] = 0.5f }
        val out = sim.render(click, p)
        val peakAt = (6000 until out.size).maxByOrNull { abs(out[it]) }!!
        assertEquals("écho à ${(peakAt - 1000) * 1000.0 / sr} ms, attendu ${wanted * 1000} ms", wanted, (peakAt - 1000).toDouble() / sr, 0.01)
    }

    @Test
    fun reverbTailGrowsWithDecay() {
        val sim = AmpSim(sr)
        fun tail(decay: Int): Double {
            val p = preset("reverb" to "Hall")
            for (k in listOf("amp", "cab", "gate")) p.module(k).enabled = false
            p.module("reverb").values[0] = 60
            p.module("reverb").values[1] = decay
            val rnd = java.util.Random(3)
            val click = FloatArray(sr * 4).also { for (i in 0 until 400) it[i] = (rnd.nextGaussian() * 0.2).toFloat() }
            val out = sim.render(click, p)
            return TestSignals.rms(out, sr * 1, sr * 2)
        }
        val short = tail(10)
        val long = tail(80)
        println("queue 1–2 s : decay 10 -> %.1f dB, decay 80 -> %.1f dB".format(db(short), db(long)))
        assertTrue("la queue de réverbération devrait être bien plus forte avec un grand decay", long > short * 3)
    }

    @Test
    fun reverbLevelKnobSetsWetToDryRatio() {
        val sim = AmpSim(sr)
        val dryRms = TestSignals.rms(guitar, sr)
        for (type in listOf("Room", "Hall", "Plate", "Spring", "Shimmer", "Damp")) {
            val line = StringBuilder("%-8s".format(type))
            for (level in listOf(25, 50, 100)) {
                val p = preset("reverb" to type)
                for (k in listOf("amp", "cab", "gate")) p.module(k).enabled = false
                p.module("reverb").values[0] = level
                val out = sim.render(guitar, p)
                val total = TestSignals.rms(out, sr)
                val wetPower = (total * total - dryRms * dryRms).coerceAtLeast(1e-12)
                line.append("  niveau %3d : réverb %+5.1f dB sous/sur le son sec".format(level, db(Math.sqrt(wetPower) / dryRms)))
            }
            println(line)
        }
    }

    @Test
    fun eqBoostsTheChosenBand() {
        val sim = AmpSim(sr)
        val p = PlugProPreset.defaults()
        for (k in listOf("amp", "cab", "gate")) p.module(k).enabled = false
        p.selectEffect("eq", p.module("eq").def.effects.indexOfFirst { it.name == "6-Band" })
        p.module("eq").enabled = true
        // 1,2 kHz est la 4e bande ; la valeur brute 100 vaut +15 dB (curseurs ±15 dB).
        p.module("eq").values[3] = 100
        fun gainAt(f: Double): Double {
            val x = FloatArray(sr) { (0.1 * kotlin.math.sin(2 * Math.PI * f * it / sr)).toFloat() }
            val y = sim.render(x, p)
            return db(TestSignals.rms(y, sr / 2) / TestSignals.rms(x, sr / 2))
        }
        val at1k = gainAt(1200.0)
        val at100 = gainAt(100.0)
        println("EQ : +%.1f dB à 1,2 kHz, %.1f dB à 100 Hz".format(at1k, at100))
        assertTrue("gain à 1,2 kHz : $at1k", at1k > 13.0 && at1k < 16.0)
        assertTrue("la bande 100 Hz ne devrait pas bouger : $at100", abs(at100) < 2.0)
    }

    @Test
    fun changingSettingsWhileRunningStaysClean() {
        val sim = AmpSim(sr)
        val rnd = java.util.Random(7)
        val p = PlugProPreset.defaults()
        val inBuf = guitar
        val l = FloatArray(128)
        val r = FloatArray(128)
        var i = 0
        var peak = 0f
        repeat(300) { step ->
            if (step % 10 == 0) {
                for (m in p.modules) {
                    m.enabled = rnd.nextBoolean() || m.def.key == "amp"
                    if (rnd.nextInt(3) == 0) p.selectEffect(m.def.key, rnd.nextInt(m.def.effects.size))
                    for (k in m.values.indices) if (rnd.nextBoolean()) m.values[k] = rnd.nextInt(101).coerceAtMost(com.studiotab.engine.plugpro.PlugProValues.max(m.effect.params[k]))
                }
                sim.setPreset(p)
            }
            val chunk = FloatArray(128) { inBuf[(i + it) % inBuf.size] }
            sim.process(chunk, l, r, 128)
            i += 128
            for (v in l) { assertTrue("valeur non finie", v.isFinite()); peak = maxOf(peak, abs(v)) }
        }
        assertTrue("crête $peak", peak < 1.01f)
    }

    @Test
    fun fullChainRunsMuchFasterThanRealTime() {
        val sim = AmpSim(sr)
        val p = preset(
            "gate" to "Noise Gate", "comp" to "Rose Comp", "efx" to "T Screamer", "amp" to "Slo 100", "cab" to "SLO412",
            "eq" to "6-Band", "mod" to "ST Chorus", "delay" to "Tape Echo", "reverb" to "Hall",
        )
        sim.setPreset(p)
        val inBuf = FloatArray(128) { (0.1 * kotlin.math.sin(it * 0.2)).toFloat() }
        val l = FloatArray(128)
        val r = FloatArray(128)
        repeat(2000) { sim.process(inBuf, l, r, 128) } // chauffe la JVM
        val blocks = 6000
        val t0 = System.nanoTime()
        repeat(blocks) { sim.process(inBuf, l, r, 128) }
        val ms = (System.nanoTime() - t0) / 1e6
        val perBlock = ms / blocks
        val budget = 128.0 / sr * 1000
        println("chaîne complète : %.3f ms par bloc de 128 (budget %.2f ms) -> %.1f fois le temps réel".format(perBlock, budget, budget / perBlock))
        assertTrue("trop lent : $perBlock ms pour un budget de $budget ms", perBlock < budget / 4)
    }
}

class PresetCodecTest {
    @Test
    fun roundTripKeepsEverything() {
        val p = PlugProPreset.defaults()
        p.selectEffect("amp", 20)
        p.module("amp").values[0] = 77
        p.module("delay").enabled = true
        p.master = 63
        p.order = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9)
        val back = com.studiotab.engine.plugpro.PresetCodec.decode(com.studiotab.engine.plugpro.PresetCodec.encode(p))!!
        assertEquals(63, back.master)
        assertEquals(p.order, back.order)
        for (m in p.modules) {
            val b = back.module(m.def.key)
            assertEquals(m.effectPos, b.effectPos)
            assertEquals(m.enabled, b.enabled)
            assertEquals(m.values.toList(), b.values.toList())
        }
    }

    @Test
    fun damagedTextIsRefused() {
        assertEquals(null, com.studiotab.engine.plugpro.PresetCodec.decode("n'importe quoi"))
        assertEquals(null, com.studiotab.engine.plugpro.PresetCodec.decode("50;1,2,3;amp:99:1:1,2"))
    }
}
