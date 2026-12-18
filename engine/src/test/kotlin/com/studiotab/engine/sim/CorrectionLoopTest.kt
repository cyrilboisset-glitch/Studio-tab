package com.studiotab.engine.sim

import com.studiotab.engine.analysis.CorrectionAdvisor
import com.studiotab.engine.analysis.Instrument
import com.studiotab.engine.analysis.PresetPlanner
import com.studiotab.engine.analysis.ToneAnalyzer
import com.studiotab.engine.plugpro.PlugProPreset
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Boucle de correction sur des sons fabriqués par le simulateur lui-même : la « piste d'origine » est le même jeu
 * passé dans un preset connu, et la « prise » est ce que donne le preset proposé. Ce n'est PAS la preuve que la boucle
 * marche sur un vrai morceau (autre jeu, autre mixage) : seulement que les corrections vont dans le bon sens.
 */
class CorrectionLoopTest {
    private val sr = 48000
    private val dry = TestSignals.plucks(sr, 40.0, TestSignals.GUITAR_NOTES, 0.7, 0.4)

    private fun target(amp: String, gain: Int, treble: Int, reverbLevel: Int?): PlugProPreset {
        val p = PlugProPreset.defaults()
        for (k in listOf("gate", "comp", "efx", "mod", "eq", "delay")) p.module(k).enabled = false
        p.selectEffect("amp", p.module("amp").def.effects.indexOfFirst { it.name == amp })
        p.module("amp").values[p.module("amp").effect.params.indexOfFirst { it.name == "Gain" }] = gain
        p.module("amp").values[p.module("amp").effect.params.indexOfFirst { it.name == "Treble" }] = treble
        p.selectEffect("cab", p.module("cab").def.effects.indexOfFirst { it.name == "M1960AX" })
        p.module("cab").enabled = true
        val rv = p.module("reverb")
        rv.enabled = reverbLevel != null
        if (reverbLevel != null) {
            p.selectEffect("reverb", rv.def.effects.indexOfFirst { it.name == "Hall" })
            rv.values[0] = reverbLevel
            rv.values[1] = 55
        }
        return p
    }

    private fun run(label: String, reference: PlugProPreset) {
        val sim = AmpSim(sr)
        val ref = ToneAnalyzer.analyze(sim.render(dry, reference), sr, Instrument.GUITAR)
        var preset = PresetPlanner.plan(ref).preset
        val distances = ArrayList<Double>()
        for (round in 0..4) {
            val take = ToneAnalyzer.analyze(sim.render(dry, preset), sr, Instrument.GUITAR)
            val c = CorrectionAdvisor.advise(ref, take, preset)
            distances += c.distance
            println("%s  tour %d : écart %.1f, saturation %.0f→%.0f %%, corrections : %s".format(label, round, c.distance, take.drive, ref.drive, c.items.joinToString(" ; ") { it.title + " " + it.detail }))
            if (c.closeEnough) break
            preset = c.preset
        }
        println("$label : écarts $distances")
        assertTrue("$label : la boucle n'a pas amélioré l'écart : $distances", distances.min() < distances.first() - 1.0 || distances.first() < 14.0)
        assertTrue("$label : l'écart a explosé : $distances", distances.last() < distances.first() * 1.3 + 3)
    }

    @Test fun crunchWithReverb() = run("Plexi crunch + réverb", target("Plexi 45", 40, 65, 45))
    @Test fun brightClean() = run("Twin clair brillant", target("Twin Reverb", 20, 80, null))
    @Test fun darkHighGain() = run("Slo saturé sombre", target("Slo 100", 60, 25, 30))
}
