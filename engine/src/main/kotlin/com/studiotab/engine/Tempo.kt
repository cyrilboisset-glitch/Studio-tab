package com.studiotab.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Tempo estimé : [bpm] noires par minute. */
data class TempoEstimate(val bpm: Double)

/**
 * Estimation du tempo à partir de l'audio : force d'attaque par flux spectral, autocorrélation pour trouver le tempo,
 * puis repliement du signal sur la période pour affiner (une erreur de 0,5 % fait déjà dériver d'une seconde sur
 * 4 minutes). Hypothèse : tempo constant.
 *
 * Limite connue : la hauteur du tempo est ambiguë d'un facteur 2 (croches contre noires). Le résultat est ramené
 * dans [FOLD_MIN, FOLD_MAX) ; l'utilisateur peut le corriger dans l'appli.
 */
object TempoEstimator {
    const val SAMPLE_RATE = 22050
    private const val FFT = 1024
    private const val HOP = 512
    const val MIN_BPM = 50.0
    const val MAX_BPM = 200.0
    const val FOLD_MIN = 72.0
    const val FOLD_MAX = 150.0

    /**
     * Estime le tempo des [sources] (mélangées avec leur poids) sur les [maxSeconds] premières secondes.
     * Mélange mono, ramené à 22,05 kHz par moyenne de deux échantillons.
     */
    fun estimate(sources: List<Pair<PcmSource, Float>>, maxSeconds: Int = 240, cancelled: () -> Boolean = { false }): TempoEstimate? {
        val frames = sources.maxOfOrNull { it.first.frames } ?: return null
        val total = minOf(frames, maxSeconds.toLong() * 44100L)
        val out = FloatArray((total / 2).toInt())
        val block = 8192
        val l = FloatArray(block)
        val r = FloatArray(block)
        var pos = 0L
        while (pos < total) {
            if (cancelled()) return null
            val n = minOf(block.toLong(), total - pos).toInt()
            for ((src, w) in sources) {
                src.read(pos, n, l, r)
                for (i in 0 until n / 2) {
                    val o = (pos / 2).toInt() + i
                    if (o < out.size) out[o] += w * 0.25f * (l[2 * i] + r[2 * i] + l[2 * i + 1] + r[2 * i + 1])
                }
            }
            pos += n
        }
        return estimate(out, SAMPLE_RATE)
    }

    fun estimate(audio: FloatArray, sampleRate: Int): TempoEstimate? {
        val flux = onsetStrength(audio, sampleRate)
        if (flux.size < 200) return null
        val fps = sampleRate.toDouble() / HOP

        val ac = autocorrelation(flux, maxLag = (fps * 60 / MIN_BPM).toInt() + 2)
        if (ac[0] <= 0.0) return null

        // Tempo grossier : somme de l'autocorrélation aux multiples de la période, avec une préférence douce autour de 110.
        var bestBpm = 0.0
        var bestScore = -1.0
        var bpm = MIN_BPM
        while (bpm <= MAX_BPM) {
            val lag = fps * 60 / bpm
            var s = 0.0
            for (k in 1..4) {
                val l = lag * k
                if (l >= ac.size - 1) break
                s += valueAt(ac, l) / k.toDouble().coerceAtLeast(1.0).let { 1.0 + 0.3 * (it - 1) }
            }
            val prior = kotlin.math.exp(-0.5 * square(ln(bpm / 110.0) / 0.6))
            val score = s * (0.5 + 0.5 * prior)
            if (score > bestScore) { bestScore = score; bestBpm = bpm }
            bpm += 0.5
        }
        if (bestBpm <= 0) return null
        while (bestBpm >= FOLD_MAX) bestBpm /= 2
        while (bestBpm < FOLD_MIN) bestBpm *= 2

        // Affinage par repliement : la bonne période donne un histogramme de phase très pointu.
        var refined = bestBpm
        var refinedScore = -1.0
        var b = bestBpm - 2.0
        while (b <= bestBpm + 2.0) {
            val s = foldScore(flux, fps * 60 / b).first
            if (s > refinedScore) { refinedScore = s; refined = b }
            b += 0.05
        }
        return TempoEstimate(round2(refined))
    }

    private fun round2(v: Double) = Math.round(v * 100.0) / 100.0
    private fun square(v: Double) = v * v

    /** Hausse d'énergie (en échelle logarithmique) entre deux trames, moins sa moyenne locale. */
    fun onsetStrength(audio: FloatArray, sampleRate: Int): DoubleArray {
        val frames = (audio.size - FFT) / HOP
        if (frames <= 2) return DoubleArray(0)
        val window = DoubleArray(FFT) { 0.5 - 0.5 * cos(2 * PI * it / FFT) }
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        val bins = FFT / 2
        var prev = DoubleArray(bins)
        val flux = DoubleArray(frames)
        for (f in 0 until frames) {
            val off = f * HOP
            for (i in 0 until FFT) { re[i] = audio[off + i] * window[i]; im[i] = 0.0 }
            fft(re, im)
            val cur = DoubleArray(bins)
            var s = 0.0
            for (k in 1 until bins) {
                val m = sqrt(re[k] * re[k] + im[k] * im[k])
                cur[k] = ln(1.0 + 100.0 * m)
                val d = cur[k] - prev[k]
                if (d > 0) s += d
            }
            flux[f] = s
            prev = cur
        }
        // Soustrait la moyenne glissante (≈ 0,5 s) pour ne garder que les attaques.
        val w = (0.5 * sampleRate / HOP).toInt().coerceAtLeast(3)
        val out = DoubleArray(frames)
        var acc = 0.0
        val prefix = DoubleArray(frames + 1)
        for (i in 0 until frames) { acc += flux[i]; prefix[i + 1] = acc }
        for (i in 0 until frames) {
            val lo = max(0, i - w)
            val hi = minOf(frames, i + w + 1)
            val mean = (prefix[hi] - prefix[lo]) / (hi - lo)
            out[i] = max(0.0, flux[i] - mean)
        }
        return out
    }

    private fun autocorrelation(x: DoubleArray, maxLag: Int): DoubleArray {
        val ac = DoubleArray(maxLag)
        for (lag in 0 until maxLag) {
            var s = 0.0
            for (i in 0 until x.size - lag) s += x[i] * x[i + lag]
            ac[lag] = s / (x.size - lag)
        }
        val z = ac[0]
        if (z > 0) for (i in ac.indices) ac[i] /= z
        return ac
    }

    private fun valueAt(a: DoubleArray, pos: Double): Double {
        val i = floor(pos).toInt()
        val f = pos - i
        return a[i] * (1 - f) + a[i + 1] * f
    }

    /** Valeur maximale du signal à ± 1 trame de [pos]. */
    private fun peakNear(x: DoubleArray, pos: Double): Double {
        val c = Math.round(pos).toInt()
        var m = 0.0
        for (i in c - 1..c + 1) if (i in x.indices && x[i] > m) m = x[i]
        return m
    }

    /**
     * Replie [flux] sur une période (en trames) : renvoie (netteté de l'histogramme, phase du pic en trames).
     * La netteté vaut 1 pour un signal sans périodicité et grandit quand les attaques tombent toujours à la même phase.
     */
    private fun foldScore(flux: DoubleArray, period: Double): Pair<Double, Double> {
        val bins = 64
        val hist = DoubleArray(bins)
        for (i in flux.indices) {
            val ph = (i % period) / period
            hist[(ph * bins).toInt().coerceIn(0, bins - 1)] += flux[i]
        }
        // Lissage circulaire sur 3 cases.
        val sm = DoubleArray(bins) { (hist[(it + bins - 1) % bins] + hist[it] * 2 + hist[(it + 1) % bins]) / 4 }
        var best = 0
        var sum = 0.0
        for (i in 0 until bins) { sum += sm[i]; if (sm[i] > sm[best]) best = i }
        val mean = sum / bins
        val sharp = if (mean > 0) sm[best] / mean else 1.0
        // Phase fine : barycentre autour du pic.
        var num = 0.0
        var den = 0.0
        for (d in -1..1) {
            val v = sm[(best + d + bins) % bins]
            num += d * v
            den += v
        }
        val centre = best + if (den > 0) num / den else 0.0
        return sharp to ((centre + 0.5) / bins * period).let { if (it < 0) it + period else it }
    }

    /** Transformée de Fourier rapide (radix-2, en place). */
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang)
            val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
