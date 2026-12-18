package com.studiotab.engine

import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Tablature texte (lisible partout, police à chasse fixe). Une case = une double-croche = 3 caractères. */
object AsciiTab {
    const val CELL = 3

    /** Une mesure sous forme de lignes (corde aiguë en haut), sans le « | » de début. */
    fun measureLines(score: TabScore, bar: Int): List<String> {
        val strings = score.tuning.strings
        val cells = Array(strings) { Array(TabScore.STEPS_PER_BAR) { "-".repeat(CELL) } }
        val from = bar * TabScore.STEPS_PER_BAR
        for (e in score.events) {
            if (e.step < from || e.step >= from + TabScore.STEPS_PER_BAR) continue
            for (n in e.notes) cells[n.string][e.step - from] = n.fret.toString().padEnd(CELL, '-')
        }
        return (strings - 1 downTo 0).map { s -> cells[s].joinToString("") }
    }

    fun render(score: TabScore, title: String, measuresPerRow: Int = 2): String {
        val names = score.tuning.stringNames()
        val labelWidth = names.maxOf { it.length }
        val sb = StringBuilder()
        sb.append(title).append('\n')
        sb.append(String.format(Locale.ROOT, "Tempo : %.1f BPM · 4/4 · Accordage : %s", score.bpm, score.tuning.label)).append('\n')
        sb.append("Transcription automatique : première version, à corriger à l'oreille.\n")
        sb.append("Chaque case = une double-croche (16 par mesure). Les chiffres sont les numéros de case.\n\n")
        val bars = score.barCount
        var bar = 0
        while (bar < bars) {
            val count = min(measuresPerRow, bars - bar)
            val perBar = (bar until bar + count).map { measureLines(score, it) }
            // Numéros de mesure au-dessus du début de chaque mesure.
            val header = StringBuilder(" ".repeat(labelWidth + 1))
            for (b in bar until bar + count) {
                val label = (b + 1).toString()
                header.append(label.padEnd(AsciiTab.CELL * TabScore.STEPS_PER_BAR + 1))
            }
            sb.append(header.toString().trimEnd()).append('\n')
            for (row in 0 until score.tuning.strings) {
                val name = names[score.tuning.strings - 1 - row]
                sb.append(name.padEnd(labelWidth)).append('|')
                for (m in perBar) sb.append(m[row]).append('|')
                sb.append('\n')
            }
            sb.append('\n')
            bar += count
        }
        return sb.toString()
    }
}

/** MusicXML (partition à une portée de tablature), lisible par MuseScore et TuxGuitar. */
object MusicXml {
    private val DURATIONS = listOf(
        // steps, type, dots
        Triple(16, "whole", 0), Triple(12, "half", 1), Triple(8, "half", 0), Triple(6, "quarter", 1),
        Triple(4, "quarter", 0), Triple(3, "eighth", 1), Triple(2, "eighth", 0), Triple(1, "16th", 0),
    )

    /** Découpe une durée en valeurs écrivables (à relier par des liaisons). */
    fun split(steps: Int): List<Int> {
        var left = steps
        val out = ArrayList<Int>()
        while (left > 0) {
            val d = DURATIONS.first { it.first <= left }.first
            out += d
            left -= d
        }
        return out
    }

    private class Segment(val event: PlannedEvent?, val start: Int, val length: Int, val tieStop: Boolean, val tieStart: Boolean)

    fun render(score: TabScore, title: String): String {
        val bars = score.barCount
        val perBar = Array(bars) { ArrayList<Segment>() }
        for (e in score.events) {
            var start = e.step
            var left = e.durationSteps
            var first = true
            while (left > 0) {
                val bar = start / TabScore.STEPS_PER_BAR
                if (bar >= bars) break
                val room = (bar + 1) * TabScore.STEPS_PER_BAR - start
                val len = min(left, room)
                perBar[bar] += Segment(e, start, len, tieStop = !first, tieStart = left > len)
                start += len
                left -= len
                first = false
            }
        }
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<!DOCTYPE score-partwise PUBLIC \"-//Recordare//DTD MusicXML 3.1 Partwise//EN\" \"http://www.musicxml.org/dtds/partwise.dtd\">\n")
        sb.append("<score-partwise version=\"3.1\">\n")
        sb.append("  <work><work-title>").append(escape(title)).append("</work-title></work>\n")
        sb.append("  <identification><encoding><software>Studio Tab</software></encoding></identification>\n")
        sb.append("  <part-list><score-part id=\"P1\"><part-name>").append(score.instrument.label).append("</part-name></score-part></part-list>\n")
        sb.append("  <part id=\"P1\">\n")
        for (bar in 0 until bars) {
            sb.append("    <measure number=\"").append(bar + 1).append("\">\n")
            if (bar == 0) {
                sb.append("      <attributes>\n")
                sb.append("        <divisions>4</divisions>\n")
                sb.append("        <key><fifths>0</fifths></key>\n")
                sb.append("        <time><beats>4</beats><beat-type>4</beat-type></time>\n")
                sb.append("        <clef><sign>TAB</sign><line>").append(score.tuning.strings).append("</line></clef>\n")
                sb.append("        <staff-details><staff-lines>").append(score.tuning.strings).append("</staff-lines>\n")
                score.tuning.open.forEachIndexed { i, midi ->
                    val (step, alter) = spell(midi)
                    sb.append("          <staff-tuning line=\"").append(i + 1).append("\"><tuning-step>").append(step).append("</tuning-step>")
                    if (alter != 0) sb.append("<tuning-alter>").append(alter).append("</tuning-alter>")
                    sb.append("<tuning-octave>").append(Math.floorDiv(midi, 12) - 1).append("</tuning-octave></staff-tuning>\n")
                }
                sb.append("        </staff-details>\n")
                sb.append("      </attributes>\n")
                sb.append("      <direction placement=\"above\"><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>")
                    .append(String.format(Locale.ROOT, "%.1f", score.bpm)).append("</per-minute></metronome></direction-type>")
                    .append("<sound tempo=\"").append(String.format(Locale.ROOT, "%.1f", score.bpm)).append("\"/></direction>\n")
            }
            val base = bar * TabScore.STEPS_PER_BAR
            var cursor = base
            for (seg in perBar[bar]) {
                if (seg.start > cursor) rests(sb, seg.start - cursor)
                notes(sb, score, seg)
                cursor = seg.start + seg.length
            }
            val end = base + TabScore.STEPS_PER_BAR
            if (cursor == base) {
                sb.append("      <note><rest measure=\"yes\"/><duration>16</duration><voice>1</voice></note>\n")
            } else if (cursor < end) {
                rests(sb, end - cursor)
            }
            if (bar == bars - 1) sb.append("      <barline location=\"right\"><bar-style>light-heavy</bar-style></barline>\n")
            sb.append("    </measure>\n")
        }
        sb.append("  </part>\n</score-partwise>\n")
        return sb.toString()
    }

    private fun rests(sb: StringBuilder, steps: Int) {
        for (d in split(steps)) {
            val (_, type, dots) = DURATIONS.first { it.first == d }
            sb.append("      <note><rest/><duration>").append(d).append("</duration><voice>1</voice><type>").append(type).append("</type>")
            repeat(dots) { sb.append("<dot/>") }
            sb.append("</note>\n")
        }
    }

    private fun notes(sb: StringBuilder, score: TabScore, seg: Segment) {
        val pieces = split(seg.length)
        pieces.forEachIndexed { index, d ->
            val (_, type, dots) = DURATIONS.first { it.first == d }
            val tieStop = if (index == 0) seg.tieStop else true
            val tieStart = if (index == pieces.size - 1) seg.tieStart else true
            // Accord : les cordes de la plus aiguë à la plus grave, la première note sans <chord/>.
            seg.event!!.notes.sortedByDescending { it.string }.forEachIndexed { k, n ->
                val (step, alter) = spell(n.midi)
                sb.append("      <note>")
                if (k > 0) sb.append("<chord/>")
                sb.append("<pitch><step>").append(step).append("</step>")
                if (alter != 0) sb.append("<alter>").append(alter).append("</alter>")
                sb.append("<octave>").append(Math.floorDiv(n.midi, 12) - 1).append("</octave></pitch>")
                sb.append("<duration>").append(d).append("</duration>")
                if (tieStop) sb.append("<tie type=\"stop\"/>")
                if (tieStart) sb.append("<tie type=\"start\"/>")
                sb.append("<voice>1</voice><type>").append(type).append("</type>")
                repeat(dots) { sb.append("<dot/>") }
                sb.append("<notations>")
                if (tieStop) sb.append("<tied type=\"stop\"/>")
                if (tieStart) sb.append("<tied type=\"start\"/>")
                // MusicXML numérote les cordes à partir de la plus aiguë (1).
                sb.append("<technical><string>").append(score.tuning.strings - n.string).append("</string><fret>")
                    .append(n.fret).append("</fret></technical></notations></note>\n")
            }
        }
    }

    private fun spell(midi: Int): Pair<String, Int> {
        val pc = Math.floorMod(midi, 12)
        return when (pc) {
            0 -> "C" to 0; 1 -> "C" to 1; 2 -> "D" to 0; 3 -> "D" to 1; 4 -> "E" to 0; 5 -> "F" to 0
            6 -> "F" to 1; 7 -> "G" to 0; 8 -> "G" to 1; 9 -> "A" to 0; 10 -> "A" to 1; else -> "B" to 0
        }
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

/** Fichier MIDI standard (format 1, 480 ticks par noire). */
object MidiFile {
    const val PPQ = 480
    private const val TICKS_PER_STEP = PPQ / 4

    class Track(val name: String, val channel: Int, val program: Int, val score: TabScore)

    fun write(tracks: List<Track>, bpm: Double): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("MThd".toByteArray())
        out.write(int32(6))
        out.write(int16(1))
        out.write(int16(tracks.size + 1))
        out.write(int16(PPQ))

        // Piste 0 : tempo et mesure.
        val meta = ByteArrayOutputStream()
        meta.write(vlq(0)); meta.write(byteArrayOf(0xFF.toByte(), 0x03, 5)); meta.write("Tempo".toByteArray())
        val micro = (60_000_000.0 / bpm).toInt()
        meta.write(vlq(0)); meta.write(byteArrayOf(0xFF.toByte(), 0x51, 3, (micro shr 16).toByte(), (micro shr 8).toByte(), micro.toByte()))
        meta.write(vlq(0)); meta.write(byteArrayOf(0xFF.toByte(), 0x58, 4, 4, 2, 24, 8))
        meta.write(vlq(0)); meta.write(byteArrayOf(0xFF.toByte(), 0x2F, 0))
        chunk(out, meta.toByteArray())

        // Les grilles de chaque instrument commencent à des mesures différentes : on les replace sur la même ligne de temps.
        val minOrigin = tracks.minOfOrNull { it.score.originSeconds } ?: 0.0
        for (t in tracks) {
            val lead = Math.round((t.score.originSeconds - minOrigin) * bpm / 60.0 * PPQ).toInt()
            chunk(out, trackBytes(t, lead))
        }
        return out.toByteArray()
    }

    private class Ev(val tick: Int, val order: Int, val bytes: ByteArray)

    private fun trackBytes(t: Track, lead: Int): ByteArray {
        val events = ArrayList<Ev>()
        val name = t.name.toByteArray(Charsets.UTF_8)
        events += Ev(0, 0, byteArrayOf(0xFF.toByte(), 0x03, name.size.toByte()) + name)
        events += Ev(0, 1, byteArrayOf((0xC0 or t.channel).toByte(), t.program.toByte()))
        for (e in t.score.events) {
            for (n in e.notes) {
                val start = lead + e.step * TICKS_PER_STEP
                val end = lead + max(e.step + 1, n.endStep) * TICKS_PER_STEP
                events += Ev(start, 3, byteArrayOf((0x90 or t.channel).toByte(), n.midi.toByte(), 90))
                events += Ev(end, 2, byteArrayOf((0x80 or t.channel).toByte(), n.midi.toByte(), 0))
            }
        }
        val sorted = events.sortedWith(compareBy({ it.tick }, { it.order }))
        val buf = ByteArrayOutputStream()
        var last = 0
        for (ev in sorted) {
            buf.write(vlq(ev.tick - last))
            buf.write(ev.bytes)
            last = ev.tick
        }
        buf.write(vlq(0)); buf.write(byteArrayOf(0xFF.toByte(), 0x2F, 0))
        return buf.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, body: ByteArray) {
        out.write("MTrk".toByteArray())
        out.write(int32(body.size))
        out.write(body)
    }

    private fun int32(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun int16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())

    fun vlq(value: Int): ByteArray {
        var v = value
        val bytes = ArrayList<Byte>()
        bytes += (v and 0x7F).toByte()
        v = v shr 7
        while (v > 0) {
            bytes += ((v and 0x7F) or 0x80).toByte()
            v = v shr 7
        }
        return bytes.reversed().toByteArray()
    }
}
