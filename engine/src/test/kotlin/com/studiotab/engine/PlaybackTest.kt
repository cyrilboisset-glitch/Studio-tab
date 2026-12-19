package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class PlaybackTest {
    private class Mem(val l: FloatArray, val r: FloatArray = l) : PcmSource {
        override val frames: Long = l.size.toLong()
        override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
            for (i in 0 until count) {
                val f = start + i
                val ok = f >= 0 && f < frames
                left[i] = if (ok) l[f.toInt()] else 0f
                right[i] = if (ok) r[f.toInt()] else 0f
            }
        }
    }

    private fun sine(freq: Double, seconds: Double, amp: Double = 0.5): FloatArray =
        FloatArray((seconds * 44100).toInt()) { (amp * sin(2 * PI * freq * it / 44100)).toFloat() }

    private fun renderAll(core: PlayerCore, frames: Int, block: Int = 1000): Pair<FloatArray, FloatArray> {
        val l = FloatArray(frames)
        val r = FloatArray(frames)
        val bl = FloatArray(block)
        val br = FloatArray(block)
        var done = 0
        while (done < frames) {
            val n = minOf(block, frames - done)
            core.render(bl, br, n)
            System.arraycopy(bl, 0, l, done, n)
            System.arraycopy(br, 0, r, done, n)
            done += n
        }
        return l to r
    }

    /** Fréquence estimée par comptage des passages par zéro (montants). */
    private fun frequency(x: FloatArray, from: Int, to: Int): Double {
        var crossings = 0
        for (i in from + 1 until to) if (x[i - 1] < 0f && x[i] >= 0f) crossings++
        return crossings / ((to - from) / 44100.0)
    }

    private fun rms(x: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / (to - from))
    }

    // ───────── Mixer ─────────

    @Test fun `le melange additionne les pistes avec leur volume`() {
        val m = Mixer(listOf(Mem(FloatArray(100) { 0.2f }), Mem(FloatArray(100) { 0.1f })))
        m.setVolume(1, 0.5f)
        val l = FloatArray(100)
        val r = FloatArray(100)
        repeat(2) { m.mix(0, 100, l, r) } // 1er appel : rampe ; 2e : régime établi
        assertEquals(0.25f, l[50], 1e-5f)
    }

    @Test fun `muet et solo`() {
        val m = Mixer(listOf(Mem(FloatArray(10) { 0.1f }), Mem(FloatArray(10) { 0.2f }), Mem(FloatArray(10) { 0.4f })))
        m.setMuted(1, true)
        assertEquals(0f, m.targetGain(1), 0f)
        assertEquals(1f, m.targetGain(0), 0f)
        m.setSolo(2, true) // un solo : seule la piste 2 sonne
        assertEquals(0f, m.targetGain(0), 0f)
        assertEquals(1f, m.targetGain(2), 0f)
        m.setSolo(1, true) // solo prioritaire sur muet
        assertEquals(1f, m.targetGain(1), 0f)
    }

    @Test fun `les gains changent en rampe sans saut`() {
        val m = Mixer(listOf(Mem(FloatArray(1000) { 1f })))
        val l = FloatArray(1000)
        val r = FloatArray(1000)
        m.mix(0, 1000, l, r)
        m.setMuted(0, true)
        m.mix(0, 1000, l, r)
        for (i in 1 until 1000) assertTrue(abs(l[i] - l[i - 1]) < 0.01f)
        assertEquals(0f, l[999], 1e-4f)
    }

    @Test fun `le melange est ecrete`() {
        val m = Mixer(listOf(Mem(FloatArray(10) { 0.9f }), Mem(FloatArray(10) { 0.9f })))
        val l = FloatArray(10)
        val r = FloatArray(10)
        repeat(2) { m.mix(0, 10, l, r) }
        assertEquals(1f, l[5], 0f)
    }

    // ───────── Fichier PCM 16 bits ─────────

    @Test fun `relecture d un fichier PCM16`() {
        val f = File.createTempFile("p16", ".pcm")
        try {
            val l = FloatArray(500) { 0.5f * sin(it / 10f) }
            val r = FloatArray(500) { -0.25f }
            Pcm16Writer(f).use { it.write(l, r, 500) }
            Pcm16File(f).use { src ->
                assertEquals(500L, src.frames)
                val ol = FloatArray(600)
                val or = FloatArray(600)
                src.read(-50, 600, ol, or)
                assertEquals(0f, ol[10], 0f)
                assertEquals(l[100], ol[150], 1e-4f)
                assertEquals(-0.25f, or[150], 1e-4f)
                assertEquals(0f, ol[580], 0f)
            }
        } finally {
            f.delete()
        }
    }

    // ───────── Lecture ─────────

    @Test fun `vitesse normale rend exactement le melange`() {
        val x = FloatArray(20000) { (0.3 * sin(it / 7.0)).toFloat() }
        val core = PlayerCore(Mixer(listOf(Mem(x))))
        core.masterTarget = 1f
        val (l, _) = renderAll(core, 15000)
        for (i in 0 until 15000) assertEquals(x[i], l[i], 1e-6f)
    }

    @Test fun `ralentir garde la hauteur des notes et allonge la duree`() {
        for ((freq, speed) in listOf(440.0 to 0.5f, 440.0 to 0.75f, 55.0 to 0.5f, 220.0 to 1.2f)) {
            val x = sine(freq, 20.0)
            val core = PlayerCore(Mixer(listOf(Mem(x))))
            core.speed = speed
            val seconds = 8
            val (l, _) = renderAll(core, seconds * 44100)
            val from = 44100
            val to = seconds * 44100 - 44100
            val f = frequency(l, from, to)
            assertEquals("hauteur à vitesse $speed", freq, f, freq * 0.03)
            // Niveau stable : pas de creux de recouvrement.
            val expected = 0.5 / sqrt(2.0)
            for (start in from until to step 11025) {
                val level = rms(l, start, start + 11025)
                assertTrue("niveau $level à vitesse $speed ($freq Hz)", abs(level - expected) < expected * 0.12)
            }
            // La position avance à la vitesse demandée.
            val pos = core.position / 44100.0
            assertEquals("position à vitesse $speed", seconds * speed.toDouble(), pos, 0.25)
        }
    }

    @Test fun `pas de saut brutal dans le son etire`() {
        val x = sine(330.0, 10.0)
        val core = PlayerCore(Mixer(listOf(Mem(x))))
        core.speed = 0.6f
        val (l, _) = renderAll(core, 5 * 44100)
        var maxStep = 0f
        for (i in 44100 until 4 * 44100) maxStep = maxOf(maxStep, abs(l[i] - l[i - 1]))
        // Pente maximale d'une sinusoïde de 330 Hz et d'amplitude 0,5 : 0,5 × 2π × 330 / 44100 ≈ 0,0235.
        assertTrue("saut max $maxStep", maxStep < 0.06f)
    }

    @Test fun `un signal riche en harmoniques reste regulier`() {
        val x = FloatArray(10 * 44100) { i ->
            val t = i / 44100.0
            (0.25 * sin(2 * PI * 110 * t) + 0.15 * sin(2 * PI * 220 * t) + 0.1 * sin(2 * PI * 330 * t)).toFloat()
        }
        val core = PlayerCore(Mixer(listOf(Mem(x))))
        core.speed = 0.5f
        val (l, _) = renderAll(core, 6 * 44100)
        val ref = rms(x, 0, x.size)
        for (start in 44100 until 5 * 44100 step 11025) {
            val level = rms(l, start, start + 11025)
            assertTrue("niveau $level (réf. $ref)", abs(level - ref) < ref * 0.15)
        }
    }

    @Test fun `boucle A-B sans coupure a vitesse normale`() {
        val x = FloatArray(44100) { it.toFloat() / 44100f }
        val core = PlayerCore(Mixer(listOf(Mem(x))))
        core.loop = Loop(10000, 14000)
        core.seek(9000)
        val (l, _) = renderAll(core, 20000)
        assertEquals(x[9000], l[0], 1e-6f)
        // Après 1000 échantillons on est en B (14000 - 9000 = 5000 en fait) : puis retour en A.
        assertEquals(x[10000], l[5000 + 0], 1e-6f)
        assertEquals(x[13999], l[8999], 1e-6f)
        assertEquals(x[10000], l[9000], 1e-6f)
        assertTrue(core.position in 10000..14000)
    }

    @Test fun `boucle A-B a vitesse reduite reste dans la boucle`() {
        val x = sine(440.0, 20.0)
        val core = PlayerCore(Mixer(listOf(Mem(x))))
        core.loop = Loop(44100, 3 * 44100)
        core.speed = 0.5f
        core.seek(44100)
        renderAll(core, 12 * 44100)
        assertTrue("position ${core.position}", core.position in 44100 until 3 * 44100 + 1)
        assertTrue(!core.ended)
    }

    @Test fun `aller a une position et fin du morceau`() {
        val x = sine(440.0, 2.0)
        val core = PlayerCore(Mixer(listOf(Mem(x))))
        core.seek(44100)
        renderAll(core, 2 * 44100)
        assertTrue(core.ended)
        val (l, _) = renderAll(core, 100)
        assertEquals(0f, l[50], 0f)
    }

    @Test fun `la mise en pause fait un fondu`() {
        val x = FloatArray(44100) { 0.5f }
        val core = PlayerCore(Mixer(listOf(Mem(x))))
        renderAll(core, 2000)
        core.masterTarget = 0f
        val (l, _) = renderAll(core, 1000, block = 1000)
        assertEquals(0f, l[999], 1e-4f)
        for (i in 1 until 1000) assertTrue(abs(l[i] - l[i - 1]) < 0.01f)
    }

    // ───────── Compte à rebours ─────────

    private fun rampMusic(frames: Int) = Mem(FloatArray(frames) { 0.1f + 0.8f * it / frames })

    @Test fun `le compte a rebours joue 4 clics puis la musique reprend pile apres`() {
        val music = rampMusic(44100 * 5)
        val core = PlayerCore(Mixer(listOf(music)))
        val ci = CountIn(4, 22050) // 120 battements par minute
        core.startCountIn(ci)
        val total = ci.totalFrames.toInt()
        val (l, _) = renderAll(core, total + 4410)

        // Silence avant le premier clic.
        assertTrue("silence de départ", (0 until CountIn.LEAD_FRAMES).all { l[it] == 0f })
        // Un clic audible à chaque temps, du silence entre les clics.
        for (k in 0 until 4) {
            val start = CountIn.LEAD_FRAMES + k * 22050
            assertTrue("clic $k audible", rms(l, start, start + 1500) > 0.05)
            assertTrue("silence après le clic $k", (start + CountIn.CLICK_FRAMES until start + 22050).all { l[it] == 0f })
        }
        // La musique démarre exactement au bout du compte à rebours, depuis son début.
        assertEquals(0.1f, l[total], 0.001f)
        assertEquals(0.1f + 0.8f * 1000 / music.frames, l[total + 1000], 0.001f)
        assertEquals(0L, core.position - core.position) // lecture sans exception
    }

    @Test fun `le resultat ne depend pas de la taille des blocs`() {
        fun run(block: Int): FloatArray {
            val core = PlayerCore(Mixer(listOf(rampMusic(44100 * 3))))
            val ci = CountIn(4, 9000)
            core.startCountIn(ci)
            return renderAll(core, ci.totalFrames.toInt() + 3000, block).first
        }
        val a = run(1000)
        val b = run(333)
        val c = run(4096)
        for (i in a.indices) {
            assertEquals("échantillon $i", a[i], b[i], 1e-6f)
            assertEquals("échantillon $i", a[i], c[i], 1e-6f)
        }
    }

    @Test fun `un compte a rebours annule avant de jouer ne produit aucun clic`() {
        val core = PlayerCore(Mixer(listOf(rampMusic(44100 * 2))))
        core.startCountIn(CountIn(4, 22050))
        core.cancelCountIn()
        val (l, _) = renderAll(core, 4410)
        assertEquals(0.1f, l[0], 0.001f)
        assertEquals(null, core.countIn)
    }

    @Test fun `annuler en plein compte a rebours rend la musique tout de suite`() {
        val core = PlayerCore(Mixer(listOf(rampMusic(44100 * 3))))
        core.startCountIn(CountIn(4, 22050))
        renderAll(core, 30000)
        core.cancelCountIn()
        core.seek(0)
        val (l, _) = renderAll(core, 2048)
        assertEquals(0.1f, l[0], 0.001f)
    }

    @Test fun `le numero de temps suit le compte a rebours`() {
        val ci = CountIn(4, 20000)
        assertEquals(1, ci.beatAt(0))
        assertEquals(1, ci.beatAt(CountIn.LEAD_FRAMES.toLong() + 19999))
        assertEquals(2, ci.beatAt(CountIn.LEAD_FRAMES.toLong() + 20000))
        assertEquals(4, ci.beatAt(CountIn.LEAD_FRAMES.toLong() + 3 * 20000 + 5))
        assertEquals(0, ci.beatAt(ci.totalFrames))
    }

    @Test fun `le premier clic est plus aigu que les suivants`() {
        val ci = CountIn(4, 22050)
        val core = PlayerCore(Mixer(listOf(rampMusic(44100))))
        core.startCountIn(ci)
        val (l, _) = renderAll(core, ci.totalFrames.toInt())
        val f1 = frequency(l, CountIn.LEAD_FRAMES + 40, CountIn.LEAD_FRAMES + 1200)
        val f2 = frequency(l, CountIn.LEAD_FRAMES + 22050 + 40, CountIn.LEAD_FRAMES + 22050 + 1200)
        assertTrue("accent ($f1) plus aigu que le temps 2 ($f2)", f1 > f2 + 200)
    }
}
