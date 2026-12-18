package com.studiotab.engine.analysis

import com.studiotab.engine.plugpro.ModuleState
import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.plugpro.PlugProValues
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** Une mesure comparée : ce que donne le morceau, ce que donne votre prise, et ce que l'on en conclut. */
class ComparisonLine(val name: String, val reference: String, val take: String, val verdict: String)

class Correction(
    /** Preset corrigé (copie : le preset d'origine n'est pas modifié). */
    val preset: PlugProPreset,
    val items: List<PlanItem>,
    val comparison: List<ComparisonLine>,
    /** Écart global entre la prise et le morceau : 0 = identique pour ce que l'on mesure. */
    val distance: Double,
    /** Vrai si l'écart est déjà assez petit : inutile de corriger davantage. */
    val closeEnough: Boolean,
)

/**
 * Compare le son de la piste d'origine (analysée par [ToneAnalyzer]) à celui de votre prise (analysée de la même
 * façon) et propose des petites corrections du preset, par règles simples et bornées.
 *
 * Limite de fond : la prise n'est pas le même jeu que l'enregistrement d'origine. Seuls des écarts de timbre,
 * de saturation, de réverbération et de delay sont comparables, et seulement en gros.
 */
object CorrectionAdvisor {
    private const val DRIVE_DEAD_ZONE = 8.0
    private const val BAND_DEAD_ZONE = 2.0
    private const val KNOBS_PER_DB = 3.0
    private const val DAMPING = 0.7
    private const val CLOSE_ENOUGH = 14.0

    /** Écart global (0 = pareil) : saturation, timbre et présence d'effets. */
    fun distance(reference: ToneReport, take: ToneReport): Double {
        val drive = 0.5 * abs(reference.drive - take.drive)
        var bands = 0.0
        for (i in 0 until 4) bands += abs(reference.bands.dbRelMid[i] - take.bands.dbRelMid[i])
        bands = 1.5 * bands / 4
        val rv = if (reference.reverb.detected != take.reverb.detected && reference.reverb.confidence != Confidence.LOW) 8.0 else 0.0
        val dl = if (reference.delay.detected != take.delay.detected && reference.delay.confidence != Confidence.LOW) 8.0 else 0.0
        return drive + bands + rv + dl
    }

    fun advise(reference: ToneReport, take: ToneReport, current: PlugProPreset): Correction {
        val p = current.copy()
        val items = ArrayList<PlanItem>()
        val lines = ArrayList<ComparisonLine>()
        val dist = distance(reference, take)

        // ── Saturation
        val driveDiff = reference.drive - take.drive
        lines += ComparisonLine(
            "Saturation", "%.0f %% (${reference.driveClass.label})".format(reference.drive),
            "%.0f %% (${take.driveClass.label})".format(take.drive),
            if (abs(driveDiff) < DRIVE_DEAD_ZONE) "proche" else if (driveDiff > 0) "pas assez saturé" else "trop saturé",
        )
        val reliable = reference.driveConfidence != Confidence.LOW && take.driveConfidence != Confidence.LOW
        if (abs(driveDiff) >= DRIVE_DEAD_ZONE) {
            val fuzz = p.module("efx").let { it.enabled && it.effect.name == "Muff Fuzz" }
            val target = if (fuzz) p.module("efx") else p.module("amp")
            val name = if (fuzz) "Sustain" else "Gain"
            val i = target.effect.params.indexOfFirst { it.name == name }
            if (i >= 0) {
                val step = (driveDiff * 0.6 * (if (reliable) 1.0 else 0.5) * DAMPING).coerceIn(-20.0, 20.0).roundToInt()
                val old = target.values[i]
                target.values[i] = (old + step).coerceIn(0, 100)
                if (target.values[i] != old) {
                    items += PlanItem(
                        if (fuzz) "Fuzz : sustain" else "Ampli : gain", "$old → ${target.values[i]}",
                        "votre prise est ${if (driveDiff > 0) "moins" else "plus"} saturée que la piste d'origine " +
                            "(${take.drive.roundToInt()} % contre ${reference.drive.roundToInt()} %)" +
                            if (reliable) "" else " ; mesure peu sûre, correction réduite de moitié",
                    )
                }
            }
        }

        // ── Timbre : basses, aigus, présence. Les médiums servent de référence.
        val bandNames = reference.bands.names
        val knobFor = arrayOf("Bass", null, "Treble", "Presence")
        for (b in intArrayOf(0, 2, 3)) {
            val diff = reference.bands.dbRelMid[b] - take.bands.dbRelMid[b]
            lines += ComparisonLine(
                bandNames[b].replaceFirstChar { it.uppercase() },
                "%+.0f dB".format(reference.bands.dbRelMid[b]), "%+.0f dB".format(take.bands.dbRelMid[b]),
                if (abs(diff) < BAND_DEAD_ZONE) "proche" else if (diff > 0) "pas assez" else "trop",
            )
            if (abs(diff) < BAND_DEAD_ZONE) continue
            val amp = p.module("amp")
            var name = knobFor[b]!!
            var sign = 1.0
            // Certains amplis n'ont ni « Presence » ni « Treble » mais un « Cut » (coupure des aigus : sens inverse) ou « Tone ».
            if (amp.effect.params.none { it.name == name }) {
                when {
                    b >= 2 && amp.effect.params.any { it.name == "Tone" } -> name = "Tone"
                    b >= 2 && amp.effect.params.any { it.name == "Cut" } -> { name = "Cut"; sign = -1.0 }
                    else -> continue
                }
            }
            val i = amp.effect.params.indexOfFirst { it.name == name }
            val step = (sign * diff * KNOBS_PER_DB * DAMPING).coerceIn(-25.0, 25.0).roundToInt()
            val old = amp.values[i]
            amp.values[i] = (old + step).coerceIn(0, 100)
            if (amp.values[i] != old) {
                items += PlanItem(
                    "Ampli : ${name.lowercase()}", "$old → ${amp.values[i]}",
                    "${bandNames[b]} : ${"%+.0f".format(take.bands.dbRelMid[b])} dB chez vous, ${"%+.0f".format(reference.bands.dbRelMid[b])} dB dans le morceau",
                )
            }
        }

        // ── Réverbération
        val rr = reference.reverb
        val tr = take.reverb
        lines += ComparisonLine(
            "Réverbération", describe(rr.detected, rr.decaySeconds, rr.note), describe(tr.detected, tr.decaySeconds, tr.note),
            when {
                rr.detected && !tr.detected -> "manque"
                !rr.detected && tr.detected && rr.confidence != Confidence.LOW -> "en trop"
                rr.detected && tr.detected && abs(rr.decaySeconds!! - tr.decaySeconds!!) / rr.decaySeconds > 0.3 -> "durée différente"
                else -> "proche ou non mesurable"
            },
        )
        val rvMod = p.module("reverb")
        val lv = rvMod.effect.params.indexOfFirst { it.name == "Level" || it.name == "Mix" }
        val dc = rvMod.effect.params.indexOfFirst { it.name == "Decay" || it.name == "Depth" }
        if (lv >= 0) {
            if (rr.detected && !tr.detected) {
                val old = rvMod.values[lv]
                rvMod.enabled = true
                rvMod.values[lv] = maxOf(old, 25).let { (it + 15).coerceAtMost(90) }
                items += PlanItem("Réverbération", "niveau ${old} → ${rvMod.values[lv]}", "la piste d'origine a une queue de réverbération que votre prise n'a pas")
            } else if (!rr.detected && rr.confidence != Confidence.LOW && tr.detected && rvMod.enabled) {
                val old = rvMod.values[lv]
                rvMod.values[lv] = (old - 15).coerceAtLeast(0)
                items += PlanItem("Réverbération", "niveau $old → ${rvMod.values[lv]}", "la piste d'origine est plutôt sèche et votre prise a une réverbération audible")
            } else if (rr.detected && tr.detected && dc >= 0 && rr.decaySeconds != null && tr.decaySeconds != null) {
                val ratio = ln(rr.decaySeconds / tr.decaySeconds)
                if (abs(ratio) > 0.25) {
                    val old = rvMod.values[dc]
                    rvMod.values[dc] = (old + (ratio * 30 * DAMPING).coerceIn(-15.0, 15.0).roundToInt()).coerceIn(0, 100)
                    if (rvMod.values[dc] != old) items += PlanItem("Réverbération : durée", "$old → ${rvMod.values[dc]}", "queue de ${"%.1f".format(java.util.Locale.FRANCE, tr.decaySeconds)} s chez vous, ${"%.1f".format(java.util.Locale.FRANCE, rr.decaySeconds)} s dans le morceau")
                }
            }
        }

        // ── Delay
        val rd = reference.delay
        val td = take.delay
        lines += ComparisonLine(
            "Delay", describeDelay(rd), describeDelay(td),
            when {
                rd.detected && !td.detected -> "manque"
                !rd.detected && td.detected && rd.confidence != Confidence.LOW -> "en trop"
                rd.detected && td.detected && abs(rd.timeSeconds!! - td.timeSeconds!!) > 0.04 -> "temps différent"
                else -> "proche ou non mesurable"
            },
        )
        val dm = p.module("delay")
        val tIdx = dm.effect.params.indexOfFirst { it.name == "Time" }
        if (rd.detected && !td.detected && rd.timeSeconds != null && tIdx >= 0 && dm.effect.name == "Digital Delay") {
            dm.enabled = true
            dm.values[tIdx] = PlugProValues.delayWireFor(dm.effect.params[tIdx].kind, rd.timeSeconds)
            ensure(dm, "E.Level", 35); ensure(dm, "Feedback", 35)
            items += PlanItem("Delay", "allumé vers ${(rd.timeSeconds * 1000).roundToInt()} ms", "la piste d'origine a un écho répété que votre prise n'a pas")
        } else if (rd.detected && td.detected && rd.timeSeconds != null && tIdx >= 0 && abs(rd.timeSeconds - td.timeSeconds!!) > 0.04) {
            val old = dm.values[tIdx]
            dm.values[tIdx] = PlugProValues.delayWireFor(dm.effect.params[tIdx].kind, rd.timeSeconds)
            items += PlanItem("Delay : temps", "$old → ${dm.values[tIdx]}", "écho vers ${(td.timeSeconds * 1000).roundToInt()} ms chez vous, ${(rd.timeSeconds * 1000).roundToInt()} ms dans le morceau")
        } else if (!rd.detected && rd.confidence != Confidence.LOW && td.detected && dm.enabled) {
            dm.enabled = false
            items += PlanItem("Delay", "éteint", "la piste d'origine n'a pas d'écho net alors que votre prise en a un")
        }

        if (items.isEmpty()) {
            items += PlanItem(
                "Aucune correction",
                if (dist < CLOSE_ENOUGH) "le son est déjà proche" else "rien de simple à corriger",
                "les écarts restants ne se règlent pas avec les paramètres que l'appli sait ajuster (dont la modulation, non mesurée)",
            )
        }
        return Correction(p, items, lines, dist, dist < CLOSE_ENOUGH)
    }

    private fun ensure(m: ModuleState, name: String, min: Int) {
        val i = m.effect.params.indexOfFirst { it.name == name }
        if (i >= 0 && m.values[i] < min) m.values[i] = min
    }

    private fun describe(detected: Boolean, rt: Double?, note: String?) =
        if (detected && rt != null) "≈ ${"%.1f".format(java.util.Locale.FRANCE, rt)} s" else (note ?: "non détectée")

    private fun describeDelay(d: DelayEstimate) =
        if (d.detected && d.timeSeconds != null) "≈ ${(d.timeSeconds * 1000).roundToInt()} ms" else (d.note ?: "non détecté")
}
