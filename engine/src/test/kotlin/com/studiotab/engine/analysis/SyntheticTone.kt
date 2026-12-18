package com.studiotab.engine.analysis

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tanh

/** Signaux de test aux réglages connus : notes pincées, saturation, réverbération, delay, égalisation. */
object SyntheticTone {
    const val SR = 44100

    private fun pluck(rnd: Random, f0: Double, dur: Double): DoubleArray {
        val n = (dur * SR).toInt()
        val x = DoubleArray(n)
        var h = 1
        while (f0 * h < SR / 2.2 && h < 24) {
            val phase = rnd.nextDouble() * 2 * PI
            for (i in 0 until n) {
                val t = i.toDouble() / SR
                x[i] += (1.0 / Math.pow(h.toDouble(), 1.1)) * exp(-t * (1.5 + 0.35 * h)) * sin(2 * PI * f0 * h * t + phase)
            }
            h++
        }
        for (i in 0 until minOf(n, (0.004 * SR).toInt())) x[i] *= i / (0.004 * SR)
        return x
    }

    /** Notes isolées, étouffées net à la fin, séparées par des silences : les queues viennent alors des effets. */
    fun mutedPhrase(kind: Instrument, seconds: Int = 40, seed: Long = 7): DoubleArray {
        val rnd = Random(seed)
        val out = DoubleArray(seconds * SR)
        val base = if (kind == Instrument.GUITAR) 82.4 else 41.2
        val scale = intArrayOf(0, 3, 5, 7, 10)
        var pos = 0.3
        while (pos < seconds - 3) {
            val d = 0.4 + rnd.nextDouble() * 0.5
            val octaves = rnd.nextInt(if (kind == Instrument.BASS) 2 else 3)
            val f = base * Math.pow(2.0, (scale[rnd.nextInt(scale.size)] + 12 * octaves) / 12.0)
            val seg = pluck(rnd, f, d)
            val fade = (0.015 * SR).toInt()
            for (i in 0 until fade) seg[seg.size - fade + i] *= 1.0 - i.toDouble() / fade
            val start = (pos * SR).toInt()
            for (i in seg.indices) out[start + i] += seg[i] * 0.3
            pos += d + 0.9 + rnd.nextDouble() * 0.7
        }
        return normalize(out, 0.5)
    }

    fun normalize(x: DoubleArray, peak: Double): DoubleArray {
        var m = 1e-12
        for (v in x) m = max(m, abs(v))
        return DoubleArray(x.size) { x[it] / m * peak }
    }

    fun drive(x: DoubleArray, gain: Double) = normalize(DoubleArray(x.size) { tanh(gain * x[it]) }, 0.5)

    fun reverb(x: DoubleArray, rt60: Double, mix: Double, seed: Long = 3): DoubleArray {
        val rnd = Random(seed)
        val irLen = (rt60 * SR * 1.2).toInt()
        val ir = DoubleArray(irLen) { if (it == 0) 0.0 else rnd.nextGaussian() * exp(-6.9 * it / SR / rt60) }
        var e = 0.0
        for (v in ir) e += v * v
        val norm = Math.sqrt(e)
        for (i in ir.indices) ir[i] /= norm
        val wet = convolve(x, ir)
        return DoubleArray(x.size) { (1 - mix) * x[it] + mix * wet[it] }
    }

    private fun convolve(x: DoubleArray, h: DoubleArray): DoubleArray {
        val n = Fft.nextPow2(x.size + h.size)
        val fft = Fft(n)
        val xr = DoubleArray(n); val xi = DoubleArray(n)
        val hr = DoubleArray(n); val hi = DoubleArray(n)
        x.copyInto(xr); h.copyInto(hr)
        fft.forward(xr, xi); fft.forward(hr, hi)
        for (k in 0 until n) {
            val r = xr[k] * hr[k] - xi[k] * hi[k]
            val i = xr[k] * hi[k] + xi[k] * hr[k]
            xr[k] = r; xi[k] = i
        }
        fft.inverse(xr, xi)
        return xr.copyOf(x.size)
    }

    fun delay(x: DoubleArray, ms: Int, feedback: Double, mix: Double): DoubleArray {
        val d = ms * SR / 1000
        val y = x.copyOf()
        for (i in d until x.size) y[i] += feedback * y[i - d]
        return DoubleArray(x.size) { (1 - mix) * x[it] + mix * y[it] }
    }

    /** Filtre en pente : [lowDb] sous 200 Hz, [highDb] au-dessus de 2 kHz, progressif entre les deux. */
    fun tilt(x: DoubleArray, lowDb: Double, highDb: Double): DoubleArray {
        val n = Fft.nextPow2(x.size)
        val fft = Fft(n)
        val re = DoubleArray(n); val im = DoubleArray(n)
        x.copyInto(re)
        fft.forward(re, im)
        for (k in 0..n / 2) {
            val f = max(20.0, k.toDouble() * SR / n)
            val pos = (Math.log(f / 200.0) / Math.log(10.0)).coerceIn(0.0, 1.0)
            val g = Math.pow(10.0, (lowDb + (highDb - lowDb) * pos) / 20.0)
            re[k] *= g; im[k] *= g
            if (k in 1 until n / 2) { re[n - k] *= g; im[n - k] *= g }
        }
        fft.inverse(re, im)
        return re.copyOf(x.size)
    }

    fun toFloat(x: DoubleArray) = FloatArray(x.size) { x[it].toFloat() }
}
