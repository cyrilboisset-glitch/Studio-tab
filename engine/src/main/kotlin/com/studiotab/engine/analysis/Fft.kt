package com.studiotab.engine.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** FFT radix-2 en place, pour une taille fixe (puissance de 2). Réutilisable, non thread-safe. */
class Fft(val size: Int) {
    private val cosT = DoubleArray(size / 2)
    private val sinT = DoubleArray(size / 2)
    private val rev = IntArray(size)

    init {
        require(size >= 2 && size and (size - 1) == 0) { "La taille doit être une puissance de 2 : $size" }
        for (i in 0 until size / 2) {
            cosT[i] = cos(2 * PI * i / size)
            sinT[i] = -sin(2 * PI * i / size)
        }
        val bits = Integer.numberOfTrailingZeros(size)
        for (i in 0 until size) rev[i] = Integer.reverse(i) ushr (32 - bits)
    }

    fun forward(re: DoubleArray, im: DoubleArray) = transform(re, im, inverse = false)

    fun inverse(re: DoubleArray, im: DoubleArray) {
        transform(re, im, inverse = true)
        for (i in 0 until size) {
            re[i] /= size
            im[i] /= size
        }
    }

    private fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        for (i in 0 until size) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= size) {
            val half = len / 2
            val step = size / len
            var start = 0
            while (start < size) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosT[k]
                    val wi = if (inverse) -sinT[k] else sinT[k]
                    val xr = re[j + half] * wr - im[j + half] * wi
                    val xi = re[j + half] * wi + im[j + half] * wr
                    re[j + half] = re[j] - xr
                    im[j + half] = im[j] - xi
                    re[j] += xr
                    im[j] += xi
                    k += step
                }
                start += len
            }
            len = len shl 1
        }
    }

    companion object {
        fun nextPow2(n: Int): Int {
            var p = 2
            while (p < n) p = p shl 1
            return p
        }
    }
}
