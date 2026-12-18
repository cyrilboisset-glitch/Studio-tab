package com.studiotab.engine.analysis

import com.studiotab.engine.plugpro.ModuleState
import com.studiotab.engine.plugpro.PlugProCatalog
import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.plugpro.PlugProValues
import kotlin.math.roundToInt

/** Une ligne du résultat : ce qui est proposé, et pourquoi. */
class PlanItem(val title: String, val detail: String, val why: String)

class PlannedPreset(val preset: PlugProPreset, val items: List<PlanItem>)

/**
 * Transforme les mesures de [ToneAnalyzer] en preset du Plug Pro, par des règles simples et lisibles.
 *
 * Les choix d'amplis et les valeurs de référence du timbre sont des ESTIMATIONS faites sans pouvoir écouter le
 * résultat : ils sont à affiner d'après les retours d'oreille. Le résultat est un son proche, pas identique.
 */
object PresetPlanner {

    // Niveaux (dB par rapport aux médiums) d'un son « neutre » : au-dessus, le curseur correspondant monte.
    private val REF_GUITAR = doubleArrayOf(2.0, 0.0, -7.0, -17.0)
    private val REF_BASS = doubleArrayOf(8.0, 0.0, -10.0, -24.0)
    private const val EQ_SLOPE = 1.5 // points de curseur par dB d'écart

    fun plan(report: ToneReport): PlannedPreset {
        val inst = report.instrument
        val p = PlugProPreset.defaults()
        val items = ArrayList<PlanItem>()
        val ref = if (inst == Instrument.GUITAR) REF_GUITAR else REF_BASS
        val bandsDb = report.bands.dbRelMid

        // Le nombre de dB au-dessus d'un son neutre : > 0 = plus clair que la moyenne.
        val brightness = bandsDb[2] - ref[2]
        val bright = brightness > 3
        val dark = brightness < -3

        // Tout est éteint au départ : on n'allume que ce que l'on a des raisons de proposer.
        for (key in listOf("comp", "efx", "mod", "eq", "gate", "delay", "reverb")) p.module(key).enabled = false
        p.module("amp").enabled = true
        p.module("cab").enabled = true

        // ── Ampli (et pédale de fuzz pour une basse très saturée)
        val drive = report.drive
        val ampName: String
        val ampWhy: String
        var gain = (10 + 0.8 * drive).roundToInt()
        var fuzz = false
        if (inst == Instrument.GUITAR) {
            when (report.driveClass) {
                DriveClass.CLEAN -> {
                    ampName = if (bright) "Twin Reverb" else if (dark) "Jazz Clean" else "Deluxe Rvb"
                    ampWhy = "son clair (${report.driveClass.label}), timbre " + (if (bright) "brillant" else if (dark) "rond" else "neutre")
                }
                DriveClass.CRUNCH -> {
                    ampName = if (bright) "Plexi 45" else if (dark) "Class A30" else "Brit 800"
                    ampWhy = "son crunch, timbre " + (if (bright) "brillant" else if (dark) "rond" else "neutre")
                    gain = (15 + 0.75 * drive).roundToInt()
                }
                DriveClass.SATURATED -> {
                    ampName = if (drive >= 85) "Uber HiGain" else if (dark) "Dual Rect" else "Slo 100"
                    ampWhy = "son saturé (${drive.roundToInt()} %), " + (if (drive >= 85) "très forte saturation" else if (dark) "timbre rond" else "timbre mordant")
                    gain = (15 + 0.75 * drive).roundToInt()
                }
            }
        } else {
            when (report.driveClass) {
                DriveClass.CLEAN -> { ampName = "Bass Mate"; ampWhy = "basse claire"; gain = 30 }
                DriveClass.CRUNCH -> { ampName = "AGL"; ampWhy = "basse légèrement saturée"; gain = (20 + 0.6 * drive).roundToInt() }
                DriveClass.SATURATED -> {
                    ampName = "Bass Mate"
                    ampWhy = "basse très saturée : le plus proche est une pédale de fuzz devant un ampli de basse propre"
                    gain = 35
                    fuzz = true
                }
            }
        }
        gain = gain.coerceIn(0, 100)

        val amp = selectEffect(p, "amp", ampName)
        setParam(amp, "Gain", gain)
        val ampSummary = StringBuilder("$ampName, gain $gain")

        // ── Égalisation de l'ampli, d'après le timbre mesuré
        fun knob(i: Int) = (50 + EQ_SLOPE * (bandsDb[i] - ref[i])).roundToInt().coerceIn(10, 90)
        val bass = knob(0)
        val treble = knob(2)
        val presence = knob(3)
        if (setParam(amp, "Bass", bass)) ampSummary.append(", basses $bass")
        if (setParam(amp, "Treble", treble)) ampSummary.append(", aigus $treble")
        if (setParam(amp, "Presence", presence)) ampSummary.append(", présence $presence")
        if (setParam(amp, "Tone", treble)) ampSummary.append(", tonalité $treble")
        if (setParam(amp, "Cut", 100 - treble)) ampSummary.append(", coupure aigus ${100 - treble}")
        items += PlanItem("Ampli", ampSummary.toString(), ampWhy)
        items += PlanItem(
            "Égalisation",
            "basses ${gap(bandsDb[0] - ref[0])}, aigus ${gap(bandsDb[2] - ref[2])}, présence ${gap(bandsDb[3] - ref[3])}",
            "écart mesuré par rapport au timbre moyen d'une ${inst.label.lowercase()} ; centroïde ${report.centroidHz.roundToInt()} Hz",
        )

        // ── Pédale de fuzz (basse très saturée)
        if (fuzz) {
            val efx = selectEffect(p, "efx", "Muff Fuzz")
            efx.enabled = true
            setParam(efx, "Sustain", (40 + 0.5 * drive).roundToInt().coerceIn(0, 100))
            setParam(efx, "Volume", 45)
            setParam(efx, "Tone", (40 + 0.4 * (brightness + 10)).roundToInt().coerceIn(20, 80))
            items += PlanItem("Pédale", "Muff Fuzz, sustain ${efx.values[efx.effect.params.indexOfFirst { it.name == "Sustain" }]}", "la saturation mesurée est celle d'une fuzz")
        }

        // ── Baffle : celui associé à l'ampli choisi
        val cabModule = p.module("cab")
        val defaultCab = amp.effect.defaultCab
        val cabPos = cabModule.def.effects.indexOfFirst { it.index == defaultCab }.takeIf { it >= 0 }
            ?: cabModule.def.effects.indexOfFirst { it.name == if (inst == Instrument.GUITAR) "M1960AX" else "AMP_SV410" }
        p.selectEffect("cab", cabPos)
        items += PlanItem("Baffle / IR", cabModule.effect.name, "baffle associé à l'ampli ${amp.effect.name}")

        // ── Noise gate pour une guitare très saturée
        if (inst == Instrument.GUITAR && drive >= 60) {
            val gate = p.module("gate")
            gate.enabled = true
            setParam(gate, "Sensitivity", 40)
            items += PlanItem("Noise gate", "sensibilité 40", "un son très saturé produit du souffle entre les notes")
        }

        // ── Réverbération
        val rv = report.reverb
        val reverbM = p.module("reverb")
        if (rv.detected && rv.decaySeconds != null) {
            val rt = rv.decaySeconds
            val name = if (rt < 0.6) "Room" else if (rt < 1.4) "Plate" else "Hall"
            selectEffect(p, "reverb", name)
            reverbM.enabled = true
            val decayKnob = (rt / 4.0 * 100).roundToInt().coerceIn(10, 90)
            val levelKnob = (15 + (rv.tailDb!! + 40) * 1.8).roundToInt().coerceIn(10, 70)
            setParam(reverbM, "Decay", decayKnob)
            setParam(reverbM, "Level", levelKnob)
            items += PlanItem(
                "Réverbération", "$name, niveau $levelKnob, durée $decayKnob",
                "queue de son mesurée : environ ${"%.1f".format(java.util.Locale.FRANCE, rt)} s (confiance ${rv.confidence.label})",
            )
        } else {
            items += PlanItem("Réverbération", "éteinte", rv.note ?: "aucune queue de son mesurable : le signal paraît sec")
        }

        // ── Delay
        val dl = report.delay
        val delayM = p.module("delay")
        if (dl.detected && dl.timeSeconds != null) {
            selectEffect(p, "delay", "Digital Delay")
            delayM.enabled = true
            val timeIdx = delayM.effect.params.indexOfFirst { it.name == "Time" }
            val wire = PlugProValues.delayWireFor(delayM.effect.params[timeIdx].kind, dl.timeSeconds)
            delayM.values[timeIdx] = wire
            val level = (20 + dl.strength * 250).roundToInt().coerceIn(15, 65)
            setParam(delayM, "E.Level", level)
            setParam(delayM, "Feedback", 35)
            val ms = (PlugProValues.delaySeconds(delayM.effect.params[timeIdx].kind, wire) * 1000).roundToInt()
            items += PlanItem(
                "Delay", "Digital Delay, $ms ms, niveau $level",
                "écho répété mesuré vers ${(dl.timeSeconds * 1000).roundToInt()} ms (confiance ${dl.confidence.label}, à vérifier à l'oreille)",
            )
        } else {
            items += PlanItem("Delay", "éteint", dl.note ?: "aucun écho net mesuré")
        }

        items += PlanItem(
            "Modulation", "éteinte",
            "chorus, flanger et phaser ne sont pas détectés automatiquement : à ajouter à l'oreille dans l'éditeur",
        )
        return PlannedPreset(p, items)
    }

    /** Écart au timbre moyen, en dB signés : « +4 dB », « −3 dB », « 0 dB ». */
    private fun gap(deltaDb: Double): String {
        val v = deltaDb.roundToInt()
        return if (v > 0) "+$v dB" else if (v < 0) "−${-v} dB" else "0 dB"
    }

    private fun selectEffect(p: PlugProPreset, key: String, name: String): ModuleState {
        val m = p.module(key)
        val pos = m.def.effects.indexOfFirst { it.name == name }
        require(pos >= 0) { "Effet introuvable dans le catalogue : $name" }
        p.selectEffect(key, pos)
        return m
    }

    /** Règle le paramètre de ce nom s'il existe pour l'effet choisi. Retourne vrai si c'est fait. */
    private fun setParam(m: ModuleState, name: String, value: Int): Boolean {
        val i = m.effect.params.indexOfFirst { it.name == name }
        if (i < 0) return false
        m.values[i] = value.coerceIn(0, PlugProValues.max(m.effect.params[i]))
        return true
    }
}
