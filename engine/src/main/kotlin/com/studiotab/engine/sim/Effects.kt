package com.studiotab.engine.sim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// ───────────────────────────────────────────────────────────────── Modulations

/** Chorus, vibrato et flanger : un retard court dont la durée oscille, mélangé au son d'origine. */
internal class ChorusBlock(private val sr: Double, private val name: String) : Block() {
    private val line = DelayLine((sr * 0.05).toInt())
    private val lfo = Lfo(sr)
    private var baseMs = 8.0
    private var depthMs = 3.0
    private var mix = 0.5f
    private var feedback = 0f
    private var fbSample = 0f
    private val tone = Biquad()
    private val flanger = name == "Flanger"

    override fun configure(c: ModuleConfig) {
        val p = c.p
        lfo.rateHz = expMap(0.1, 8.0, p.norm("Rate", "Speed"))
        when (name) {
            "Vibrato" -> { baseMs = 4.0; depthMs = 0.5 + 3.0 * p.norm("Depth"); mix = 1f }
            "Flanger" -> {
                baseMs = 2.2; depthMs = 0.3 + 1.9 * p.norm("Width")
                mix = (0.15 + 0.55 * p.norm("Level")).toFloat()
                feedback = (p.norm("Feedback") * 0.85).toFloat()
            }
            "CE-1" -> { baseMs = 9.0; depthMs = 0.5 + 3.5 * p.norm("Depth"); mix = (0.25 + 0.4 * p.norm("Intensity")).toFloat() }
            "CE-2" -> { baseMs = 8.0; depthMs = 0.5 + 3.0 * p.norm("Depth"); mix = 0.5f }
            "SCH-1" -> { baseMs = 9.0; depthMs = 0.5 + 3.5 * p.norm("Depth"); mix = 0.5f }
            else -> { baseMs = 8.5; depthMs = 0.5 + 3.5 * p.norm("Width", "Depth"); mix = (0.25 + 0.4 * p.norm("Intensity")).toFloat() }
        }
        if (!flanger) feedback = 0f
        if (name == "SCH-1") tone.lowpass(sr, expMap(2500.0, 12000.0, p.norm("Tone")), 0.7071) else tone.passThrough()
    }

    override fun process(buf: FloatArray, n: Int) {
        val toSamples = sr / 1000.0
        for (i in 0 until n) {
            val x = buf[i]
            line.write(x + fbSample * feedback)
            val d = (baseMs + depthMs * lfo.next()) * toSamples
            val wet = tone.process(line.read(d))
            fbSample = wet
            buf[i] = if (name == "Vibrato") wet else x * (1f - 0.5f * mix) + wet * mix
        }
    }
}

/** Phasers : une cascade de filtres passe-tout dont la fréquence balaie le spectre. */
internal class PhaserBlock(private val sr: Double, private val name: String) : Block() {
    private val stages = Array(8) { Biquad() }
    private var count = 4
    private val lfo = Lfo(sr)
    private var feedback = 0f
    private var fbSample = 0f
    private var depth = 0.8f
    private var tick = 0

    override fun configure(c: ModuleConfig) {
        val p = c.p
        lfo.rateHz = expMap(0.1, 6.0, p.norm("Speed", "Rate"))
        count = if (name == "Phase 100") 8 else 4
        feedback = when (name) {
            "Phase 90" -> 0.25f
            "U-Vibe" -> 0.1f
            else -> (0.3 + 0.5 * p.norm("Intensity")).toFloat()
        }
        depth = if (name == "U-Vibe") (0.4 + 0.5 * p.norm("Intensity")).toFloat() else 0.85f
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val m = lfo.next()
            if (tick++ and 15 == 0) {
                val f = 350.0 * 2.0.pow(depth * (m + 1.0) * 1.5)
                for (k in 0 until count) stages[k].allpass1(sr, f * (1.0 + 0.45 * k))
            }
            val x = buf[i]
            var y = x + fbSample * feedback
            for (k in 0 until count) y = stages[k].process(y)
            fbSample = y
            buf[i] = (x + y) * 0.5f
        }
    }
}

/** Trémolo et rotary (trémolo rapide avec un peu de vibrato de Doppler). */
internal class TremoloBlock(private val sr: Double, private val name: String) : Block() {
    private val lfo = Lfo(sr)
    private val line = DelayLine((sr * 0.02).toInt())
    private var depth = 0.5f
    private var doppler = 0.0

    override fun configure(c: ModuleConfig) {
        val p = c.p
        if (name == "Rotary") {
            lfo.rateHz = lerp(0.7, 6.5, p.norm("Speed"))
            depth = (0.15 + 0.5 * p.norm("Balance")).toFloat()
            doppler = 0.6
        } else {
            lfo.rateHz = expMap(0.5, 12.0, p.norm("Rate"))
            depth = p.norm("Depth").toFloat()
            doppler = 0.0
        }
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val m = lfo.next()
            var x = buf[i]
            if (doppler > 0.0) { line.write(x); x = line.read(sr * 0.0012 * (1.0 + doppler * m)) }
            val g = 1f - depth * 0.5f * (1f + m)
            buf[i] = x * g
        }
    }
}

/** Détune : deux voix décalées de quelques centièmes de ton (lecture à vitesses différentes dans un retard). */
internal class DetuneBlock(private val sr: Double) : Block() {
    private val line = DelayLine((sr * 0.1).toInt())
    private var cents = doubleArrayOf(8.0, -8.0)
    private val pos = doubleArrayOf(0.0, 0.0)
    private var mix = 0.5f
    private val window = sr * 0.05

    override fun configure(c: ModuleConfig) {
        val p = c.p
        cents[0] = (p.norm("Shift-L") - 0.5) * 100.0
        cents[1] = (p.norm("Shift-R") - 0.5) * 100.0
        mix = (p.norm("Mix") * 0.7).toFloat()
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val x = buf[i]
            line.write(x)
            var wet = 0f
            for (v in 0..1) {
                val rate = 1.0 - (2.0.pow(cents[v] / 1200.0) - 1.0)
                pos[v] += rate
                if (pos[v] >= window) pos[v] -= window
                if (pos[v] < 0) pos[v] += window
                val p2 = (pos[v] + window / 2) % window
                val w1 = sin(PI * pos[v] / window).toFloat().let { it * it }
                val w2 = 1f - w1
                wet += (line.read(pos[v] + 2) * w1 + line.read(p2 + 2) * w2) * 0.5f
            }
            buf[i] = x * (1f - 0.5f * mix) + wet * mix
        }
    }
}

/** Octaveur grossier : sous-octave par bascule au passage à zéro, octave haute par redressement. */
internal class OctaveBlock(private val sr: Double) : Block() {
    private val lp = Biquad()
    private val hpUp = Biquad()
    private var flip = 1f
    private var prev = 0f
    private var sub = 0.5f
    private var dry = 1f
    private var up = 0f

    override fun configure(c: ModuleConfig) {
        val p = c.p
        sub = p.norm("Sub").toFloat(); dry = p.norm("Dry", default = 100).toFloat().coerceAtLeast(0.2f); up = p.norm("Up").toFloat()
        lp.lowpass(sr, 400.0, 0.7071)
        hpUp.highpass(sr, 200.0, 0.7071)
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val x = buf[i]
            val l = lp.process(x)
            if (prev <= 0f && l > 0f) flip = -flip
            prev = l
            val subOut = l * flip * 1.6f
            val upOut = hpUp.process(abs(x) * 2f - 0.3f) * 1.2f
            buf[i] = x * dry + subOut * sub + upOut * up
        }
    }
}

// ───────────────────────────────────────────────────────────────── Delay

internal class DelayBlock(private val sr: Double, private val name: String) : Block() {
    private val line = DelayLine((sr * 1.4).toInt())
    private val fbLp = Biquad()
    private val fbHp = Biquad()
    private val lfo = Lfo(sr)
    private val lfo2 = Lfo(sr)
    private var timeSamples = sr * 0.3
    private var smoothTime = sr * 0.3
    private var feedback = 0.35f
    private var level = 0.4f
    private var wobble = 0.0
    private var sat = false

    override fun configure(c: ModuleConfig) {
        val p = c.p
        val timeIdx = c.effect.params.indexOfFirst { it.name == "Time" || it.name == "Rate" }
        timeSamples = if (timeIdx >= 0) p.humanByIndex(timeIdx) * sr else sr * 0.3
        feedback = (p.norm("Feedback", "Repeat", "Intensity") * 0.92).toFloat()
        level = (p.norm("E.Level", "Level", "Mix", "Echo") * 0.9).toFloat()
        when (name) {
            "Analog" -> { fbLp.lowpass(sr, 2800.0, 0.7071); sat = true; wobble = 0.0003; lfo.rateHz = 0.6 }
            "Tape Echo" -> { fbLp.lowpass(sr, 3800.0, 0.7071); sat = true; wobble = 0.0006; lfo.rateHz = 0.8; lfo2.rateHz = 6.5 }
            "Modulation" -> { fbLp.lowpass(sr, 6000.0, 0.7071); sat = false; wobble = 0.0005 + 0.003 * p.norm("Mod"); lfo.rateHz = 1.2 }
            else -> { fbLp.lowpass(sr, 8000.0, 0.7071); sat = false; wobble = 0.0; lfo.rateHz = 0.5 }
        }
        fbHp.highpass(sr, 90.0, 0.7071)
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val x = buf[i]
            smoothTime += (timeSamples - smoothTime) * 0.0005
            var d = smoothTime
            if (wobble > 0.0) d += sr * wobble * (lfo.next() + 0.3 * lfo2.next())
            var echo = line.read(d)
            echo = fbHp.process(fbLp.process(echo))
            if (sat) echo = fastTanh(echo * 1.3f) * 0.77f
            line.write(x + echo * feedback)
            buf[i] = x + echo * level
        }
    }
}

// ───────────────────────────────────────────────────────────────── Réverbération

/** Réverbération de type Schroeder / Freeverb : huit peignes en parallèle, quatre passe-tout en série. */
internal class ReverbBlock(private val sr: Double, private val name: String) : Block() {
    private val combDelays = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val apDelays = intArrayOf(556, 441, 341, 225)
    private val scale = sr / 44100.0
    private val combBuf = Array(8) { FloatArray((combDelays[it] * scale * 1.4).toInt() + 8) }
    private val combLen = IntArray(8) { (combDelays[it] * scale).toInt() }
    private val combPos = IntArray(8)
    private val combLp = FloatArray(8)
    private val combG = FloatArray(8)
    private val apBuf = Array(4) { FloatArray((apDelays[it] * scale).toInt() + 8) }
    private val apLen = IntArray(4) { (apDelays[it] * scale).toInt() }
    private val apPos = IntArray(4)
    private val preLine = DelayLine((sr * 0.15).toInt())
    private var preSamples = 0.0
    private var damp = 0.3f
    private var wet = 0.3f
    private val hp = Biquad()
    private val shimmerLp = Biquad()
    private var shimmer = 0f
    private val modLfo = Lfo(sr)
    private var springy = false

    override fun configure(c: ModuleConfig) {
        val p = c.p
        val decay = p.norm("Decay", "Depth", default = 50)
        val rt = when (name) {
            "Room" -> 0.25 + 1.4 * decay
            "Hall" -> 0.8 + 5.0 * decay
            "Plate" -> 0.4 + 3.2 * decay
            "Spring" -> 0.3 + 2.0 * decay
            "Shimmer" -> 1.0 + 5.0 * decay
            else -> 0.5 + 2.5 * decay
        }
        for (i in 0 until 8) {
            val d = combLen[i] / sr
            combG[i] = 10.0.pow(-3.0 * d / rt).toFloat().coerceAtMost(0.995f)
        }
        damp = when (name) {
            "Room" -> 0.30f
            "Hall" -> (0.25f + 0.35f * (1f - p.norm("Liveliness", default = 50).toFloat()))
            "Plate" -> 0.08f
            "Spring" -> 0.45f
            "Damp" -> 0.65f
            else -> 0.2f
        }
        if (name == "Room") damp = (0.12 + 0.5 * (1.0 - p.norm("Tone", default = 50))).toFloat()
        preSamples = if (name == "Hall") sr * 0.08 * p.norm("Pre Delay", default = 20) else sr * 0.004
        wet = (3.0 * p.norm("Level", "Mix", default = 40).pow(1.2)).toFloat()
        springy = name == "Spring"
        shimmer = if (name == "Shimmer") p.norm("Shimmer").toFloat() else 0f
        hp.highpass(sr, 180.0, 0.7071)
        shimmerLp.highpass(sr, 700.0, 0.7071)
        modLfo.rateHz = 0.35
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val x = buf[i]
            preLine.write(x)
            var inp = preLine.read(preSamples.coerceAtLeast(1.0))
            if (shimmer > 0f) inp += shimmerLp.process(abs(inp) * 2f) * shimmer * 0.4f
            inp = hp.process(inp) * 0.033f
            var acc = 0f
            for (k in 0 until 8) {
                val b = combBuf[k]
                val pos = combPos[k]
                val y = b[pos]
                combLp[k] = y * (1f - damp) + combLp[k] * damp
                b[pos] = inp + combLp[k] * combG[k]
                combPos[k] = if (pos + 1 >= combLen[k]) 0 else pos + 1
                acc += y
            }
            var y = acc
            for (k in 0 until 4) {
                val b = apBuf[k]
                val pos = apPos[k]
                val bufOut = b[pos]
                b[pos] = y + bufOut * 0.5f
                y = bufOut - y * 0.5f
                apPos[k] = if (pos + 1 >= apLen[k]) 0 else pos + 1
            }
            if (springy) y *= 1f + 0.15f * modLfo.next()
            buf[i] = x + y * wet
        }
    }
}

internal fun absF(x: Float) = abs(x)
internal fun floorD(x: Double) = floor(x)
internal fun maxD(a: Double, b: Double) = max(a, b)
internal fun minD(a: Double, b: Double) = min(a, b)
internal fun expD(x: Double) = exp(x)
