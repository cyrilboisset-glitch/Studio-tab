package com.studiotab.engine.gp

/**
 * Une mesure en texte à chasse fixe : une ligne par corde (corde 1, la plus aiguë, en haut).
 * [beatStart]/[beatEnd] : colonnes de chaque temps (fin exclue), pour le surligner.
 */
class MeasureText(val lines: List<String>, val beatStart: IntArray, val beatEnd: IntArray) {
    val width: Int get() = lines.firstOrNull()?.length ?: 0
}

object TabLayout {
    private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /** Nom de chaque corde à vide, la plus aiguë en premier (« E », « B », « G »…). */
    fun stringLabels(track: GpTrack): List<String> = track.tuning.map { NOTE_NAMES[((it % 12) + 12) % 12] }

    private fun token(n: GpNote): String = when {
        n.kind == NoteKind.DEAD -> "x"
        n.kind == NoteKind.TIE || n.ghost -> "(${n.fret})"
        else -> n.fret.toString()
    }

    /** Espace ajouté après un temps selon sa durée : plus une note est longue, plus elle prend de place. */
    private fun extra(ticks: Int, cap: Int): Int {
        val e = when {
            ticks >= 1920 -> 6
            ticks >= 960 -> 4
            ticks >= 480 -> 2
            ticks >= 240 -> 1
            else -> 0
        }
        return minOf(e, cap)
    }

    /**
     * @param maxWidth largeur visée en caractères ; on resserre les temps longs pour y tenir si possible
     */
    fun measure(track: GpTrack, measure: Int, maxWidth: Int): MeasureText {
        val beats = track.beats(measure)
        val strings = track.stringCount
        if (beats.isEmpty()) {
            return MeasureText(List(strings) { "-".repeat(8) }, IntArray(0), IntArray(0))
        }
        val tokens = beats.map { b -> b.notes.associate { it.string to token(it) } }
        val minWidth = tokens.map { t -> (t.values.maxOfOrNull { it.length } ?: 0) + 1 }
        var cap = 6
        fun widths(c: Int) = beats.indices.map { minWidth[it] + extra(beats[it].durationTicks, c) }
        while (cap > 0 && 1 + widths(cap).sum() > maxWidth) cap--
        val w = widths(cap)
        val starts = IntArray(beats.size)
        val ends = IntArray(beats.size)
        var x = 1
        for (i in beats.indices) { starts[i] = x; x += w[i]; ends[i] = x }
        val lines = (1..strings).map { s ->
            val sb = StringBuilder("-")
            for (i in beats.indices) {
                val t = tokens[i][s] ?: ""
                sb.append(t)
                repeat(w[i] - t.length) { sb.append('-') }
            }
            sb.toString()
        }
        return MeasureText(lines, starts, ends)
    }
}
