package com.studiotab.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Accordage : hauteurs MIDI des cordes à vide, de la plus grave à la plus aiguë. */
data class Tuning(val id: String, val label: String, val open: List<Int>) {
    val strings: Int get() = open.size
    val lowest: Int get() = open.first()

    /** Nom des cordes, de la plus grave à la plus aiguë. */
    fun stringNames(): List<String> {
        val names = open.map { PitchNames.pitchClass(it) }
        // Guitare : la corde aiguë en minuscule pour la distinguer du Mi grave.
        return if (names.size >= 5 && names.last() == names.first()) names.dropLast(1) + names.last().lowercase() else names
    }
}

enum class Instrument(val key: String, val label: String, val maxFret: Int, val monophonic: Boolean, val midiProgram: Int) {
    BASS("basse", "Basse", 24, true, 33),
    GUITAR("guitare", "Guitare", 22, false, 27),
}

object Tunings {
    val bass = listOf(
        Tuning("bass-std", "Standard (E A D G)", listOf(28, 33, 38, 43)),
        Tuning("bass-dropd", "Drop D (D A D G)", listOf(26, 33, 38, 43)),
        Tuning("bass-half", "Un demi-ton plus bas (Eb Ab Db Gb)", listOf(27, 32, 37, 42)),
        Tuning("bass-5", "5 cordes (B E A D G)", listOf(23, 28, 33, 38, 43)),
    )
    val guitar = listOf(
        Tuning("gtr-std", "Standard (E A D G B E)", listOf(40, 45, 50, 55, 59, 64)),
        Tuning("gtr-dropd", "Drop D (D A D G B E)", listOf(38, 45, 50, 55, 59, 64)),
        Tuning("gtr-half", "Un demi-ton plus bas (Eb Ab Db Gb Bb Eb)", listOf(39, 44, 49, 54, 58, 63)),
        Tuning("gtr-full", "Un ton plus bas (D G C F A D)", listOf(38, 43, 48, 53, 57, 62)),
        Tuning("gtr-dadgad", "DADGAD", listOf(38, 45, 50, 55, 57, 62)),
    )

    fun forInstrument(i: Instrument) = if (i == Instrument.BASS) bass else guitar
    fun find(i: Instrument, id: String?) = forInstrument(i).firstOrNull { it.id == id } ?: forInstrument(i).first()
}

object PitchNames {
    private val NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    fun pitchClass(midi: Int) = NAMES[Math.floorMod(midi, 12)]
    fun name(midi: Int) = pitchClass(midi) + (Math.floorDiv(midi, 12) - 1)
}

/** Notes jouées en même temps, calées sur la grille de doubles-croches. */
data class GridNote(val midi: Int, val endStep: Int, val amplitude: Float)
data class GridEvent(val step: Int, val notes: List<GridNote>)

data class Fingering(val midi: Int, val string: Int, val fret: Int, val endStep: Int)

/** [string] : 0 = corde la plus grave. [durationSteps] : durée de l'accord ou de la note, en doubles-croches. */
data class PlannedEvent(val step: Int, val durationSteps: Int, val notes: List<Fingering>, val adjusted: Boolean)

/** Résultat complet, prêt à être affiché ou exporté. */
class TabScore(
    val instrument: Instrument,
    val tuning: Tuning,
    val bpm: Double,
    /** Instant (en secondes) du début de la mesure 1. */
    val originSeconds: Double,
    val events: List<PlannedEvent>,
    val adjustedCount: Int,
) {
    val stepSeconds: Double get() = 60.0 / bpm / 4
    val barSeconds: Double get() = stepSeconds * STEPS_PER_BAR
    val barCount: Int
        get() = max(1, ((events.maxOfOrNull { it.step + it.durationSteps } ?: 0) + STEPS_PER_BAR - 1) / STEPS_PER_BAR)

    fun barStartSeconds(bar: Int) = originSeconds + bar * barSeconds

    /** Mesure (0 = première) et temps (0..15) correspondant à un instant. */
    fun stepAt(seconds: Double): Int = floor((seconds - originSeconds) / stepSeconds).toInt()

    companion object {
        const val STEPS_PER_BAR = 16
    }
}

/** Des notes détectées à la tablature : calage sur la grille, puis choix des cordes et des cases. */
object TabBuilder {
    fun build(notes: List<NoteEvent>, instrument: Instrument, tuning: Tuning, bpm: Double, downbeatSeconds: Double): TabScore {
        val (events, origin) = Quantizer.toGrid(notes, bpm, downbeatSeconds, instrument.monophonic)
        val plan = FretPlanner.plan(events, tuning, instrument.maxFret)
        return TabScore(instrument, tuning, bpm, origin, plan.events, plan.adjusted)
    }
}

object Quantizer {

    /**
     * Cale les notes sur la grille de doubles-croches du tempo donné.
     * @return (événements, instant du début de la mesure 1)
     */
    fun toGrid(notes: List<NoteEvent>, bpm: Double, downbeatSeconds: Double, monophonic: Boolean): Pair<List<GridEvent>, Double> {
        if (notes.isEmpty()) return emptyList<GridEvent>() to downbeatSeconds
        val stepSec = 60.0 / bpm / 4
        val barSec = stepSec * TabScore.STEPS_PER_BAR
        val first = notes.minOf { it.startSeconds }
        // La mesure 1 commence au « 1 » le plus proche, juste avant la première note.
        val origin = downbeatSeconds + barSec * floor((first - downbeatSeconds + stepSec / 2) / barSec)

        val byStep = java.util.TreeMap<Int, MutableList<GridNote>>()
        for (n in notes) {
            val start = max(0, Math.round((n.startSeconds - origin) / stepSec).toInt())
            val end = max(start + 1, Math.round((n.endSeconds - origin) / stepSec).toInt())
            byStep.getOrPut(start) { mutableListOf() } += GridNote(n.midi, end, n.amplitude)
        }
        val steps = byStep.keys.toList()
        val events = steps.mapIndexed { i, s ->
            val nextStep = steps.getOrNull(i + 1)
            val grouped = byStep.getValue(s).groupBy { it.midi }.map { (_, g) -> g.maxBy { it.amplitude } }
            val clipped = if (monophonic && nextStep != null) grouped.map { it.copy(endStep = min(it.endStep, nextStep)) } else grouped
            GridEvent(s, clipped.sortedBy { it.midi })
        }
        // Monophonique : une seule note par événement (la plus forte).
        val finalEvents = if (monophonic) events.map { e -> e.copy(notes = listOf(e.notes.maxBy { it.amplitude })) } else events
        return finalEvents to origin
    }
}

/**
 * Choix de la corde et de la case. Programmation dynamique (Viterbi) sur la suite des événements : chaque événement a
 * quelques positions possibles ; on minimise le déplacement de la main, les écarts excessifs dans un accord et la hauteur.
 */
object FretPlanner {
    private const val MAX_CHORD_SPAN = 4
    private const val MAX_CANDIDATES = 30

    private class Candidate(val fingerings: List<Fingering>, val intrinsic: Double, val hand: Double?, val avgString: Double)

    fun plan(events: List<GridEvent>, tuning: Tuning, maxFret: Int): TabScorePlan {
        val prepared = events.map { prepare(it, tuning, maxFret) }
        val candidates = prepared.map { (event, _) -> candidatesFor(event, tuning, maxFret) }

        val n = prepared.size
        if (n == 0) return TabScorePlan(emptyList(), 0)
        val cost = Array(n) { DoubleArray(candidates[it].size) }
        val back = Array(n) { IntArray(candidates[it].size) { -1 } }
        for (c in candidates[0].indices) cost[0][c] = candidates[0][c].intrinsic
        for (i in 1 until n) {
            val gap = prepared[i].first.step - prepared[i - 1].first.step
            val relax = if (gap >= 8) 0.4 else 1.0 // après un silence d'une demi-mesure, la main a le temps de se déplacer
            for (c in candidates[i].indices) {
                var best = Double.MAX_VALUE
                var arg = 0
                for (p in candidates[i - 1].indices) {
                    val v = cost[i - 1][p] + transition(candidates[i - 1][p], candidates[i][c], relax)
                    if (v < best) { best = v; arg = p }
                }
                cost[i][c] = best + candidates[i][c].intrinsic
                back[i][c] = arg
            }
        }
        var cur = cost[n - 1].indices.minByOrNull { cost[n - 1][it] } ?: 0
        val chosen = arrayOfNulls<Candidate>(n)
        for (i in n - 1 downTo 0) {
            chosen[i] = candidates[i][cur]
            cur = back[i][cur].coerceAtLeast(0)
        }
        var adjusted = 0
        val planned = prepared.mapIndexed { i, (event, wasAdjusted) ->
            if (wasAdjusted) adjusted++
            val fingerings = chosen[i]!!.fingerings.sortedBy { it.string }
            val end = fingerings.maxOf { it.endStep }
            val nextStep = prepared.getOrNull(i + 1)?.first?.step
            val last = if (nextStep != null) min(end, nextStep) else end
            PlannedEvent(event.step, max(1, last - event.step), fingerings, wasAdjusted)
        }
        return TabScorePlan(planned, adjusted)
    }

    class TabScorePlan(val events: List<PlannedEvent>, val adjusted: Int)

    /** Ramène les notes dans la tessiture de l'instrument (par octaves) ; supprime les doublons créés. */
    private fun prepare(e: GridEvent, tuning: Tuning, maxFret: Int): Pair<GridEvent, Boolean> {
        val lo = tuning.lowest
        val hi = tuning.open.max() + maxFret
        var adjusted = false
        val notes = e.notes.map { n ->
            var m = n.midi
            while (m < lo) { m += 12; adjusted = true }
            while (m > hi) { m -= 12; adjusted = true }
            n.copy(midi = m)
        }.groupBy { it.midi }.map { (_, g) -> g.maxBy { it.amplitude } }
        return e.copy(notes = notes) to adjusted
    }

    private fun candidatesFor(e: GridEvent, tuning: Tuning, maxFret: Int): List<Candidate> {
        var notes = e.notes.sortedByDescending { it.midi }
        while (true) {
            val found = assignments(notes, tuning, maxFret)
            if (found.isNotEmpty() || notes.size <= 1) {
                if (found.isNotEmpty()) return found.sortedBy { it.intrinsic }.take(MAX_CANDIDATES)
                break
            }
            // Accord injouable : on retire la note la plus faible et on recommence.
            val drop = notes.minBy { it.amplitude }
            notes = notes.filter { it !== drop }
        }
        // Dernier recours : note seule sur n'importe quelle corde jouable.
        val n = notes.first()
        val any = tuning.open.indices.mapNotNull { s ->
            val fret = n.midi - tuning.open[s]
            if (fret in 0..maxFret) candidate(listOf(Fingering(n.midi, s, fret, n.endStep))) else null
        }
        return any.ifEmpty { listOf(candidate(listOf(Fingering(n.midi, 0, max(0, n.midi - tuning.open[0]), n.endStep)))) }
    }

    private fun assignments(notes: List<GridNote>, tuning: Tuning, maxFret: Int): List<Candidate> {
        val result = ArrayList<Candidate>()
        val used = BooleanArray(tuning.strings)
        val chosen = ArrayList<Fingering>()

        fun rec(i: Int) {
            if (result.size > 4000) return
            if (i == notes.size) {
                result += candidate(chosen.toList())
                return
            }
            val note = notes[i]
            for (s in 0 until tuning.strings) {
                if (used[s]) continue
                val fret = note.midi - tuning.open[s]
                if (fret < 0 || fret > maxFret) continue
                chosen += Fingering(note.midi, s, fret, note.endStep)
                if (span(chosen) <= MAX_CHORD_SPAN) {
                    used[s] = true
                    rec(i + 1)
                    used[s] = false
                }
                chosen.removeAt(chosen.size - 1)
            }
        }
        rec(0)
        return result
    }

    private fun span(f: List<Fingering>): Int {
        val fretted = f.filter { it.fret > 0 }.map { it.fret }
        return if (fretted.size < 2) 0 else fretted.max() - fretted.min()
    }

    private fun candidate(f: List<Fingering>): Candidate {
        val fretted = f.filter { it.fret > 0 }
        val hand = if (fretted.isEmpty()) null else fretted.map { it.fret }.average()
        val mean = f.map { it.fret }.average()
        val intrinsic = 0.12 * mean + 0.5 * span(f)
        return Candidate(f, intrinsic, hand, f.map { it.string }.average())
    }

    private fun transition(a: Candidate, b: Candidate, relax: Double): Double {
        val move = if (a.hand != null && b.hand != null) abs(a.hand - b.hand) else 0.5
        return relax * move + 0.15 * abs(a.avgString - b.avgString)
    }
}
