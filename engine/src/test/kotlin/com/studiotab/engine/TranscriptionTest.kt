package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

class TranscriptionTest {
    private val modelPath = System.getProperty("notesModelPath") ?: ""
    private val sr = BasicPitch.SAMPLE_RATE

    private fun freq(midi: Int) = 440.0 * 2.0.pow((midi - 69) / 12.0)

    /** Note pincée : harmoniques décroissantes, attaque courte, extinction progressive. */
    private fun pluck(out: FloatArray, midi: Int, start: Double, length: Double, level: Double = 0.5) {
        val f0 = freq(midi)
        val from = (start * sr).toInt()
        val n = (length * sr).toInt()
        for (i in 0 until n) {
            val p = from + i
            if (p >= out.size) break
            val t = i.toDouble() / sr
            val attack = (t / 0.005).coerceAtMost(1.0)
            val release = ((length - t) / 0.03).coerceIn(0.0, 1.0)
            val env = level * attack * release * exp(-t * 2.0)
            var s = 0.0
            val amps = doubleArrayOf(1.0, 0.6, 0.35, 0.2, 0.1)
            for (h in amps.indices) {
                val f = f0 * (h + 1)
                if (f < sr / 2.0) s += amps[h] * sin(2 * PI * f * t)
            }
            out[p] += (env * s).toFloat()
        }
    }

    // ───────── Extraction à partir de sorties du modèle fabriquées ─────────

    private fun fake(frames: Int, notes: List<Triple<Int, Int, Int>>): Posteriors {
        val o = FloatArray(frames * 88)
        val n = FloatArray(frames * 88)
        for ((pitch, a, b) in notes) {
            val bin = pitch - BasicPitch.MIDI_OFFSET
            for (f in a until b) n[f * 88 + bin] = 0.8f
            o[a * 88 + bin] = 0.9f
            if (a > 0) o[(a - 1) * 88 + bin] = 0.4f
            if (a + 1 < frames) o[(a + 1) * 88 + bin] = 0.4f
        }
        return Posteriors(frames, o, n)
    }

    @Test fun `extraction - debut, fin et hauteur`() {
        val notes = NoteExtraction.extract(fake(300, listOf(Triple(40, 20, 60), Triple(43, 100, 130))), DetectionParams(inferOnsets = false))
        assertEquals(listOf(40, 43), notes.map { it.midi })
        assertEquals(20, notes[0].startFrame)
        assertTrue(abs(notes[0].endFrame - 60) <= 1)
        assertEquals(100, notes[1].startFrame)
    }

    @Test fun `extraction - les notes trop courtes sont ignorees`() {
        val notes = NoteExtraction.extract(fake(100, listOf(Triple(40, 20, 24))), DetectionParams(inferOnsets = false, minFrames = 6))
        assertTrue(notes.isEmpty())
    }

    @Test fun `nettoyage - tessiture, faiblesse et monophonie`() {
        val raw = listOf(
            NoteEvent(10, 50, 40, 0.8f),     // mi 2
            NoteEvent(10, 50, 52, 0.6f),     // son octave au-dessus, même attaque : harmonique
            NoteEvent(60, 100, 43, 0.8f),
            NoteEvent(80, 120, 45, 0.7f),    // chevauche la précédente : la coupe
            NoteEvent(130, 160, 90, 0.9f),   // hors tessiture
            NoteEvent(170, 200, 41, 0.1f),   // trop faible
        )
        val clean = NoteCleanup.clean(raw, minMidi = 23, maxMidi = 67, minFrames = 5, minAmplitude = 0.3f, monophonic = true)
        assertEquals(listOf(40, 43, 45), clean.map { it.midi })
        assertEquals(80, clean[1].endFrame) // la note 43 est coupée à l'attaque de la 45
    }

    // ───────── Tempo ─────────

    private fun clickTrack(bpm: Double, seconds: Double, downbeat: Double): FloatArray {
        val out = FloatArray((seconds * sr).toInt())
        val rnd = Random(7)
        val beat = 60.0 / bpm
        var k = 0
        var t = downbeat
        while (t < seconds - 0.2) {
            val accent = if (k % 4 == 0) 1.0 else 0.55
            val from = (t * sr).toInt()
            for (i in 0 until (0.06 * sr).toInt()) {
                if (from + i < out.size) out[from + i] += (accent * 0.6 * exp(-i / (0.012 * sr)) * (rnd.nextFloat() - 0.5f) * 2).toFloat()
            }
            // un peu de contenu grave sur les temps forts, comme une grosse caisse
            if (k % 4 == 0) for (i in 0 until (0.12 * sr).toInt()) if (from + i < out.size) out[from + i] += (0.5 * exp(-i / (0.04 * sr)) * sin(2 * PI * 60 * i / sr)).toFloat()
            t += beat
            k++
        }
        return out
    }

    @Test fun `tempo et temps fort sur une piste de clics`() {
        for ((bpm, down) in listOf(100.0 to 0.35, 120.0 to 0.1, 140.0 to 0.6, 80.0 to 0.2)) {
            val est = TempoEstimator.estimate(clickTrack(bpm, 45.0, down), sr)!!
            assertEquals("tempo pour $bpm", bpm, est.bpm, 0.6)
            val bar = 4 * 60.0 / bpm
            val d = ((est.downbeatSeconds - down) % bar + bar) % bar
            assertTrue("temps fort pour $bpm : ${est.downbeatSeconds} (attendu $down)", minOf(d, bar - d) < 0.05)
        }
    }

    @Test fun `une note isolee a l'octave est ramenee pres de ses voisines`() {
        fun n(start: Int, midi: Int) = NoteEvent(start, start + 8, midi, 0.8f)
        val line = listOf(n(0, 38), n(10, 38), n(20, 50), n(30, 38), n(40, 38))
        val fixed = NoteCleanup.fixOctaveSpikes(line)
        assertEquals(listOf(38, 38, 38, 38, 38), fixed.map { it.midi })
        // Une montée réelle n'est pas touchée.
        val climb = listOf(n(0, 38), n(10, 43), n(20, 50), n(30, 55))
        assertEquals(climb.map { it.midi }, NoteCleanup.fixOctaveSpikes(climb).map { it.midi })
        // Un grand saut vers une autre région, sans retour, non plus.
        val jump = listOf(n(0, 38), n(10, 38), n(20, 50), n(30, 50))
        assertEquals(jump.map { it.midi }, NoteCleanup.fixOctaveSpikes(jump).map { it.midi })
    }

    @Test fun `un tempo double est ramene a une plage plausible`() {
        for ((bpm, expected) in listOf(186.0 to 93.0, 170.0 to 85.0, 66.0 to 132.0)) {
            val down = 0.2
            val est = TempoEstimator.estimate(clickTrack(bpm, 45.0, down), sr)!!
            assertEquals("tempo replié pour $bpm", expected, est.bpm, 0.6)
        }
    }

    // ───────── Avec le vrai modèle ─────────

    @Test fun `ligne de basse synthetique transcrite par le vrai modele`() {
        assumeTrue("modèle absent : $modelPath", File(modelPath).exists())
        // 100 BPM, croches (0,3 s) : Mi, Mi, Sol, La, Si, La, Sol, Mi (octave grave de la basse).
        val line = listOf(28, 28, 31, 33, 35, 33, 31, 28, 40, 38, 36, 33, 31, 33, 35, 28)
        val audio = FloatArray(sr * 8)
        line.forEachIndexed { i, m -> pluck(audio, m, 0.5 + i * 0.3, 0.27) }

        val t0 = System.nanoTime()
        val post = OrtNoteModel(modelPath).use { model -> Transcriber.run(audio, model) }.quantized()
        val ms = (System.nanoTime() - t0) / 1_000_000
        val raw = NoteExtraction.extract(post, Detection.params(Instrument.BASS, Sensitivity.NORMAL))
        val clean = Detection.notes(post, Instrument.BASS, Sensitivity.NORMAL)
        for (sens in Sensitivity.entries) {
            val c = Detection.notes(post, Instrument.BASS, sens)
            var f = 0
            line.forEachIndexed { i, m -> if (c.any { it.midi == m && abs(it.startSeconds - (0.5 + i * 0.3)) < 0.12 }) f++ }
            println("Sensibilité ${sens.label} : ${c.size} notes, $f/${line.size} retrouvées, ${c.size - f} en trop")
        }
        println("Basse synthétique : ${post.frames} images en $ms ms ; brut ${raw.size} notes, nettoyé ${clean.size}")
        for (n in clean) println("  ${PitchNames.name(n.midi)} (${n.midi}) %.2f s → %.2f s amp %.2f attaque %.2f".format(n.startSeconds, n.endSeconds, n.amplitude, n.onset))
        for (n in raw.filter { it !in clean }) println("  [rejetée] ${PitchNames.name(n.midi)} %.2f s amp %.2f".format(n.startSeconds, n.amplitude))

        // Quelles notes attendues sont retrouvées (bonne hauteur, début à ±60 ms) ?
        var found = 0
        line.forEachIndexed { i, m ->
            val t = 0.5 + i * 0.3
            if (clean.any { it.midi == m && abs(it.startSeconds - t) < 0.06 }) found++
        }
        println("Notes retrouvées : $found / ${line.size} ; notes en trop : ${clean.size - found}")
        assertTrue("trop peu de notes retrouvées : $found / ${line.size}", found >= line.size * 0.7)
        // Sorties compactées : un rechargement depuis le cache redonne exactement les mêmes notes.
        val again = Posteriors.fromBytes(post.toBytes())!!
        assertEquals(clean.map { it.midi to it.startFrame }, Detection.notes(again, Instrument.BASS, Sensitivity.NORMAL).map { it.midi to it.startFrame })
    }

    @Test fun `accords de guitare synthetiques transcrits par le vrai modele`() {
        assumeTrue("modèle absent : $modelPath", File(modelPath).exists())
        val audio = FloatArray(sr * 6)
        val chords = listOf(listOf(52, 59, 64, 67, 71, 76), listOf(57, 64, 69, 73, 76), listOf(55, 62, 67, 71, 74, 79), listOf(50, 57, 62, 66, 69))
        chords.forEachIndexed { i, c -> c.forEach { pluck(audio, it, 0.4 + i * 1.2, 1.1, 0.25) } }
        val post = OrtNoteModel(modelPath).use { Transcriber.run(audio, it) }.quantized()
        val notes = Detection.notes(post, Instrument.GUITAR, Sensitivity.NORMAL)
        var expected = 0
        var found = 0
        chords.forEachIndexed { i, c -> c.forEach { m ->
            expected++
            if (notes.any { it.midi == m && abs(it.startSeconds - (0.4 + i * 1.2)) < 0.1 }) found++
        } }
        println("Accords : $found / $expected notes retrouvées, ${notes.size} détectées au total")
        assertTrue("accords : $found / $expected", found >= expected * 0.6)
    }
}
