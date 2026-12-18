package com.studiotab.engine.sim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal fun dbToLin(db: Double): Double = 10.0.pow(db / 20.0)

/** tanh rapide (fraction rationnelle, erreur < 2 %), saturée proprement au-delà de ±3. */
internal fun fastTanh(x: Float): Float {
    if (x > 3f) return 1f
    if (x < -3f) return -1f
    val x2 = x * x
    return x * (27f + x2) / (27f + 9f * x2)
}

/** Filtre biquad (forme directe transposée II), coefficients « Audio EQ Cookbook ». */
internal class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Float): Float {
        val xd = x.toDouble()
        val y = b0 * xd + z1
        z1 = b1 * xd - a1 * y + z2
        z2 = b2 * xd - a2 * y
        // Évite les nombres dénormalisés, lents sur certains processeurs.
        if (abs(z1) < 1e-24) z1 = 0.0
        if (abs(z2) < 1e-24) z2 = 0.0
        return y.toFloat()
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    fun passThrough() = set(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

    private fun set(nb0: Double, nb1: Double, nb2: Double, a0: Double, na1: Double, na2: Double) {
        b0 = nb0 / a0; b1 = nb1 / a0; b2 = nb2 / a0; a1 = na1 / a0; a2 = na2 / a0
    }

    private fun w0(sr: Double, f: Double) = 2.0 * PI * f.coerceIn(10.0, sr * 0.45) / sr

    fun lowpass(sr: Double, f: Double, q: Double = 0.7071) {
        val w = w0(sr, f); val c = cos(w); val al = sin(w) / (2 * q)
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al)
    }

    fun highpass(sr: Double, f: Double, q: Double = 0.7071) {
        val w = w0(sr, f); val c = cos(w); val al = sin(w) / (2 * q)
        set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
    }

    /** Passe-bande à gain de crête constant (0 dB). */
    fun bandpass(sr: Double, f: Double, q: Double) {
        val w = w0(sr, f); val c = cos(w); val al = sin(w) / (2 * q)
        set(al, 0.0, -al, 1 + al, -2 * c, 1 - al)
    }

    fun peaking(sr: Double, f: Double, q: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w = w0(sr, f); val c = cos(w); val al = sin(w) / (2 * q)
        set(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
    }

    fun lowShelf(sr: Double, f: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w = w0(sr, f); val c = cos(w); val s = sin(w)
        val beta = 2.0 * sqrt(a) * s / sqrt(2.0)
        set(
            a * ((a + 1) - (a - 1) * c + beta), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - beta),
            (a + 1) + (a - 1) * c + beta, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - beta,
        )
    }

    fun highShelf(sr: Double, f: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w = w0(sr, f); val c = cos(w); val s = sin(w)
        val beta = 2.0 * sqrt(a) * s / sqrt(2.0)
        set(
            a * ((a + 1) + (a - 1) * c + beta), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - beta),
            (a + 1) - (a - 1) * c + beta, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - beta,
        )
    }

    /** Passe-tout du premier ordre : [f] est la fréquence où la phase vaut 90°. */
    fun allpass1(sr: Double, f: Double) {
        val t = kotlin.math.tan(PI * f.coerceIn(10.0, sr * 0.45) / sr)
        val k = (t - 1) / (t + 1)
        set(k, 1.0, 0.0, 1.0, k, 0.0)
    }
}

/** Suréchantillonnage ×2 (interpolation linéaire) puis filtre passe-bas avant retour à la cadence d'origine. */
internal class Oversampler2x(sr: Double) {
    private var prev = 0f
    private val lp1 = Biquad()
    private val lp2 = Biquad()

    init {
        val fs2 = sr * 2
        lp1.lowpass(fs2, sr * 0.42, 0.5412)
        lp2.lowpass(fs2, sr * 0.42, 1.3066)
    }

    inline fun process(x: Float, f: (Float) -> Float): Float {
        val mid = 0.5f * (last() + x)
        val a = f(mid)
        val b = f(x)
        setLast(x)
        down(a)
        return down(b)
    }

    fun last() = prev
    fun setLast(v: Float) { prev = v }
    fun down(v: Float): Float = lp2.process(lp1.process(v))
    fun reset() { prev = 0f; lp1.reset(); lp2.reset() }
}

/** Ligne à retard circulaire, lecture fractionnaire (interpolation linéaire). */
internal class DelayLine(maxSamples: Int) {
    private val size = Integer.highestOneBit(maxSamples + 4) * 2
    private val mask = size - 1
    private val buf = FloatArray(size)
    private var w = 0

    fun write(x: Float) { buf[w] = x; w = (w + 1) and mask }

    /** Échantillon écrit il y a [delay] échantillons (1 = le dernier). */
    fun read(delay: Double): Float {
        val d = delay.coerceIn(1.0, (size - 4).toDouble())
        val i = d.toInt()
        val f = (d - i).toFloat()
        val a = buf[(w - i) and mask]
        val b = buf[(w - i - 1) and mask]
        return a + (b - a) * f
    }

    fun clear() { buf.fill(0f) }
}

/** Oscillateur sinusoïdal bas fréquence, de −1 à 1. */
internal class Lfo(private val sr: Double) {
    private var phase = 0.0
    var rateHz = 1.0

    fun next(): Float {
        phase += rateHz / sr
        if (phase >= 1.0) phase -= 1.0
        return sin(2.0 * PI * phase).toFloat()
    }

    fun setPhase(p: Double) { phase = p - kotlin.math.floor(p) }
}

/** Réglage lu dans un module du Plug Pro, par nom de paramètre. */
internal class Params(val effect: com.studiotab.engine.plugpro.EffectDef, val values: IntArray) {
    private fun index(names: Array<out String>): Int {
        for (n in names) {
            val i = effect.params.indexOfFirst { it.name.equals(n, ignoreCase = true) }
            if (i >= 0) return i
        }
        return -1
    }

    fun has(vararg names: String) = index(names) >= 0

    /** Valeur brute 0..100 du premier paramètre trouvé, sinon [default]. */
    fun raw(vararg names: String, default: Int = 50): Double {
        val i = index(names)
        return if (i >= 0) values[i].toDouble() else default.toDouble()
    }

    fun norm(vararg names: String, default: Int = 50): Double = raw(*names, default = default) / 100.0

    /** Valeur « humaine » (Hz, dB, secondes) d'un paramètre. */
    fun human(name: String, default: Double = 0.0): Double {
        val i = index(arrayOf(name))
        if (i < 0) return default
        return com.studiotab.engine.plugpro.PlugProValues.toHuman(effect.params[i].kind, values[i])
    }

    fun humanByIndex(i: Int): Double =
        com.studiotab.engine.plugpro.PlugProValues.toHuman(effect.params[i].kind, values[i])
}

internal fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
internal fun expMap(lo: Double, hi: Double, t: Double) = lo * (hi / lo).pow(t.coerceIn(0.0, 1.0))
internal fun clampF(x: Float, lo: Float, hi: Float) = max(lo, min(hi, x))
