package com.studiotab.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Rééchantillonneur mono en flux (sinc fenêtré, rapport rationnel L/M). Un exemplaire par canal.
 * Le modèle exige du 44,1 kHz : les fichiers en 48 kHz, 96 kHz, 32 kHz, etc. passent par ici.
 */
class StreamResampler(private val inRate: Int, private val outRate: Int) {
    private val g = gcd(inRate, outRate)
    private val up = outRate / g // L
    private val down = inRate / g // M
    private val passThrough = inRate == outRate

    private val cutoff = min(1.0, outRate.toDouble() / inRate) * 0.95
    private val half = ceilDiv(HALF_ZERO_CROSSINGS, cutoff) // demi-largeur du filtre, en échantillons d'entrée
    private val taps = 2 * half
    private val table: Array<FloatArray>? = if (passThrough) null else buildTable()

    private var pending = FloatArray(0)
    private var pendingLen = 0
    private var firstPending = 0L // indice absolu (entrée) de pending[0]
    private var nextOut = 0L // prochain indice de sortie
    private var totalIn = 0L

    private fun buildTable(): Array<FloatArray> = Array(up) { phase ->
        val row = FloatArray(taps)
        val frac = phase.toDouble() / up
        var sum = 0.0
        for (k in 0 until taps) {
            val offset = (k - half + 1) - frac // position de l'échantillon par rapport au point de sortie
            val x = offset * cutoff
            val sinc = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)
            val t = offset / half
            val window = if (abs(t) >= 1.0) 0.0 else 0.5 * (1 + cos(PI * t)) // Hann
            val v = cutoff * sinc * window
            row[k] = v.toFloat()
            sum += v
        }
        for (k in 0 until taps) row[k] = (row[k] / sum).toFloat() // gain continu = 1
        row
    }

    /** Traite [count] échantillons ; les échantillons de sortie sont remis à [emit]. */
    fun process(input: FloatArray, count: Int, emit: (FloatArray, Int) -> Unit) {
        if (passThrough) {
            totalIn += count
            emit(input, count)
            return
        }
        append(input, count)
        totalIn += count
        produce(final = false, emit = emit)
    }

    /** Vide le filtre en fin de flux. */
    fun finish(emit: (FloatArray, Int) -> Unit) {
        if (passThrough) return
        append(FloatArray(taps + 2), taps + 2) // silence pour sortir les derniers échantillons
        produce(final = true, emit = emit)
    }

    private fun append(input: FloatArray, count: Int) {
        if (pendingLen + count > pending.size) pending = pending.copyOf(max(pending.size * 2, pendingLen + count))
        System.arraycopy(input, 0, pending, pendingLen, count)
        pendingLen += count
    }

    private fun produce(final: Boolean, emit: (FloatArray, Int) -> Unit) {
        val table = table ?: return
        val endIn = firstPending + pendingLen
        val expectedTotal = (totalIn * up + down - 1) / down // nombre exact d'échantillons de sortie attendus
        val out = FloatArray(OUT_BLOCK)
        var n = 0
        while (true) {
            val pos = nextOut * down // position de sortie, en unités de 1/up d'entrée
            val base = pos / up
            val phase = (pos % up).toInt()
            val lastNeeded = base + half // dernier échantillon d'entrée utilisé
            if (lastNeeded >= endIn) break
            if (final && nextOut >= expectedTotal) break
            val row = table[phase]
            var acc = 0f
            val startIdx = base - half + 1
            for (k in 0 until taps) {
                val idx = startIdx + k
                if (idx >= firstPending) acc += row[k] * pending[(idx - firstPending).toInt()]
            }
            out[n++] = acc
            nextOut++
            if (n == OUT_BLOCK) {
                emit(out, n)
                n = 0
            }
        }
        if (n > 0) emit(out, n)
        // Oublie ce qui ne servira plus.
        val keepFrom = max(firstPending, (nextOut * down) / up - half + 1)
        val drop = (keepFrom - firstPending).toInt()
        if (drop > 0) {
            System.arraycopy(pending, drop, pending, 0, pendingLen - drop)
            pendingLen -= drop
            firstPending += drop
        }
    }

    private companion object {
        const val HALF_ZERO_CROSSINGS = 16
        const val OUT_BLOCK = 16_384

        fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
        fun ceilDiv(zeroCrossings: Int, cutoff: Double): Int = kotlin.math.ceil(zeroCrossings / cutoff).toInt()
    }
}
