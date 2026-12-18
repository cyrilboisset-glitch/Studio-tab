package com.studiotab.engine.sim

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Signaux de test et de calibrage : notes pincées synthétiques (harmoniques en 1/k, extinction exponentielle). */
object TestSignals {
    val GUITAR_NOTES = doubleArrayOf(110.0, 146.83, 164.81, 220.0, 196.0, 130.81)
    val BASS_NOTES = doubleArrayOf(41.2, 55.0, 49.0, 73.4, 61.7, 82.4)

    /**
     * Suite de notes pincées, normalisée à [rms] (0,1 ≈ −20 dBFS).
     * [noteSeconds] est l'espacement des attaques ; chaque note s'éteint avec une constante de [decaySeconds].
     */
    fun plucks(
        sampleRate: Int,
        seconds: Double,
        notes: DoubleArray = GUITAR_NOTES,
        noteSeconds: Double = 0.6,
        decaySeconds: Double = 0.35,
        rms: Double = 0.1,
    ): FloatArray {
        val n = (seconds * sampleRate).toInt()
        val out = FloatArray(n)
        var idx = 0
        var start = 0.0
        while (start < seconds) {
            val f = notes[idx % notes.size]
            val s0 = (start * sampleRate).toInt()
            val len = minOf(n - s0, (noteSeconds * sampleRate * 1.6).toInt())
            for (i in 0 until len) {
                val t = i.toDouble() / sampleRate
                val env = exp(-t / decaySeconds) * (1.0 - exp(-t / 0.002))
                var v = 0.0
                var k = 1
                while (k <= 10 && f * k < sampleRate * 0.45) {
                    v += sin(2.0 * PI * f * k * t + k) / k
                    k++
                }
                out[s0 + i] += (v * env).toFloat()
            }
            start += noteSeconds
            idx++
        }
        var e = 0.0
        for (v in out) e += v * v
        val cur = sqrt(e / out.size.coerceAtLeast(1))
        if (cur > 0) for (i in out.indices) out[i] = (out[i] * rms / cur).toFloat()
        return out
    }

    fun rms(x: FloatArray, from: Int = 0, to: Int = x.size): Double {
        var e = 0.0
        for (i in from until to) e += x[i].toDouble() * x[i]
        return sqrt(e / (to - from).coerceAtLeast(1))
    }
}
