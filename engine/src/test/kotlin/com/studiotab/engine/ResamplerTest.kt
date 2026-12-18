package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class ResamplerTest {

    private fun resample(input: FloatArray, inRate: Int, outRate: Int, block: Int = 4096): FloatArray {
        val r = StreamResampler(inRate, outRate)
        val out = ArrayList<Float>()
        var p = 0
        while (p < input.size) {
            val n = minOf(block, input.size - p)
            r.process(input.copyOfRange(p, p + n), n) { a, c -> for (i in 0 until c) out += a[i] }
            p += n
        }
        r.finish { a, c -> for (i in 0 until c) out += a[i] }
        return out.toFloatArray()
    }

    private fun sine(freq: Double, rate: Int, seconds: Double) =
        FloatArray((rate * seconds).toInt()) { (0.5 * sin(2 * PI * freq * it / rate)).toFloat() }

    private fun rms(a: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += a[i] * a[i]
        return sqrt(s / (to - from))
    }

    private fun check(inRate: Int, freq: Double) {
        val input = sine(freq, inRate, 2.0)
        val out = resample(input, inRate, 44100)
        val expected = Math.ceil(input.size * 44100.0 / inRate).toInt()
        assertEquals("longueur $inRate→44100", expected, out.size)
        // Comparaison avec la sinusoïde idéale, hors bords.
        var maxErr = 0.0
        for (n in 2000 until out.size - 2000) {
            val ideal = 0.5 * sin(2 * PI * freq * n / 44100)
            maxErr = maxOf(maxErr, abs(out[n] - ideal))
        }
        assertTrue("erreur max $maxErr pour $inRate Hz", maxErr < 2e-3)
    }

    @Test fun `48000 vers 44100`() = check(48000, 1000.0)
    @Test fun `96000 vers 44100`() = check(96000, 5000.0)
    @Test fun `88200 vers 44100`() = check(88200, 3000.0)
    @Test fun `32000 vers 44100`() = check(32000, 1500.0)
    @Test fun `22050 vers 44100`() = check(22050, 800.0)

    @Test fun `meme frequence = pas de changement`() {
        val input = sine(440.0, 44100, 0.5)
        val out = resample(input, 44100, 44100)
        assertEquals(input.size, out.size)
        for (i in input.indices) assertEquals(input[i], out[i], 0f)
    }

    @Test fun `resultat independant de la taille des blocs`() {
        val input = sine(1234.0, 48000, 1.0)
        val a = resample(input, 48000, 44100, block = 1000)
        val b = resample(input, 48000, 44100, block = 7777)
        assertEquals(a.size, b.size)
        for (i in a.indices) assertEquals(a[i], b[i], 1e-5f)
    }

    @Test fun `les frequences au dela de la bande sont attenuees (anti-repliement)`() {
        // 30 kHz échantillonné à 96 kHz → ne doit pas se replier dans la bande 0-22 kHz.
        val out = resample(sine(30000.0, 96000, 1.0), 96000, 44100)
        assertTrue("rms=${rms(out, 3000, out.size - 3000)}", rms(out, 3000, out.size - 3000) < 0.01)
    }
}
