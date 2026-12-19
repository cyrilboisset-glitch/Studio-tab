package com.studiotab.engine.gp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Lecteur des fichiers Guitar Pro 3, 4 et 5 (.gp3, .gp4, .gp5).
 *
 * Le format est séquentiel : une seule erreur d'octets décale tout ce qui suit. On lit donc TOUS les champs, y compris
 * ceux dont l'appli ne se sert pas (effets, accords, mixage…), puis on ne garde que les notes, durées, mesures,
 * reprises et changements de tempo.
 */
object GuitarProParser {
    fun parse(bytes: ByteArray): GpSong {
        if (bytes.size < 8) throw GpFormatException("Fichier trop court : ce n'est pas un fichier Guitar Pro.")
        if (bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            throw GpFormatException("Ce fichier est au format Guitar Pro 7 ou 8 (.gp), pas encore pris en charge. Exportez-le en .gp5 depuis Guitar Pro (Fichier › Exporter).")
        }
        if (String(bytes, 0, 4, Charsets.ISO_8859_1).let { it == "BCFZ" || it == "BCFS" }) {
            throw GpFormatException("Ce fichier est au format Guitar Pro 6 (.gpx), pas encore pris en charge. Exportez-le en .gp5 depuis Guitar Pro (Fichier › Exporter).")
        }
        try {
            return Reader(bytes).song()
        } catch (e: GpFormatException) {
            throw e
        } catch (e: RuntimeException) {
            throw GpFormatException("Fichier Guitar Pro illisible ou abîmé (${e.message ?: e.javaClass.simpleName}).", e)
        }
    }

    private class Eof : RuntimeException("fin de fichier inattendue")

    private class Reader(bytes: ByteArray) {
        private val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        private var major = 0
        private var minor = 0
        private var versionText = ""

        private val v3 get() = major == 3
        private val v5 get() = major == 5
        /** Vrai pour 5.10 et plus (certains champs n'existent pas en 5.00). */
        private val after500 get() = major > 5 || (major == 5 && minor > 0)

        // ───── lecture bas niveau ─────
        private fun need(n: Int) { if (n < 0 || buf.remaining() < n) throw Eof() }
        private fun skip(n: Int) { need(n); buf.position(buf.position() + n) }
        private fun u8(): Int { need(1); return buf.get().toInt() and 0xFF }
        private fun i8(): Int { need(1); return buf.get().toInt() }
        private fun i16(): Int { need(2); return buf.short.toInt() }
        private fun i32(): Int { need(4); return buf.int }
        private fun bool(): Boolean = u8() != 0

        /** Octet de longueur puis [count] octets de texte (seuls les premiers « longueur » octets comptent). */
        private fun byteSizeString(count: Int): String {
            val length = u8()
            if (count < 0) throw GpFormatException("Taille de texte invalide dans le fichier.")
            need(count)
            val raw = ByteArray(count).also { buf.get(it) }
            return decode(raw, minOf(length, count))
        }

        private fun intByteSizeString(): String = byteSizeString(i32() - 1)

        private fun intSizeString(): String {
            val n = i32()
            if (n < 0) throw GpFormatException("Taille de texte invalide dans le fichier.")
            need(n)
            return decode(ByteArray(n).also { buf.get(it) }, n)
        }

        private fun decode(raw: ByteArray, length: Int): String {
            // Les fichiers récents écrivent de l'UTF-8, les anciens du Windows-1252.
            val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            return try {
                utf8.decode(ByteBuffer.wrap(raw, 0, length)).toString()
            } catch (_: CharacterCodingException) {
                String(raw, 0, length, WINDOWS_1252)
            }
        }

        // ───── morceau ─────
        fun song(): GpSong {
            val header = byteSizeString(30)
            val m = Regex("""v(\d+)\.(\d+)""").find(header)
                ?: throw GpFormatException("Ce n'est pas un fichier Guitar Pro (en-tête inconnu).")
            major = m.groupValues[1].toInt()
            minor = m.groupValues[2].toInt()
            versionText = "${m.groupValues[1]}.${m.groupValues[2]}"
            if (major < 3 || major > 5 || !header.contains("GUITAR PRO", ignoreCase = true)) {
                throw GpFormatException("Version Guitar Pro $versionText non prise en charge (3, 4 et 5 seulement).")
            }
            if (header.contains("CLIPBOARD", ignoreCase = true)) throw GpFormatException("Un presse-papiers Guitar Pro n'est pas un morceau.")

            val title = intByteSizeString()
            intByteSizeString() // sous-titre
            val artist = intByteSizeString()
            val album = intByteSizeString()
            intByteSizeString() // paroles / auteur
            if (v5) intByteSizeString() // compositeur
            repeat(3) { intByteSizeString() } // copyright, tablature par, instructions
            repeat(i32()) { intByteSizeString() } // notes

            val tempo: Int
            if (v5) {
                lyrics()
                if (after500) { skip(4 + 4 + 11) } // réglages RSE généraux : volume, réservé, égaliseur
                pageSetup()
                intByteSizeString() // nom du tempo
                tempo = i32()
                if (after500) bool() // tempo masqué
                skip(1 + 4) // tonalité, octave
            } else {
                bool() // triolet « feel »
                if (!v3) lyrics()
                tempo = i32()
                skip(4) // tonalité
                if (!v3) skip(1) // octave
            }
            midiChannels()
            if (v5) skip(5 * 2 + 14 * 2 + 4) // signes de direction (coda, segno…) puis réverbération générale
            val measureCount = i32()
            val trackCount = i32()
            if (measureCount !in 1..4000 || trackCount !in 1..64) throw GpFormatException("Fichier Guitar Pro illisible (nombre de mesures ou de pistes incohérent).")

            val headers = ArrayList<GpMeasureHeader>()
            for (n in 1..measureCount) headers += measureHeader(n, headers)

            val tracks = ArrayList<TrackHead>()
            for (i in 0 until trackCount) tracks += trackHead(i)
            if (v5) skip(if (major == 5 && minor == 0) 2 else 1)

            val voiceCount = if (v5) 2 else 1
            // voices[track][voice][measure]
            val data = tracks.map { List(voiceCount) { ArrayList<List<GpBeat>>() } }
            val lastFret = tracks.map { List(voiceCount) { IntArray(MAX_STRINGS + 1) } }
            for (h in headers) {
                for ((ti, t) in tracks.withIndex()) {
                    for (v in 0 until voiceCount) data[ti][v] += voice(t, h, lastFret[ti][v])
                    if (v5) skipOrEof(1) // saut de ligne de la partition (peut manquer à la toute fin du fichier)
                }
            }
            return GpSong(
                title, artist, album, tempo, headers,
                tracks.mapIndexed { i, t -> GpTrack(t.name, t.tuning, t.percussion, data[i]) },
                versionText,
            )
        }

        private fun skipOrEof(n: Int) { if (buf.remaining() >= n) skip(n) }

        private fun lyrics() {
            skip(4)
            repeat(5) { skip(4); intSizeString() }
        }

        private fun pageSetup() {
            skip(4 * 2 + 4 * 4 + 4 + 2)
            repeat(10) { intByteSizeString() }
        }

        private fun midiChannels() {
            skip(64 * (4 + 6 + 2))
        }

        private fun measureHeader(number: Int, done: List<GpMeasureHeader>): GpMeasureHeader {
            val previous = done.lastOrNull()
            if (v5 && previous != null) skip(1)
            val flags = u8()
            val numerator = if (flags and 0x01 != 0) i8() else previous?.numerator ?: 4
            val denominator = if (flags and 0x02 != 0) i8() else previous?.denominator ?: 4
            if (numerator !in 1..99 || denominator !in listOf(1, 2, 4, 8, 16, 32, 64)) {
                throw GpFormatException("Fichier Guitar Pro illisible (signature rythmique $numerator/$denominator).")
            }
            val open = flags and 0x04 != 0
            var close = 0
            var alt = 0
            var marker: String? = null
            fun readAlternative() {
                val value = u8()
                alt = if (v5) value else {
                    var existing = 0
                    for (h in done.asReversed()) {
                        if (h.repeatOpen) break
                        existing = existing or h.repeatAlternative
                    }
                    ((1 shl value) - 1) xor existing
                }
            }
            fun readMarker() {
                marker = intByteSizeString()
                skip(4)
            }
            if (flags and 0x08 != 0) close = i8().let { if (v5) it - 1 else it }
            if (v5) {
                if (flags and 0x20 != 0) readMarker()
                if (flags and 0x40 != 0) skip(2)
                if (flags and 0x10 != 0) readAlternative()
                if (flags and 0x03 != 0) skip(4) // regroupement des croches
                if (flags and 0x10 == 0) skip(1)
                skip(1) // « feel » ternaire
            } else {
                if (flags and 0x10 != 0) readAlternative()
                if (flags and 0x20 != 0) readMarker()
                if (flags and 0x40 != 0) skip(2)
            }
            return GpMeasureHeader(number, numerator, denominator, open, close.coerceAtLeast(0), alt, marker)
        }

        private class TrackHead(val name: String, val tuning: List<Int>, val percussion: Boolean)

        private fun trackHead(index: Int): TrackHead {
            if (v5 && (index == 0 || (major == 5 && minor == 0))) skip(1)
            val flags = u8()
            val name = byteSizeString(40)
            val stringCount = i32()
            if (stringCount !in 1..7) throw GpFormatException("Fichier Guitar Pro illisible (piste de $stringCount cordes).")
            val tuning = ArrayList<Int>()
            for (i in 0 until 7) {
                val t = i32()
                if (i < stringCount) tuning += t
            }
            skip(4) // port MIDI
            val channel = i32() // canal MIDI (1 à 64)
            skip(4) // canal des effets
            skip(4 + 4 + 4) // nombre de cases, capodastre, couleur
            if (v5) {
                skip(2) // options d'affichage
                skip(1 + 1 + 1) // accentuation, banque, humanisation
                skip(4 + 4 + 4 + 12) // transposition et valeurs réservées
                skip(4 + 4 + 4 + if (major == 5 && minor == 0) 2 + 1 else 4) // instrument RSE
                if (after500) {
                    skip(4) // égaliseur RSE de la piste
                    intByteSizeString()
                    intByteSizeString() // effet RSE
                }
            }
            return TrackHead(name.trim(), tuning, flags and 0x01 != 0 || channel == 10)
        }

        private fun voice(track: TrackHead, header: GpMeasureHeader, lastFret: IntArray): List<GpBeat> {
            val count = i32()
            if (count !in 0..2000) throw GpFormatException("Fichier Guitar Pro illisible (mesure de $count temps).")
            val beats = ArrayList<GpBeat>()
            var tick = 0
            repeat(count) {
                val b = beat(track, tick, lastFret)
                if (b != null) {
                    beats += b
                    tick += b.durationTicks
                }
            }
            return beats
        }

        /** Lit un temps ; null pour un temps « vide » (qui ne dure pas). */
        private fun beat(track: TrackHead, tick: Int, lastFret: IntArray): GpBeat? {
            val flags = u8()
            val status = if (flags and 0x40 != 0) u8() else 0
            val ticks = duration(flags)
            if (flags and 0x02 != 0) chord()
            if (flags and 0x04 != 0) intByteSizeString()
            if (flags and 0x08 != 0) beatEffects()
            val tempo = if (flags and 0x10 != 0) mixTableChange() else null
            val notes = notes(track, lastFret)
            if (v5) {
                val flags2 = i16()
                if (flags2 and 0x0800 != 0) skip(1)
            }
            if (status == 1) return null // temps vide
            val played = if (status == 2) emptyList() else notes
            return GpBeat(tick, ticks, played, tempo)
        }

        private fun duration(flags: Int): Int {
            val value = 1 shl (i8() + 2)
            if (value !in 1..64) throw GpFormatException("Fichier Guitar Pro illisible (durée de note invalide).")
            var ticks = GP_QUARTER_TICKS * 4 / value
            if (flags and 0x01 != 0) ticks += ticks / 2
            if (flags and 0x20 != 0) {
                val enters = i32()
                val times = when (enters) {
                    3 -> 2
                    5, 6, 7 -> 4
                    9, 10, 11, 12, 13 -> 8
                    else -> enters
                }
                if (enters > 0) ticks = ticks * times / enters
            }
            return ticks
        }

        private fun chord() {
            val newFormat = bool()
            if (!newFormat) {
                intByteSizeString()
                if (i32() != 0) skip(6 * 4)
                return
            }
            if (v3) {
                skip(1 + 3 + 4 * 5 + 1) // dièse, réservé, fondamentale, type, extension, basse, tonalité, « add »
                byteSizeString(22)
                skip(4 * 3 + 4 + 6 * 4 + 4 + 2 * 4 * 3 + 7 + 1) // altérations, 1re case, cases, barrés, omissions
            } else {
                skip(1 + 3 + 1 + 1 + 1 + 4 + 4 + 1)
                byteSizeString(22)
                skip(3 + 4 + 7 * 4 + 1 + 15 + 7 + 1 + 7 + 1)
            }
        }

        private fun bend() {
            skip(1 + 4)
            val points = i32()
            if (points !in 0..1000) throw GpFormatException("Fichier Guitar Pro illisible (courbe de bend).")
            skip(points * 9)
        }

        private fun beatEffects() {
            if (v3) {
                val flags = u8()
                if (flags and 0x20 != 0) skip(1 + 4)
                if (flags and 0x40 != 0) skip(2)
            } else {
                val flags1 = i8()
                val flags2 = i8()
                if (flags1 and 0x20 != 0) skip(1)
                if (flags2 and 0x04 != 0) bend()
                if (flags1 and 0x40 != 0) skip(2)
                if (flags2 and 0x02 != 0) skip(1)
            }
        }

        /** Lit une table de mixage ; renvoie le nouveau tempo si elle en contient un. */
        private fun mixTableChange(): Int? {
            val presence = IntArray(6)
            skip(1) // instrument
            if (v5) {
                skip(4 + 4 + 4 + if (major == 5 && minor == 0) 2 else 4) // instrument RSE
                if (major == 5 && minor == 0) skip(1 + 1)
            }
            for (i in presence.indices) presence[i] = i8()
            if (v5) intByteSizeString()
            val tempo = i32()
            for (p in presence) if (p >= 0) skip(1)
            if (tempo >= 0) {
                skip(1)
                if (v5 && after500) skip(1)
            }
            if (!v3) skip(1) // pistes concernées
            if (v5) {
                skip(1) // effet wah
                if (after500) { intByteSizeString(); intByteSizeString() }
            }
            return if (tempo >= 0) tempo else null
        }

        private fun notes(track: TrackHead, lastFret: IntArray): List<GpNote> {
            val stringFlags = u8()
            val out = ArrayList<GpNote>()
            for (string in 1..track.tuning.size) {
                if (stringFlags and (1 shl (7 - string)) != 0) out += note(string, lastFret)
            }
            return out
        }

        private fun note(string: Int, lastFret: IntArray): GpNote {
            val flags = u8()
            val ghost = flags and 0x04 != 0
            var type = 1
            if (flags and 0x20 != 0) type = u8()
            if (!v5 && flags and 0x01 != 0) skip(2) // durée et triolet propres à la note
            if (flags and 0x10 != 0) skip(1) // dynamique
            var fret = 0
            if (flags and 0x20 != 0) {
                val raw = i8()
                fret = if (type == 2) lastFret[string] else if (v5) (if (raw in 0..99) raw else 0) else raw.coerceIn(0, 99)
            }
            if (flags and 0x80 != 0) skip(2) // doigtés
            if (v5) {
                if (flags and 0x01 != 0) skip(8) // durée en pourcentage
                skip(1) // options d'altération
            }
            if (flags and 0x08 != 0) noteEffects()
            lastFret[string] = fret
            val kind = when (type) { 2 -> NoteKind.TIE; 3 -> NoteKind.DEAD; else -> NoteKind.NORMAL }
            return GpNote(string, fret, kind, ghost)
        }

        private fun grace() {
            skip(if (v5) 5 else 4)
        }

        private fun noteEffects() {
            if (v3) {
                val flags = u8()
                if (flags and 0x01 != 0) bend()
                if (flags and 0x10 != 0) grace()
                return
            }
            val flags1 = i8()
            val flags2 = i8()
            if (flags1 and 0x01 != 0) bend()
            if (flags1 and 0x10 != 0) grace()
            if (flags2 and 0x04 != 0) skip(1) // tremolo picking
            if (flags2 and 0x08 != 0) skip(1) // glissé
            if (flags2 and 0x10 != 0) {
                val type = i8()
                if (v5) {
                    if (type == 2) skip(3)
                    if (type == 3) skip(1)
                }
            }
            if (flags2 and 0x20 != 0) skip(2) // trille
        }

        private companion object {
            const val MAX_STRINGS = 8
            val WINDOWS_1252: Charset = try { Charset.forName("windows-1252") } catch (_: Exception) { Charsets.ISO_8859_1 }
        }
    }
}
