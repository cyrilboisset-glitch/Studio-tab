package com.studiotab.engine.gp

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Lecteur des fichiers Guitar Pro 7 et 8 (.gp) : une archive ZIP dont `Content/score.gpif` est un document XML (« GPIF »).
 *
 * Le format n'a pas de spécification publique : la structure lue ici (pistes, mesures, voix, temps, notes, rythmes,
 * automations de tempo) est celle décrite par la documentation d'autres lecteurs libres. Seules les notes de tablature
 * (corde, case, liée, étouffée, fantôme), les durées, les mesures, les reprises, les marqueurs et les tempos sont gardés.
 * Les pistes sans cordes accordées (piano, voix…) sont ignorées ; les pistes de batterie gardent leur rythme sans notes.
 */
object GpifReader {
    private const val MAX_XML_BYTES = 80 * 1024 * 1024

    fun parse(bytes: ByteArray): GpSong {
        val xml = extractScore(bytes)
        try {
            return Builder(document(xml)).song()
        } catch (e: GpFormatException) {
            throw e
        } catch (e: RuntimeException) {
            throw GpFormatException("Fichier Guitar Pro 7/8 illisible ou abîmé (${e.message ?: e.javaClass.simpleName}).", e)
        }
    }

    private fun extractScore(bytes: ByteArray): ByteArray {
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name.equals("Content/score.gpif", ignoreCase = true)) {
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > MAX_XML_BYTES) throw GpFormatException("Partition Guitar Pro 7/8 démesurée : fichier refusé.")
                        }
                        return out.toByteArray()
                    }
                }
            }
        } catch (e: GpFormatException) {
            throw e
        } catch (e: java.io.IOException) {
            throw GpFormatException("Ce fichier .gp n'est pas une archive Guitar Pro lisible.", e)
        }
        throw GpFormatException("Ce fichier .gp ne contient pas de partition (Content/score.gpif absent).")
    }

    private fun document(xml: ByteArray): Element {
        val factory = DocumentBuilderFactory.newInstance()
        // Pas de définitions de type de document ni d'entités externes : un fichier malveillant ne doit rien pouvoir lire d'autre.
        fun tryFeature(name: String, value: Boolean) { try { factory.setFeature(name, value) } catch (_: Exception) { } }
        tryFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        tryFeature("http://xml.org/sax/features/external-general-entities", false)
        tryFeature("http://xml.org/sax/features/external-parameter-entities", false)
        tryFeature("http://javax.xml.XMLConstants/feature/secure-processing", true)
        try { factory.isXIncludeAware = false } catch (_: Exception) { }
        try { factory.isExpandEntityReferences = false } catch (_: Exception) { }
        try {
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))
            return doc.documentElement ?: throw GpFormatException("Partition Guitar Pro 7/8 vide.")
        } catch (e: GpFormatException) {
            throw e
        } catch (e: Exception) {
            throw GpFormatException("La partition Guitar Pro 7/8 n'est pas un XML lisible (${e.message ?: e.javaClass.simpleName}).", e)
        }
    }

    // ------------------------------------------------------------------------------------------------------------

    private fun Element.kids(name: String? = null): List<Element> {
        val out = ArrayList<Element>()
        var n: Node? = firstChild
        while (n != null) {
            if (n is Element && (name == null || n.tagName == name)) out += n
            n = n.nextSibling
        }
        return out
    }

    private fun Element.kid(name: String): Element? = kids(name).firstOrNull()
    private fun Element.text(): String = textContent.orEmpty().trim()
    private fun Element.words(): List<String> = text().split(Regex("\\s+")).filter { it.isNotEmpty() }
    private fun Element.property(name: String): Element? = kid("Properties")?.kids("Property")?.firstOrNull { it.getAttribute("name") == name }

    private class NoteData(val string: Int, val fret: Int?, val tieDestination: Boolean, val dead: Boolean, val ghost: Boolean)
    private class BeatData(val rhythm: String?, val notes: List<String>, val grace: Boolean)
    private class TrackData(val name: String, val tuning: List<Int>?, val percussion: Boolean, val staves: Int)

    private class Builder(private val root: Element) {
        private val rhythmTicks = HashMap<String, Int>()
        private val notes = HashMap<String, NoteData>()
        private val beats = HashMap<String, BeatData>()
        private val voices = HashMap<String, List<String>>()
        private val bars = HashMap<String, List<String>>()

        private fun section(name: String): List<Element> = root.kid(name)?.kids() ?: emptyList()

        fun song(): GpSong {
            for (r in section("Rhythms")) readRhythm(r)
            for (n in section("Notes")) readNote(n)
            for (b in section("Beats")) readBeat(b)
            for (v in section("Voices")) voices[v.getAttribute("id")] = v.kid("Beats")?.words() ?: emptyList()
            for (b in section("Bars")) bars[b.getAttribute("id")] = b.kid("Voices")?.words() ?: emptyList()

            val trackData = LinkedHashMap<String, TrackData>()
            for (t in section("Tracks")) trackData[t.getAttribute("id")] = readTrack(t)
            val master = root.kid("MasterTrack")
            val order = master?.kid("Tracks")?.words()?.filter { it in trackData } ?.ifEmpty { null } ?: trackData.keys.toList()

            val masterBars = section("MasterBars")
            if (masterBars.isEmpty()) throw GpFormatException("Cette partition Guitar Pro 7/8 n'a aucune mesure.")
            val headers = masterBars.mapIndexed { i, mb -> header(i, mb) }
            val tempos = readTempos(master)

            // Index des portées de chaque piste dans la liste « Bars » de chaque mesure.
            var offset = 0
            val tracks = ArrayList<GpTrack>()
            for (id in order) {
                val data = trackData.getValue(id)
                val first = offset
                offset += data.staves
                if (data.tuning == null && !data.percussion) continue
                tracks += buildTrack(data, first, masterBars, headers, tempos)
            }
            if (tracks.isEmpty()) throw GpFormatException("Cette partition Guitar Pro 7/8 n'a aucune piste à cordes (guitare, basse) : rien à afficher.")

            val score = root.kid("Score")
            fun scoreText(n: String) = score?.kid(n)?.text().orEmpty()
            val firstTempo = tempos.firstOrNull { it.bar == 0 && it.ratio <= 0.0001 }?.bpm ?: tempos.firstOrNull()?.bpm ?: 120
            return GpSong(scoreText("Title"), scoreText("Artist"), scoreText("Album"), firstTempo, headers, tracks, "7")
        }

        // ───── éléments ─────

        private fun readRhythm(r: Element) {
            val base = when (r.kid("NoteValue")?.text()) {
                "Long" -> 15360
                "DoubleWhole" -> 7680
                "Whole" -> 3840
                "Half" -> 1920
                "Quarter" -> 960
                "Eighth" -> 480
                "16th" -> 240
                "32nd" -> 120
                "64th" -> 60
                "128th" -> 30
                "256th" -> 15
                else -> 960
            }
            val dots = r.kid("AugmentationDot")?.getAttribute("count")?.toIntOrNull()?.coerceIn(0, 3) ?: 0
            var ticks = base * (2.0 - Math.pow(0.5, dots.toDouble()))
            val tuplet = r.kid("PrimaryTuplet")
            val num = tuplet?.getAttribute("num")?.toIntOrNull()
            val den = tuplet?.getAttribute("den")?.toIntOrNull()
            if (num != null && den != null && num > 0 && den > 0) ticks = ticks * den / num
            rhythmTicks[r.getAttribute("id")] = Math.round(ticks).toInt().coerceAtLeast(1)
        }

        private fun readNote(n: Element) {
            var string = -1
            var fret: Int? = null
            var dead = false
            for (p in n.kid("Properties")?.kids("Property").orEmpty()) {
                when (p.getAttribute("name")) {
                    "String" -> string = p.kid("String")?.text()?.toIntOrNull() ?: string
                    "Fret" -> fret = p.kid("Fret")?.text()?.toIntOrNull()
                    "Muted" -> if (p.kid("Enable") != null) dead = true
                }
            }
            val tieDestination = n.kid("Tie")?.getAttribute("destination")?.equals("true", ignoreCase = true) == true
            val ghost = n.kid("AntiAccent")?.text()?.equals("normal", ignoreCase = true) == true
            notes[n.getAttribute("id")] = NoteData(string, fret, tieDestination, dead, ghost)
        }

        private fun readBeat(b: Element) {
            beats[b.getAttribute("id")] = BeatData(
                rhythm = b.kid("Rhythm")?.getAttribute("ref")?.takeIf { it.isNotEmpty() },
                notes = b.kid("Notes")?.words().orEmpty(),
                grace = b.kid("GraceNotes") != null,
            )
        }

        private fun readTrack(t: Element): TrackData {
            fun tuningOf(owner: Element?): List<Int>? {
                val p = owner?.property("Tuning") ?: return null
                val pitches = p.kid("Pitches")?.words()?.mapNotNull { it.toIntOrNull() } ?: return null
                return pitches.takeIf { it.isNotEmpty() }
            }
            val staves = t.kid("Staves")?.kids("Staff").orEmpty()
            val tuning = tuningOf(t) ?: staves.firstNotNullOfOrNull { tuningOf(it) }
            val set = t.kid("InstrumentSet")?.kid("Type")?.text().orEmpty()
            val percussion = set.equals("drumKit", ignoreCase = true) || (tuning == null && t.kid("InstrumentSet")?.kid("Elements") != null)
            return TrackData(t.kid("Name")?.text().orEmpty().ifBlank { "Piste" }, tuning, percussion, staves.size.coerceAtLeast(1))
        }

        private fun header(index: Int, mb: Element): GpMeasureHeader {
            val time = mb.kid("Time")?.text()?.split('/')
            val num = time?.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(1, 99) ?: 4
            val den = time?.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it in intArrayOf(1, 2, 4, 8, 16, 32, 64) } ?: 4
            val repeat = mb.kid("Repeat")
            val open = repeat?.getAttribute("start").equals("true", ignoreCase = true)
            val closes = repeat?.getAttribute("end").equals("true", ignoreCase = true)
            val count = repeat?.getAttribute("count")?.toIntOrNull() ?: 2
            val extra = if (closes) (count - 1).coerceIn(1, 99) else 0
            var alternative = 0
            for (w in mb.kid("AlternateEndings")?.words().orEmpty()) {
                val k = w.toIntOrNull() ?: continue
                if (k in 1..16) alternative = alternative or (1 shl (k - 1))
            }
            val sec = mb.kid("Section")
            val marker = sec?.let { (it.kid("Text")?.text().orEmpty()).ifBlank { it.kid("Letter")?.text().orEmpty() } }?.ifBlank { null }
            return GpMeasureHeader(index + 1, num, den, open, extra, alternative, marker)
        }

        private class TempoChange(val bar: Int, val ratio: Double, val bpm: Int)

        private fun readTempos(master: Element?): List<TempoChange> {
            val out = ArrayList<TempoChange>()
            for (a in master?.kid("Automations")?.kids("Automation").orEmpty()) {
                if (a.kid("Type")?.text() != "Tempo") continue
                val parts = a.kid("Value")?.words().orEmpty()
                val value = parts.getOrNull(0)?.toDoubleOrNull() ?: continue
                val reference = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..5 } ?: 2
                val factor = doubleArrayOf(0.0, 0.5, 1.0, 1.5, 2.0, 3.0)[reference]
                val bpm = Math.round(value * factor).toInt().coerceIn(20, 400)
                out += TempoChange(a.kid("Bar")?.text()?.toIntOrNull() ?: 0, a.kid("Position")?.text()?.toDoubleOrNull() ?: 0.0, bpm)
            }
            return out.sortedWith(compareBy({ it.bar }, { it.ratio }))
        }

        // ───── piste ─────

        private fun buildTrack(
            data: TrackData,
            firstBarIndex: Int,
            masterBars: List<Element>,
            headers: List<GpMeasureHeader>,
            tempos: List<TempoChange>,
        ): GpTrack {
            val tuning = data.tuning?.reversed() ?: listOf(64, 59, 55, 50, 45, 40) // la plus aiguë d'abord
            val stringCount = tuning.size
            val lastFret = HashMap<Int, Int>()
            val voice1 = ArrayList<List<GpBeat>>()
            val voice2 = ArrayList<List<GpBeat>>()
            var second = false

            for ((mi, mb) in masterBars.withIndex()) {
                val length = headers[mi].lengthTicks
                val barId = mb.kid("Bars")?.words()?.getOrNull(firstBarIndex)
                val voiceIds = barId?.let { bars[it] }.orEmpty()
                val measureTempos = tempos.filter { it.bar == mi && !(mi == 0 && it.ratio <= 0.0001) }
                fun voice(slot: Int): List<GpBeat> {
                    val id = voiceIds.getOrNull(slot)?.takeIf { it != "-1" } ?: return emptyList()
                    return buildVoice(voices[id].orEmpty(), data, stringCount, lastFret, measureTempos, length)
                }
                var first = voice(0)
                if (first.isEmpty()) first = listOf(GpBeat(0, length, emptyList(), null))
                val other = voice(1)
                if (other.any { !it.rest }) second = true
                voice1 += first
                voice2 += other
            }
            return GpTrack(data.name, tuning, data.percussion, if (second) listOf(voice1, voice2) else listOf(voice1))
        }

        private fun buildVoice(
            beatIds: List<String>,
            data: TrackData,
            stringCount: Int,
            lastFret: MutableMap<Int, Int>,
            tempos: List<TempoChange>,
            length: Int,
        ): List<GpBeat> {
            val out = ArrayList<GpBeat>()
            var tick = 0
            val pending = tempos.toMutableList()
            for (id in beatIds) {
                val b = beats[id] ?: continue
                if (b.grace) continue // une note d'agrément ne prend pas de temps
                val duration = b.rhythm?.let { rhythmTicks[it] } ?: continue
                val result = ArrayList<GpNote>()
                val usedStrings = HashSet<Int>()
                if (!data.percussion) {
                    for (nid in b.notes) {
                        val n = notes[nid] ?: continue
                        val string = stringCount - n.string // GPIF : 0 = corde la plus grave ; notre modèle : 1 = la plus aiguë
                        if (n.string < 0 || string < 1 || string > stringCount || !usedStrings.add(string)) continue
                        val fret = (n.fret ?: lastFret[string] ?: 0).coerceIn(0, 99)
                        lastFret[string] = fret
                        val kind = when {
                            n.dead -> NoteKind.DEAD
                            n.tieDestination -> NoteKind.TIE
                            else -> NoteKind.NORMAL
                        }
                        result += GpNote(string, fret, kind, n.ghost)
                    }
                    result.sortBy { it.string }
                }
                var tempo: Int? = null
                val due = pending.firstOrNull { tick >= (it.ratio * length).toInt() - 1 }
                if (due != null) { tempo = due.bpm; pending.remove(due) }
                out += GpBeat(tick, duration, result, tempo)
                tick += duration
            }
            return out
        }
    }
}
