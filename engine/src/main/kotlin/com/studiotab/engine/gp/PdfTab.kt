package com.studiotab.engine.gp

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Conversion d'un PDF de tablature (à texte sélectionnable) en partition Guitar Pro.
 *
 * Ce fichier ne dépend ni d'Android ni d'une bibliothèque PDF : il reçoit ce qu'une bibliothèque PDF a lu
 * (caractères positionnés et traits) et rend un [GpSong]. Tout est testable sur ordinateur.
 *
 * Repères : x vers la droite, y vers le BAS, en points PDF, pour chaque page.
 */
class PdfGlyph(
    /** Bord gauche. */
    val x: Float,
    /** Centre vertical du dessin du caractère (pas la ligne de base). */
    val cy: Float,
    /** Largeur d'avance. */
    val width: Float,
    /** Corps du texte. */
    val size: Float,
    /** Le plus souvent un seul caractère. */
    val text: String,
) {
    val right: Float get() = x + width
    val cx: Float get() = x + width / 2
}

class PdfSegment(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

class PdfPageContent(val glyphs: List<PdfGlyph>, val segments: List<PdfSegment>)

class PdfTabOptions(
    /** Signature par défaut, si le PDF n'en affiche pas une lisible. */
    val numerator: Int = 4,
    val denominator: Int = 4,
    /** Tempo par défaut, si le PDF n'en indique pas un. */
    val tempo: Int = 100,
    val title: String = "",
    val artist: String = "",
    /** Utiliser la signature demandée même si le PDF en affiche une (le PDF a pu être mal lu). */
    val forceSignature: Boolean = false,
    /** Idem pour le tempo. */
    val forceTempo: Boolean = false,
)

class PdfTabReport(
    val measures: Int,
    val notes: Int,
    val tracks: List<String>,
    val signature: String,
    val signatureFromPdf: Boolean,
    val tempo: Int,
    val tempoFromPdf: Boolean,
    /** Notes écartées (deux notes sur la même corde au même instant, case hors limites). */
    val dropped: Int,
    /** Avertissements affichables tels quels. */
    val warnings: List<String>,
)

sealed class PdfTabOutcome {
    class Ok(val song: GpSong, val report: PdfTabReport) : PdfTabOutcome()
    /** Rien de lisible : le message est affichable tel quel. */
    class Failed(val reason: String) : PdfTabOutcome()
}

object PdfTab {
    private const val GRID = GP_QUARTER_TICKS / 4 // la double-croche

    private val GUITAR = listOf(64, 59, 55, 50, 45, 40)
    private val TUNINGS = mapOf(
        4 to listOf(43, 38, 33, 28),
        5 to listOf(43, 38, 33, 28, 23),
        6 to GUITAR,
        7 to GUITAR + 35,
    )

    fun convert(pages: List<PdfPageContent>, options: PdfTabOptions = PdfTabOptions()): PdfTabOutcome {
        val warnings = ArrayList<String>()
        if (pages.all { it.glyphs.isEmpty() }) {
            return PdfTabOutcome.Failed(
                "Ce PDF ne contient aucun texte lisible : c'est probablement un scan ou une photo. " +
                    "Seuls les PDF exportés par un logiciel (Guitar Pro, MuseScore, TuxGuitar, un site de tablatures) sont pris en charge."
            )
        }

        val staves = ArrayList<RawStaff>()
        for ((pi, page) in pages.withIndex()) {
            staves += findEngraved(pi, page)
            staves += findAscii(pi, page)
        }
        if (staves.isEmpty()) {
            return PdfTabOutcome.Failed(
                "Aucune tablature reconnue dans ce PDF. Il faut des lignes de tablature (portée de 4 à 7 lignes avec des numéros de cases, " +
                    "ou des lignes « e|--0--2--| » en texte)."
            )
        }

        // Signature et tempo : lus dans le PDF s'ils y sont, sinon ceux demandés.
        val sigFromPdf = if (options.forceSignature) null else staves.firstNotNullOfOrNull { it.signature }
        val num = sigFromPdf?.first ?: options.numerator
        val den = sigFromPdf?.second ?: options.denominator
        val tempoFromPdf = if (options.forceTempo) null else pages.firstNotNullOfOrNull { findTempo(it) }
        val tempo = tempoFromPdf ?: options.tempo
        val measureTicks = num * 4 * GP_QUARTER_TICKS / den

        assignTracks(staves)
        var dropped = 0
        var noteCount = 0
        // Guitare avant basse : plus de cordes d'abord, puis l'ordre dans le système.
        val trackKeys = staves.map { it.trackKey }.distinct().sortedWith(compareBy({ -it.first }, { it.second }))
        val perTrack = LinkedHashMap<Pair<Int, Int>, MutableList<List<GpBeat>>>()
        for (key in trackKeys) perTrack[key] = ArrayList()
        for (staff in staves) {
            val list = perTrack.getValue(staff.trackKey)
            for (m in staff.measures) {
                val built = buildMeasure(m, measureTicks, staff.strings)
                dropped += built.dropped
                noteCount += built.beats.sumOf { it.notes.size }
                list += built.beats
            }
        }
        val measureCount = perTrack.values.maxOf { it.size }
        if (noteCount == 0) {
            return PdfTabOutcome.Failed("Des lignes de tablature ont été trouvées, mais aucune note n'a pu être lue dedans.")
        }
        val rest = listOf(GpBeat(0, measureTicks, emptyList(), null))
        val tracks = ArrayList<GpTrack>()
        val names = ArrayList<String>()
        val guitarCount = trackKeys.count { it.first >= 6 }
        var guitarIndex = 0
        var bassIndex = 0
        for ((key, measures) in perTrack) {
            val strings = key.first
            val bass = strings < 6
            val name = if (bass) {
                bassIndex++
                if (trackKeys.count { it.first < 6 } > 1) "Basse $bassIndex" else "Basse"
            } else {
                guitarIndex++
                if (guitarCount > 1) "Guitare $guitarIndex" else "Guitare"
            }
            names += "$name ($strings cordes)"
            val padded = measures + List(measureCount - measures.size) { rest }
            if (measures.size < measureCount) {
                warnings += "« $name » a moins de mesures que les autres pistes : ${measureCount - measures.size} mesure(s) vide(s) ajoutée(s) à la fin."
            }
            tracks += GpTrack(name, TUNINGS.getValue(strings), false, listOf(padded))
        }
        val headers = (0 until measureCount).map { GpMeasureHeader(it + 1, num, den, false, 0, 0, null) }
        val song = GpSong(options.title, options.artist, "", tempo, headers, tracks, "5.10")

        if (sigFromPdf == null && !options.forceSignature) warnings += "La signature n'a pas pu être lue dans le PDF : $num/$den a été utilisée. Si c'est faux, relancez la conversion avec la bonne signature."
        if (tempoFromPdf == null && !options.forceTempo) warnings += "Le tempo n'a pas pu être lu dans le PDF : $tempo BPM a été utilisé."
        if (dropped > 0) warnings += "$dropped note(s) n'ont pas pu être placées (deux notes sur la même corde au même instant, ou case impossible)."
        if (staves.any { it.noBarlines }) warnings += "Certaines portées n'ont pas de barres de mesure lisibles : elles sont lues comme une seule mesure."

        return PdfTabOutcome.Ok(
            song,
            PdfTabReport(measureCount, noteCount, names, "$num/$den", sigFromPdf != null, tempo, tempoFromPdf != null, dropped, warnings),
        )
    }

    // ------------------------------------------------------------------------------------------------------------
    // Structures intermédiaires

    /** Une note brute : position horizontale, corde (0 = la plus aiguë), case. */
    private class RawNote(val x: Float, val string: Int, val fret: Int, val dead: Boolean)

    /** Une mesure brute : bornes horizontales, et le décalage avant le premier temps (déterminé plus tard). */
    private class RawMeasure(var left: Float, val right: Float, val notes: List<RawNote>, var pad: Float, val columnTolerance: Float) {
        /** Tablature en texte : durée d'un caractère, en ticks (null pour une portée gravée, mise à l'échelle de la mesure). */
        var charTicks: Int? = null
    }

    private class RawStaff(
        val page: Int,
        val top: Float,
        val strings: Int,
        val measures: List<RawMeasure>,
        val signature: Pair<Int, Int>?,
        val noBarlines: Boolean,
        /** Pour l'ASCII, une colonne = un caractère : le décalage avant le premier temps est connu. */
        val ascii: Boolean,
    ) {
        var trackKey: Pair<Int, Int> = strings to 0
    }

    // ------------------------------------------------------------------------------------------------------------
    // Pistes : plusieurs portées d'un même système (guitare 1 / guitare 2 / basse) deviennent des pistes séparées

    private fun assignTracks(staves: List<RawStaff>) {
        val engraved = staves.filter { !it.ascii }
        // Écarts verticaux entre portées voisines d'une même page : deux familles (même système / système suivant) ?
        val gaps = ArrayList<Float>()
        for (p in engraved.groupBy { it.page }.values) {
            val sorted = p.sortedBy { it.top }
            for (i in 1 until sorted.size) gaps += sorted[i].top - sorted[i - 1].top
        }
        // Sans deux familles d'écarts nettes : une seule portée par système.
        var threshold = -1f
        if (gaps.size >= 3) {
            val s = gaps.sorted()
            var bestRatio = 1f
            var bestAt = -1
            for (i in 1 until s.size) {
                val r = s[i] / max(s[i - 1], 0.01f)
                if (r > bestRatio) { bestRatio = r; bestAt = i }
            }
            if (bestRatio >= 1.6f && bestAt > 0) threshold = (s[bestAt] + s[bestAt - 1]) / 2
        }
        for (p in engraved.groupBy { it.page }.values) {
            val sorted = p.sortedBy { it.top }
            var slot = 0
            for ((i, st) in sorted.withIndex()) {
                if (i > 0 && st.top - sorted[i - 1].top <= threshold) slot++ else slot = 0
                st.trackKey = st.strings to slot
            }
        }
        // ASCII : un seul « slot » par nombre de cordes.
        for (st in staves.filter { it.ascii }) st.trackKey = st.strings to 0
    }

    // ------------------------------------------------------------------------------------------------------------
    // Tempo

    private fun findTempo(page: PdfPageContent): Int? {
        for (line in textLines(page.glyphs)) {
            val m = Regex("""[=＝]\s*(\d{2,3})\b""").find(line.text) ?: continue
            val v = m.groupValues[1].toInt()
            if (v in 30..300) return v
        }
        return null
    }

    // ------------------------------------------------------------------------------------------------------------
    // Texte

    private class TextLine(val cy: Float, val size: Float, val glyphs: List<PdfGlyph>) {
        val text: String get() = buildString {
            var prev: PdfGlyph? = null
            for (g in glyphs) {
                if (prev != null && g.x - prev.right > 0.3f * g.size) append(' ')
                append(g.text)
                prev = g
            }
        }
    }

    private fun textLines(glyphs: List<PdfGlyph>): List<TextLine> {
        val sorted = glyphs.sortedBy { it.cy }
        val out = ArrayList<MutableList<PdfGlyph>>()
        for (g in sorted) {
            val last = out.lastOrNull()
            if (last != null && abs(last.first().cy - g.cy) <= 0.35f * max(g.size, 1f)) last += g else out += mutableListOf(g)
        }
        return out.map { l ->
            val s = l.sortedBy { it.x }
            TextLine(s.map { it.cy }.average().toFloat(), s.map { it.size }.average().toFloat(), s)
        }
    }

    /** Un caractère par glyphe : un texte « 12 » est coupé en « 1 » et « 2 ». */
    private fun expand(glyphs: List<PdfGlyph>): List<PdfGlyph> = glyphs.flatMap { g ->
        if (g.text.length <= 1) listOf(g) else {
            val w = g.width / g.text.length
            g.text.mapIndexed { i, c -> PdfGlyph(g.x + i * w, g.cy, w, g.size, c.toString()) }
        }
    }

    private fun isDigit(g: PdfGlyph) = g.text.length == 1 && g.text[0] in '0'..'9'
    private fun isDead(g: PdfGlyph) = g.text == "x" || g.text == "X" || g.text == "×"

    // ------------------------------------------------------------------------------------------------------------
    // Portées gravées (logiciel de notation : lignes dessinées + numéros posés dessus)

    private class Span(val y: Float, var left: Float, var right: Float)

    private fun findEngraved(pageIndex: Int, page: PdfPageContent): List<RawStaff> {
        val glyphs = expand(page.glyphs)
        if (glyphs.none { isDigit(it) }) return emptyList()
        val horizontals = page.segments.filter { abs(it.y1 - it.y2) < 0.6f && abs(it.x1 - it.x2) > 40f }
        if (horizontals.size < 4) return emptyList()

        // Fusion des traits horizontaux à la même hauteur.
        val spans = ArrayList<Span>()
        for (s in horizontals.sortedWith(compareBy({ (it.y1 + it.y2) / 2 }, { min(it.x1, it.x2) }))) {
            val y = (s.y1 + s.y2) / 2
            val l = min(s.x1, s.x2)
            val r = max(s.x1, s.x2)
            val last = spans.lastOrNull()
            if (last != null && abs(last.y - y) <= 0.4f && l <= last.right + 2f) last.right = max(last.right, r)
            else spans += Span(y, l, r)
        }

        // Portées : suites de lignes équidistantes, de même étendue horizontale.
        val runs = ArrayList<List<Span>>()
        var i = 0
        while (i < spans.size) {
            var j = i
            val run = arrayListOf(spans[i])
            var gap = -1f
            while (j + 1 < spans.size) {
                val nxt = spans[j + 1]
                val cur = spans[j]
                val d = nxt.y - cur.y
                val sameExtent = abs(nxt.left - run[0].left) <= 4f && abs(nxt.right - run[0].right) <= 4f
                val okGap = d >= 3f && (gap < 0 || abs(d - gap) <= 0.15f * gap)
                if (!sameExtent || !okGap) break
                if (gap < 0) gap = d
                run += nxt
                j++
            }
            if (run.size >= 4) { runs += run; i = j + 1 } else i++
        }

        val staves = ArrayList<RawStaff>()
        for (run in runs) {
            if (run.size > 7) continue
            val spacing = (run.last().y - run.first().y) / (run.size - 1)
            val top = run.first().y
            val bottom = run.last().y
            val left = run.minOf { it.left }
            val right = run.maxOf { it.right }
            val onStaff = glyphs.filter { it.cx in left..right && it.cy in (top - 0.6f * spacing)..(bottom + 0.6f * spacing) }
            val digits = onStaff.filter { isDigit(it) }
            if (digits.isEmpty()) continue
            // Des numéros de tablature sont centrés sur les lignes ; des doigtés de portée ordinaire ne le sont pas.
            fun offLine(g: PdfGlyph): Float {
                val k = ((g.cy - top) / spacing).roundToInt().coerceIn(0, run.size - 1)
                return abs(g.cy - (top + k * spacing)) / spacing
            }
            if (digits.count { offLine(it) <= 0.3f } < 0.7f * digits.size) continue

            val medianSize = digits.map { it.size }.sorted()[digits.size / 2]
            val big = digits.filter { it.size > 1.45f * medianSize }
            val signature = readSignature(big)
            val fretGlyphs = onStaff.filter { it !in big && (isDigit(it) || isDead(it)) && offLine(it) <= 0.3f }

            // Barres de mesure : traits verticaux qui couvrent la portée.
            val bars = ArrayList<Float>()
            for (s in page.segments) {
                if (abs(s.x1 - s.x2) > 0.8f) continue
                val y1 = min(s.y1, s.y2)
                val y2 = max(s.y1, s.y2)
                if (y1 <= top + 0.5f * spacing && y2 >= bottom - 0.5f * spacing && y1 >= top - 8 * spacing && y2 <= bottom + 8 * spacing) {
                    val x = (s.x1 + s.x2) / 2
                    if (x >= left - 1f && x <= right + 1f) bars += x
                }
            }
            val boundaries = clusterX(bars + left + right, 1.2f * spacing)

            // Zone de la clef (« T A B », signature) : la première mesure ne commence qu'après.
            val clefRight = onStaff.filter { it.text in listOf("T", "A", "B") || it in big }
                .filter { it.cx < left + 12 * spacing }
                .maxOfOrNull { it.right }

            val measures = ArrayList<RawMeasure>()
            for (k in 0 until boundaries.size - 1) {
                var l = boundaries[k]
                val r = boundaries[k + 1]
                if (r - l < 1.5f * spacing) continue
                if (k == 0 && clefRight != null && clefRight > l) l = min(clefRight, r - spacing)
                val notes = ArrayList<RawNote>()
                val inside = fretGlyphs.filter { it.cx in l..r }.sortedBy { it.x }
                // Chiffres collés : « 1 » puis « 2 » forment la case 12.
                val used = HashSet<PdfGlyph>()
                for (g in inside) {
                    if (g in used) continue
                    val string = ((g.cy - top) / spacing).roundToInt().coerceIn(0, run.size - 1)
                    if (isDead(g)) { notes += RawNote(g.cx, string, 0, true); used += g; continue }
                    var text = g.text
                    var xRight = g.right
                    used += g
                    while (true) {
                        val nxt = inside.firstOrNull {
                            it !in used && isDigit(it) && ((it.cy - top) / spacing).roundToInt().coerceIn(0, run.size - 1) == string &&
                                it.x - xRight in (-0.2f * g.size)..(0.25f * g.size)
                        } ?: break
                        text += nxt.text; xRight = nxt.right; used += nxt
                    }
                    val fret = text.toIntOrNull() ?: continue
                    notes += RawNote((g.x + xRight) / 2, string, fret, false)
                }
                measures += RawMeasure(l, r, notes, 0f, max(0.5f, (r - l) / 64f))
            }
            if (measures.isEmpty()) continue
            // Le décalage entre la barre et le premier temps est celui des mesures qui commencent sur le 1er temps :
            // on le prend petit parmi les mesures qui ont des notes (premier quartile).
            val offsets = measures.filter { it.notes.isNotEmpty() }.map { m -> m.notes.minOf { it.x } - m.left }.sorted()
            val pad = if (offsets.isEmpty()) 0f else offsets[offsets.size / 4]
            for (m in measures) m.pad = pad
            staves += RawStaff(pageIndex, top, run.size, measures, signature, boundaries.size <= 2, false)
        }
        return staves
    }

    private fun clusterX(xs: List<Float>, tolerance: Float): List<Float> {
        val sorted = xs.sorted()
        val out = ArrayList<Float>()
        var group = ArrayList<Float>()
        for (x in sorted) {
            if (group.isNotEmpty() && x - group.last() > tolerance) { out += group.average().toFloat(); group = ArrayList() }
            group += x
        }
        if (group.isNotEmpty()) out += group.average().toFloat()
        return out
    }

    /** Deux chiffres (ou groupes) de grande taille, l'un au-dessus de l'autre : « 6 » sur « 8 ». */
    private fun readSignature(big: List<PdfGlyph>): Pair<Int, Int>? {
        if (big.size < 2) return null
        val ys = big.map { it.cy }.sorted()
        val mid = (ys.first() + ys.last()) / 2
        val upper = big.filter { it.cy < mid }.sortedBy { it.x }.joinToString("") { it.text }.toIntOrNull() ?: return null
        val lower = big.filter { it.cy >= mid }.sortedBy { it.x }.joinToString("") { it.text }.toIntOrNull() ?: return null
        if (lower !in intArrayOf(1, 2, 4, 8, 16, 32) || upper !in 1..32) return null
        return upper to lower
    }

    // ------------------------------------------------------------------------------------------------------------
    // Tablatures en texte (« e|--0--2--| »)

    private fun findAscii(pageIndex: Int, page: PdfPageContent): List<RawStaff> {
        val lines = textLines(expand(page.glyphs))
        // Une ligne de tablature : surtout des tirets et des barres, des chiffres, quelques lettres d'effets.
        fun isTabLine(l: TextLine): Boolean {
            val t = l.glyphs.joinToString("") { it.text }
            if (t.count { it == '-' } < 6) return false
            val tab = t.count { it == '-' || it == '|' || it.isDigit() || it in "xXhpbr/\\~()<>.:*^vsSt " }
            return tab >= 0.85f * t.length && t.any { it == '|' }
        }
        val staves = ArrayList<RawStaff>()
        var i = 0
        while (i < lines.size) {
            if (!isTabLine(lines[i])) { i++; continue }
            var j = i
            while (j + 1 < lines.size && isTabLine(lines[j + 1]) &&
                lines[j + 1].cy - lines[j].cy <= 2.2f * lines[j].size) j++
            val block = lines.subList(i, j + 1)
            i = j + 1
            val groups: List<List<TextLine>> = when {
                block.size in 4..7 -> listOf(block)
                block.size > 7 && block.size % 6 == 0 -> block.chunked(6)
                block.size > 7 && block.size % 4 == 0 -> block.chunked(4)
                else -> emptyList()
            }
            for (g in groups) asciiStaff(pageIndex, g)?.let { staves += it }
        }
        return staves
    }

    private fun asciiStaff(pageIndex: Int, group: List<TextLine>): RawStaff? {
        val all = group.flatMap { it.glyphs }
        val charWidth = all.map { it.width }.sorted().let { it[it.size / 2] }.takeIf { it > 0.5f } ?: return null
        val x0 = all.minOf { it.x }
        fun col(g: PdfGlyph) = ((g.x - x0) / charWidth).roundToInt()
        val barCols = group.flatMap { l -> l.glyphs.filter { it.text == "|" || it.text == ":" }.map { col(it) } }.distinct().sorted()
        if (barCols.size < 2) return null
        // Les barres collées (« || », « |: ») ne comptent que pour une.
        val bars = ArrayList<Int>()
        for (c in barCols) if (bars.isEmpty() || c - bars.last() > 1) bars += c
        val measures = ArrayList<RawMeasure>()
        for (k in 0 until bars.size - 1) {
            val l = bars[k]
            val r = bars[k + 1]
            if (r - l < 3) continue
            val notes = ArrayList<RawNote>()
            for ((si, line) in group.withIndex()) {
                val cells = line.glyphs.filter { col(it) in (l + 1) until r }
                var idx = 0
                while (idx < cells.size) {
                    val g = cells[idx]
                    when {
                        isDead(g) -> { notes += RawNote(col(g).toFloat(), si, 0, true); idx++ }
                        isDigit(g) -> {
                            var text = g.text
                            var last = col(g)
                            var n = idx + 1
                            while (n < cells.size && isDigit(cells[n]) && col(cells[n]) == last + 1) { text += cells[n].text; last = col(cells[n]); n++ }
                            text.toIntOrNull()?.let { notes += RawNote(col(g).toFloat(), si, it, false) }
                            idx = n
                        }
                        else -> idx++
                    }
                }
            }
            // Une colonne = un caractère : la colonne qui suit la barre est le temps 0 ; largeur = nombre de colonnes.
            measures += RawMeasure(l + 1f, r.toFloat(), notes, 0f, 0.25f)
        }
        if (measures.isEmpty()) return null
        // Un caractère = une double-croche si la plus longue mesure y tient, sinon une triple-croche ; une croche si c'est très clairsemé.
        val longest = measures.maxOf { m -> (m.notes.maxOfOrNull { it.x - m.left } ?: 0f) + 1f }
        val measureTicks = 4 * GP_QUARTER_TICKS // l'unité est choisie pour 4/4 ; elle reste valable pour 3/4, 2/4 (plus court)
        val unit = intArrayOf(GRID * 2, GRID, GRID / 2).first { longest * it <= measureTicks } 
        for (m in measures) m.charTicks = unit
        return RawStaff(pageIndex, group.first().cy, group.size, measures, null, false, true)
    }

    // ------------------------------------------------------------------------------------------------------------
    // Rythme : positions horizontales → temps → durées

    private class BuiltMeasure(val beats: List<GpBeat>, val dropped: Int)

    private fun buildMeasure(m: RawMeasure, measureTicks: Int, strings: Int): BuiltMeasure {
        // Colonnes : notes presque alignées horizontalement = même instant.
        val sorted = m.notes.sortedBy { it.x }
        val width = m.right - m.left
        val tol = m.columnTolerance
        val columns = ArrayList<MutableList<RawNote>>()
        for (n in sorted) {
            val last = columns.lastOrNull()
            if (last != null && n.x - last.map { it.x }.average().toFloat() <= tol) last += n else columns += mutableListOf(n)
        }
        if (columns.isEmpty()) return BuiltMeasure(listOf(GpBeat(0, measureTicks, emptyList(), null)), 0)

        val usable = max(width - m.pad, 1f)
        val rawTicks = columns.map { c ->
            val x = c.map { it.x }.average().toFloat()
            val t = m.charTicks?.let { (x - m.left) * it } ?: ((x - m.left - m.pad) / usable * measureTicks)
            t.coerceIn(0f, (measureTicks - 1).toFloat())
        }
        // Calage sur la grille la plus grossière où tous les temps tiennent sans se chevaucher.
        var grid = GRID
        var ticks: List<Int>? = null
        for (g in intArrayOf(GRID, GRID / 2)) {
            val snapped = ArrayList<Int>()
            var ok = true
            for (t in rawTicks) {
                var s = (t / g).roundToInt() * g
                if (snapped.isNotEmpty() && s <= snapped.last()) s = snapped.last() + g
                if (s + g > measureTicks) { ok = false; break }
                snapped += s
            }
            if (ok) { ticks = snapped; grid = g; break }
        }
        var keep: List<List<RawNote>> = columns
        var usedTicks = ticks
        var dropped = 0
        if (usedTicks == null) {
            // Plus de colonnes que de places : on garde le début et on compte le reste comme écarté.
            val g = GRID / 2
            val fit = measureTicks / g
            dropped += columns.drop(fit).sumOf { it.size }
            keep = columns.take(fit)
            usedTicks = keep.indices.map { it * g }
            grid = g
        }

        val beats = ArrayList<GpBeat>()
        fun addRests(from: Int, to: Int) {
            var t = from
            while (t < to) {
                val d = largestDuration(to - t)
                beats += GpBeat(t, d, emptyList(), null)
                t += d
            }
        }
        addRests(0, usedTicks.first())
        for ((i, col) in keep.withIndex()) {
            val start = usedTicks[i]
            val end = if (i + 1 < keep.size) usedTicks[i + 1] else measureTicks
            val seen = HashSet<Int>()
            val notes = ArrayList<GpNote>()
            for (n in col.sortedBy { it.string }) {
                if (n.string + 1 > strings || n.fret > 36 || !seen.add(n.string)) { dropped++; continue }
                notes += GpNote(n.string + 1, n.fret, if (n.dead) NoteKind.DEAD else NoteKind.NORMAL, false)
            }
            val d = largestDuration(end - start)
            if (notes.isEmpty()) beats += GpBeat(start, d, emptyList(), null) else beats += GpBeat(start, d, notes, null)
            addRests(start + d, end)
        }
        check(grid > 0)
        return BuiltMeasure(beats, dropped)
    }

    private val DURATIONS: List<Int> = run {
        val out = ArrayList<Int>()
        for (v in intArrayOf(1, 2, 4, 8, 16, 32)) {
            val plain = GP_QUARTER_TICKS * 4 / v
            out += plain
            out += plain + plain / 2
        }
        out.sortedDescending()
    }

    /** La plus grande durée Guitar Pro (droite ou pointée) qui tient dans [ticks]. */
    private fun largestDuration(ticks: Int): Int = DURATIONS.firstOrNull { it <= ticks } ?: GP_QUARTER_TICKS / 8
}
