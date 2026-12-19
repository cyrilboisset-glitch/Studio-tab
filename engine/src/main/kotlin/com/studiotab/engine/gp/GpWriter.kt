package com.studiotab.engine.gp

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Écrit un [GpSong] au format Guitar Pro 5.10 (.gp5), lisible par Guitar Pro, TuxGuitar, MuseScore et par [GuitarProParser].
 *
 * Seul ce que l'appli sait décrire est écrit : mesures (signature, reprises, marqueurs), pistes, notes (normales, liées,
 * étouffées, fantômes) et silences, avec des durées droites ou pointées. Pas de triolets, d'effets ni d'accords nommés.
 * Le tempo écrit est celui du morceau ; les changements de tempo en cours de morceau ne sont pas écrits.
 */
object GpWriter {
    private val WINDOWS_1252: Charset = try { Charset.forName("windows-1252") } catch (_: Exception) { Charsets.ISO_8859_1 }
    private const val VERSION = "FICHIER GUITAR PRO v5.10"

    /** Ticks d'une durée droite ou pointée → (valeur : 1, 2, 4, 8, 16, 32 ou 64 ; pointée ?), ou null si ce n'en est pas une. */
    fun encodeDuration(ticks: Int): Pair<Int, Boolean>? {
        for (value in intArrayOf(1, 2, 4, 8, 16, 32, 64)) {
            val plain = GP_QUARTER_TICKS * 4 / value
            if (ticks == plain) return value to false
            if (ticks == plain + plain / 2) return value to true
        }
        return null
    }

    fun write(song: GpSong): ByteArray {
        require(song.tracks.isNotEmpty() && song.headers.isNotEmpty()) { "Un morceau sans piste ni mesure ne s'écrit pas." }
        require(song.tracks.size <= 32) { "Trop de pistes." }
        val w = Out()
        w.byteSizeString(VERSION, 30)

        // Informations.
        w.intByteSizeString(song.title)
        w.intByteSizeString("")            // sous-titre
        w.intByteSizeString(song.artist)
        w.intByteSizeString(song.album)
        repeat(5) { w.intByteSizeString("") } // paroles, compositeur, copyright, tablature par, instructions
        w.i32(0)                           // notes
        // Paroles.
        w.i32(0)
        repeat(5) { w.i32(1); w.i32(0) }
        // Réglages RSE généraux : volume, réservé, égaliseur (10 bandes + gain).
        w.i32(100); w.i32(0); w.zeros(11)
        // Mise en page.
        w.i32(210); w.i32(297)
        w.i32(10); w.i32(10); w.i32(15); w.i32(10)
        w.i32(100)
        w.u8(0xFF); w.u8(0x01)
        for (s in listOf(
            "%TITLE%", "%SUBTITLE%", "%ARTIST%", "%ALBUM%", "Words by %WORDS%", "Music by %MUSIC%",
            "Words & Music by %WORDSMUSIC%", "Copyright %COPYRIGHT%", "All Rights Reserved - International Copyright Secured", "Page %N%/%P%",
        )) w.intByteSizeString(s)
        // Tempo, tonalité.
        w.intByteSizeString("")
        w.i32(song.tempo.coerceIn(20, 400))
        w.u8(0)           // tempo masqué : non
        w.u8(0); w.i32(0) // tonalité (do majeur), octave

        // Canaux MIDI : deux par piste (jeu normal et effets), les autres par défaut.
        val channelInstrument = IntArray(64) { if (it == 9) -1 else 25 }
        song.tracks.forEachIndexed { i, t ->
            val instrument = if (t.tuning.lastOrNull()?.let { it < 35 } == true) 33 else 27
            channelInstrument[2 * i] = instrument
            channelInstrument[2 * i + 1] = instrument
        }
        for (c in 0 until 64) {
            w.i32(channelInstrument[c])
            w.u8(13); w.u8(8); w.u8(0); w.u8(0); w.u8(0); w.u8(0)
            w.zeros(2)
        }
        repeat(19) { w.i16(-1) } // signes de direction : aucun
        w.i32(0)                 // réverbération générale

        w.i32(song.headers.size)
        w.i32(song.tracks.size)

        var previous: GpMeasureHeader? = null
        for (h in song.headers) {
            measureHeader(w, h, previous)
            previous = h
        }
        song.tracks.forEachIndexed { i, t -> track(w, t, i) }
        w.zeros(1)

        for (m in song.headers.indices) {
            for (t in song.tracks) {
                for (v in 0 until 2) {
                    val beats = if (v < t.voiceCount) t.voiceBeats(v, m) else emptyList()
                    voice(w, t, beats, "mesure ${m + 1}, piste « ${t.name} »")
                }
                w.u8(0) // saut de ligne : automatique
            }
        }
        return w.bytes()
    }

    private fun measureHeader(w: Out, h: GpMeasureHeader, previous: GpMeasureHeader?) {
        require(h.numerator in 1..99 && h.denominator in intArrayOf(1, 2, 4, 8, 16, 32)) { "Signature ${h.numerator}/${h.denominator} impossible." }
        if (previous != null) w.zeros(1)
        var flags = 0
        val numeratorChanged = previous == null || h.numerator != previous.numerator
        val denominatorChanged = previous == null || h.denominator != previous.denominator
        if (numeratorChanged) flags = flags or 0x01
        if (denominatorChanged) flags = flags or 0x02
        if (h.repeatOpen) flags = flags or 0x04
        if (h.repeatClose > 0) flags = flags or 0x08
        if (h.repeatAlternative != 0) flags = flags or 0x10
        if (h.marker != null) flags = flags or 0x20
        w.u8(flags)
        if (flags and 0x01 != 0) w.u8(h.numerator)
        if (flags and 0x02 != 0) w.u8(h.denominator)
        if (flags and 0x08 != 0) w.u8(h.repeatClose + 1)
        if (flags and 0x20 != 0) {
            w.intByteSizeString(h.marker!!)
            w.u8(255); w.u8(0); w.u8(0); w.u8(0)
        }
        if (flags and 0x10 != 0) w.u8(h.repeatAlternative and 0xFF)
        if (flags and 0x03 != 0) { w.u8(2); w.u8(2); w.u8(2); w.u8(2) } // regroupement des croches
        if (flags and 0x10 == 0) w.zeros(1)
        w.u8(0) // « feel » : aucun
    }

    private fun track(w: Out, t: GpTrack, index: Int) {
        require(t.tuning.size in 1..7) { "Une piste de ${t.tuning.size} cordes ne s'écrit pas." }
        if (index == 0) w.zeros(1)
        w.u8(if (t.percussion) 0x09 else 0x08)
        w.byteSizeString(t.name, 40)
        w.i32(t.tuning.size)
        for (i in 0 until 7) w.i32(t.tuning.getOrElse(i) { 0 })
        w.i32(1)                // port MIDI
        w.i32(2 * index + 1)    // canal MIDI (1 à 64)
        w.i32(2 * index + 2)    // canal des effets
        w.i32(24)               // nombre de cases
        w.i32(0)                // capodastre
        w.u8(255); w.u8(0); w.u8(0); w.u8(0) // couleur
        w.i16(0x0003)           // tablature et notation affichées
        w.u8(0); w.u8(0)        // accentuation automatique, banque
        w.u8(0)                 // humanisation
        val transpose = if (t.tuning.lastOrNull()?.let { it < 35 } == true) 12 else 0
        w.i32(transpose); w.i32(transpose)
        w.i32(100)
        w.zeros(12)
        w.i32(-1); w.i32(1); w.i32(-1); w.i32(-1) // instrument RSE : aucun
        w.zeros(4)              // égaliseur RSE de la piste
        w.intByteSizeString(""); w.intByteSizeString("")
    }

    private fun voice(w: Out, t: GpTrack, beats: List<GpBeat>, where: String) {
        w.i32(beats.size)
        for (b in beats) {
            val (value, dotted) = encodeDuration(b.durationTicks)
                ?: throw IllegalArgumentException("Durée de ${b.durationTicks} ticks non écrivable ($where).")
            var flags = 0
            if (dotted) flags = flags or 0x01
            if (b.rest) flags = flags or 0x40
            w.u8(flags)
            if (b.rest) w.u8(0x02)
            w.u8((Integer.numberOfTrailingZeros(value) - 2) and 0xFF) // -2 (ronde) à 4 (soixante-quatrième)
            var strings = 0
            for (n in b.notes) {
                require(n.string in 1..t.tuning.size) { "Corde ${n.string} absente de la piste ($where)." }
                require(n.fret in 0..99) { "Case ${n.fret} impossible ($where)." }
                require(strings and (1 shl (7 - n.string)) == 0) { "Deux notes sur la corde ${n.string} au même temps ($where)." }
                strings = strings or (1 shl (7 - n.string))
            }
            w.u8(strings)
            for (n in b.notes.sortedBy { it.string }) {
                w.u8(0x20 or (if (n.ghost) 0x04 else 0))
                w.u8(when (n.kind) { NoteKind.NORMAL -> 1; NoteKind.TIE -> 2; NoteKind.DEAD -> 3 })
                w.u8(if (n.kind == NoteKind.TIE) 0 else n.fret)
                w.u8(0) // options d'altération
            }
            w.i16(0)
        }
    }

    private class Out {
        private val out = ByteArrayOutputStream()
        fun bytes(): ByteArray = out.toByteArray()
        fun u8(v: Int) = out.write(v and 0xFF)
        fun i16(v: Int) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array())
        fun i32(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun zeros(n: Int) = out.write(ByteArray(n))
        fun byteSizeString(s: String, count: Int) {
            val raw = s.toByteArray(WINDOWS_1252).let { if (it.size > count) it.copyOf(count) else it }
            u8(raw.size)
            out.write(raw.copyOf(count))
        }
        fun intByteSizeString(s: String) {
            val raw = s.toByteArray(WINDOWS_1252).let { if (it.size > 255) it.copyOf(255) else it }
            i32(raw.size + 1)
            u8(raw.size)
            out.write(raw)
        }
    }
}
