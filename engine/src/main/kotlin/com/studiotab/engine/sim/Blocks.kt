package com.studiotab.engine.sim

import com.studiotab.engine.plugpro.EffectDef
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Réglages d'un module au moment d'être appliqués. [trim] est un gain de calibrage calculé hors de l'audio. */
internal class ModuleConfig(
    val effect: EffectDef,
    val enabled: Boolean,
    val values: IntArray,
    val trim: Double = 1.0,
) {
    val p get() = Params(effect, values)
}

/** Un maillon de la chaîne : traite des échantillons mono sur place. */
internal abstract class Block {
    abstract fun configure(c: ModuleConfig)
    abstract fun process(buf: FloatArray, n: Int)
}

// ───────────────────────────────────────────────────────────────── Noise gate

internal class GateBlock(private val sr: Double) : Block() {
    private var thr = 0.001f
    private var releaseCoef = 0.999f
    private var env = 0f
    private var gain = 1f
    private var open = true

    override fun configure(c: ModuleConfig) {
        val p = c.p
        thr = dbToLin(-78.0 + 48.0 * p.norm("Sensitivity")).toFloat()
        releaseCoef = kotlin.math.exp(-1.0 / (sr * (0.02 + 0.5 * p.norm("Decay")))).toFloat()
    }

    override fun process(buf: FloatArray, n: Int) {
        val atk = 0.01f
        val rel = (1f - releaseCoef).coerceIn(0.00002f, 0.01f)
        val peakDecay = 0.9993f
        for (i in 0 until n) {
            val x = buf[i]
            val a = abs(x)
            env = if (a > env) a else env * peakDecay
            if (open && env < thr * 0.7f) open = false else if (!open && env > thr) open = true
            val target = if (open) 1f else 0f
            gain += (target - gain) * (if (target > gain) atk else rel)
            buf[i] = x * gain
        }
    }
}

// ───────────────────────────────────────────────────────────────── Compresseur

internal class CompBlock(private val sr: Double) : Block() {
    private var thrDb = -24.0
    private var ratio = 4.0
    private var makeup = 1f
    private var attack = 0.0
    private var release = 0.0
    private var clip = 0f
    private var envDb = -120.0

    override fun configure(c: ModuleConfig) {
        val p = c.p
        val name = c.effect.name
        if (name == "Studio Comp") {
            thrDb = -60.0 + 60.0 * p.norm("Threshold")
            ratio = 1.0 + 19.0 * p.norm("Ratio").pow(2)
            release = kotlin.math.exp(-1.0 / (sr * (0.05 + 0.95 * p.norm("Release")))) 
            makeup = dbToLin((p.norm("Gain") - 0.5) * 24.0 + 0.5 * -thrDb * (1 - 1 / ratio)).toFloat()
            clip = 0f
        } else {
            val sustain = p.norm("Sustain")
            thrDb = -8.0 - 40.0 * sustain
            ratio = 3.0 + 6.0 * sustain
            release = kotlin.math.exp(-1.0 / (sr * 0.25))
            makeup = dbToLin((p.norm("Level") - 0.5) * 24.0 + 0.5 * -thrDb * (1 - 1 / ratio)).toFloat()
            clip = if (name == "K Comp") p.norm("Clipping").toFloat() else 0f
        }
        attack = kotlin.math.exp(-1.0 / (sr * 0.004))
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val x = buf[i]
            val levelDb = 20.0 * kotlin.math.log10(max(abs(x).toDouble(), 1e-6))
            envDb = if (levelDb > envDb) attack * envDb + (1 - attack) * levelDb else release * envDb + (1 - release) * levelDb
            val over = envDb - thrDb
            val grDb = if (over > 0) -over * (1 - 1 / ratio) else 0.0
            var y = x * dbToLin(grDb).toFloat() * makeup
            if (clip > 0f) y = fastTanh(y * (1f + 2f * clip)) / (1f + 1.2f * clip)
            buf[i] = y
        }
    }
}

// ───────────────────────────────────────────────────────────────── Pédales de distorsion

internal enum class Clip { BOOST, SOFT, ASYM, HARD, FUZZ }

internal class PedalVoice(
    val clip: Clip,
    val preHpHz: Double,
    val minDb: Double,
    val maxDb: Double,
    val toneLoHz: Double,
    val toneHiHz: Double,
    val humpDb: Double = 0.0,
    val toneInverted: Boolean = false,
)

internal object Pedals {
    val voices: Map<String, PedalVoice> = mapOf(
        "Distortion+" to PedalVoice(Clip.HARD, 160.0, 12.0, 46.0, 3500.0, 3500.0),
        "RC Boost" to PedalVoice(Clip.BOOST, 40.0, 0.0, 22.0, 3000.0, 3000.0),
        "AC Boost" to PedalVoice(Clip.BOOST, 40.0, 0.0, 20.0, 3000.0, 3000.0),
        "Dist One" to PedalVoice(Clip.ASYM, 110.0, 12.0, 42.0, 1200.0, 6000.0),
        "T Screamer" to PedalVoice(Clip.SOFT, 700.0, 8.0, 38.0, 1000.0, 5000.0, humpDb = 6.0),
        "Blues Drive" to PedalVoice(Clip.ASYM, 150.0, 6.0, 32.0, 1500.0, 7000.0),
        "Morning Drive" to PedalVoice(Clip.SOFT, 120.0, 5.0, 30.0, 2000.0, 8000.0),
        "Eat Dist" to PedalVoice(Clip.HARD, 110.0, 16.0, 52.0, 900.0, 4500.0, toneInverted = true),
        "Red Dirt" to PedalVoice(Clip.ASYM, 120.0, 6.0, 34.0, 1500.0, 6500.0),
        "Crunch" to PedalVoice(Clip.ASYM, 120.0, 10.0, 40.0, 1500.0, 6500.0),
        "Muff Fuzz" to PedalVoice(Clip.FUZZ, 60.0, 22.0, 52.0, 400.0, 600.0),
        "Katana" to PedalVoice(Clip.BOOST, 40.0, 0.0, 22.0, 5000.0, 5000.0),
        "ST Singer" to PedalVoice(Clip.ASYM, 140.0, 10.0, 40.0, 1000.0, 6000.0, toneInverted = true),
    )
}

internal class PedalBlock(private val sr: Double, private val voice: PedalVoice, private val name: String) : Block() {
    private val over = Oversampler2x(sr)
    private val hp = Biquad()
    private val hump = Biquad()
    private val toneLp = Biquad()
    private val toneHp = Biquad()
    private val shelfLow = Biquad()
    private val shelfHigh = Biquad()
    private var gain = 1f
    private var level = 1f
    private var muff = false
    private var tone = 0.5f
    private var bias = 0f

    override fun configure(c: ModuleConfig) {
        val p = c.p
        val drive = p.norm("Drive", "Gain", "Sustain", "Distortion", "Sensitivity", "Boost", default = 50)
        gain = dbToLin(voice.minDb + (voice.maxDb - voice.minDb) * drive).toFloat()
        level = (dbToLin((p.norm("Level", "Volume", "Output", default = 50) - 0.5) * 24.0) * c.trim).toFloat()
        val dbHz = hp
        dbHz.highpass(sr * 2, voice.preHpHz, 0.7071)
        if (voice.humpDb != 0.0) hump.peaking(sr * 2, 750.0, 0.8, voice.humpDb) else hump.passThrough()
        muff = voice.clip == Clip.FUZZ
        var t = p.norm("Tone", "Filter", default = 50)
        if (voice.toneInverted) t = 1 - t
        tone = t.toFloat()
        if (muff) {
            toneLp.lowpass(sr * 2, 450.0, 0.7071)
            toneHp.highpass(sr * 2, 700.0, 0.7071)
        } else {
            val fc = expMap(voice.toneLoHz, voice.toneHiHz, t)
            toneLp.lowpass(sr * 2, fc, 0.7071)
        }
        if (voice.clip == Clip.BOOST) {
            shelfLow.lowShelf(sr * 2, 150.0, (p.norm("Bass", default = 50) - 0.5) * 20.0)
            shelfHigh.highShelf(sr * 2, 2500.0, (p.norm("Treble", default = 50) - 0.5) * 20.0)
        }
        bias = when (voice.clip) { Clip.ASYM -> 0.35f; Clip.FUZZ -> 0.1f; else -> 0f }
    }

    private fun shape(x: Float): Float = when (voice.clip) {
        Clip.BOOST -> fastTanh(x * 0.7f) / 0.7f * 0.95f
        Clip.SOFT -> fastTanh(x)
        Clip.ASYM -> fastTanh(x + bias) - fastTanh(bias)
        Clip.HARD -> (x / Math.cbrt((1f + abs(x) * abs(x) * abs(x)).toDouble()).toFloat()) * 0.95f
        Clip.FUZZ -> fastTanh(x * 3f + bias).let { if (it > 0.55f) 0.55f + (it - 0.55f) * 0.3f else it }
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            var x = hump.process(hp.process(buf[i])) * gain
            x = over.process(x) { shape(it) }
            x = when {
                muff -> toneLp.process(x) * (1f - tone) * 1.4f + toneHp.process(x) * tone * 1.4f
                voice.clip == Clip.BOOST -> shelfHigh.process(shelfLow.process(x))
                else -> toneLp.process(x)
            }
            buf[i] = x * level
        }
    }
}

/** Pédale wah automatique : filtre passe-bande dont la fréquence suit l'enveloppe du jeu. */
internal class WahBlock(private val sr: Double) : Block() {
    private val bp = Biquad()
    private var sense = 0.5
    private var wow = 0.5
    private var up = true
    private var level = 1f
    private var env = 0.0
    private var coef = 0
    private var tick = 0

    override fun configure(c: ModuleConfig) {
        val p = c.p
        sense = p.norm("Sense"); wow = p.norm("Wow")
        up = p.raw("Up/Down Switch", default = 0) < 0.5
        level = dbToLin((p.norm("Level") - 0.5) * 24.0).toFloat()
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            val x = buf[i]
            val a = abs(x).toDouble()
            env = if (a > env) env + (a - env) * 0.01 else env * 0.9996
            if (tick++ and 31 == 0) {
                val pos = (env * (2.0 + 14.0 * sense)).coerceIn(0.0, 1.0)
                val m = if (up) pos else 1 - pos
                bp.bandpass(sr, 350.0 + 2200.0 * m * m, 2.0 + 6.0 * wow)
            }
            buf[i] = bp.process(x) * 2.2f * level
        }
    }
}

// ───────────────────────────────────────────────────────────────── Amplificateur

internal enum class AmpClass { CLEAN, CRUNCH, HIGAIN, BASS, ACOUSTIC }

internal class AmpVoice(
    val cls: AmpClass,
    val minDb: Double,
    val maxDb: Double,
    val tightHz: Double,
    val midHz: Double,
    val bassHz: Double,
    val trebleHz: Double,
    val presenceHz: Double,
    val power: Double,
    val stages: Int,
)

internal object Amps {
    private val clean = AmpVoice(AmpClass.CLEAN, -2.0, 24.0, 70.0, 450.0, 110.0, 3200.0, 4500.0, 0.6, 1)
    private val crunch = AmpVoice(AmpClass.CRUNCH, -2.0, 40.0, 100.0, 650.0, 110.0, 3000.0, 4200.0, 1.0, 2)
    private val higain = AmpVoice(AmpClass.HIGAIN, 10.0, 54.0, 160.0, 700.0, 120.0, 2800.0, 4000.0, 1.2, 3)
    private val bass = AmpVoice(AmpClass.BASS, 0.0, 26.0, 28.0, 500.0, 90.0, 2500.0, 4500.0, 0.8, 1)
    private val acoustic = AmpVoice(AmpClass.ACOUSTIC, -4.0, 14.0, 60.0, 800.0, 120.0, 4500.0, 6000.0, 0.3, 1)

    fun voiceFor(name: String): AmpVoice = when (name) {
        "Jazz Clean", "Twin Reverb", "Deluxe Rvb", "Vibro King", "Super Rvb", "Tweedy", "Stageman" -> clean
        "Optima Air" -> acoustic
        "Bass Mate", "AGL", "MLD" -> bass
        "Slo 100", "Fireman HBE", "Dual Rect", "DIE VH4", "Uber HiGain" -> higain
        else -> crunch
    }
}

internal class AmpBlock(private val sr: Double, private val name: String) : Block() {
    private val voice = Amps.voiceFor(name)
    private val fs2 = sr * 2
    private val over = Oversampler2x(sr)
    private val tight = Biquad()
    private val coupling = Biquad()
    private val lp1 = Biquad()
    private val bassSh = Biquad()
    private val midPk = Biquad()
    private val trebSh = Biquad()
    private val interHp = Biquad()
    private val interLp = Biquad()
    private val presSh = Biquad()
    private val cutLp = Biquad()
    private var g1 = 1f
    private var g2 = 1f
    private var g3 = 1f
    private var power = 1f
    private var out = 1f
    private var useCut = false
    private var bias1 = 0.15f

    override fun configure(c: ModuleConfig) {
        val p = c.p
        val v = voice
        val gain = p.norm("Gain", default = 50)
        val totalDb = v.minDb + (v.maxDb - v.minDb) * gain
        when (v.stages) {
            1 -> { g1 = dbToLin(totalDb).toFloat(); g2 = 1f; g3 = 1f }
            2 -> { g1 = dbToLin(totalDb * 0.55).toFloat(); g2 = dbToLin(totalDb * 0.45).toFloat(); g3 = 1f }
            else -> { g1 = dbToLin(totalDb * 0.4).toFloat(); g2 = dbToLin(totalDb * 0.35).toFloat(); g3 = dbToLin(totalDb * 0.25).toFloat() }
        }
        val master = p.norm("Master", default = 50)
        power = (1.0 + v.power * master * 1.5).toFloat()
        out = (dbToLin((master - 0.5) * 24.0) * c.trim).toFloat()
        tight.highpass(fs2, v.tightHz, 0.7071)
        coupling.highpass(fs2, if (v.cls == AmpClass.BASS) 25.0 else 60.0, 0.7071)
        lp1.lowpass(fs2, if (v.cls == AmpClass.BASS) 7000.0 else 6500.0, 0.7071)
        interHp.highpass(fs2, if (v.cls == AmpClass.HIGAIN) 200.0 else 90.0, 0.7071)
        interLp.lowpass(fs2, if (v.cls == AmpClass.HIGAIN) 5200.0 else 7500.0, 0.7071)
        // Tonalité : deux ou trois potentiomètres selon l'ampli, l'absence de « Middle » laisse les médiums à plat.
        val bassDb = (p.norm("Bass", "Tone", default = 50) - 0.5) * 24.0
        val trebleDb = (p.norm("Treble", "Tone", default = 50) - 0.5) * 24.0
        val midDb = if (p.has("Middle")) (p.norm("Middle") - 0.5) * 24.0 else 0.0
        val midHz = if (p.has("Mid Freq")) expMap(250.0, 2500.0, p.norm("Mid Freq")) else v.midHz
        bassSh.lowShelf(fs2, v.bassHz, bassDb)
        midPk.peaking(fs2, midHz, 0.9, midDb)
        trebSh.highShelf(fs2, v.trebleHz, trebleDb)
        val presDb = when {
            p.has("Presence") -> p.norm("Presence") * 10.0 - 3.0
            p.has("Bright") -> if (p.raw("Bright") >= 1.0) 4.0 else 0.0
            else -> 0.0
        }
        presSh.highShelf(fs2, v.presenceHz, presDb)
        useCut = p.has("Cut")
        if (useCut) cutLp.lowpass(fs2, expMap(2500.0, 12000.0, 1.0 - p.norm("Cut")), 0.7071) else cutLp.passThrough()
        bias1 = if (v.cls == AmpClass.CLEAN || v.cls == AmpClass.BASS) 0.08f else 0.2f
    }

    private fun stage(x0: Float): Float {
        var x = tight.process(x0)
        x = lp1.process(coupling.process(x))
        x = fastTanh(x * g1 + bias1) - fastTanh(bias1)
        x = bassSh.process(x)
        x = midPk.process(x)
        x = trebSh.process(x)
        if (voice.stages >= 2) {
            x = interLp.process(interHp.process(x))
            x = fastTanh(x * g2 + 0.1f) - fastTanh(0.1f)
        }
        if (voice.stages >= 3) {
            x = interHp.process(x)
            x = fastTanh(x * g3 + 0.05f) - fastTanh(0.05f)
        }
        x = fastTanh(x * power) / power.coerceAtLeast(1f).let { it.coerceAtMost(2.5f) }
        x = presSh.process(x)
        return cutLp.process(x)
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) buf[i] = over.process(buf[i]) { stage(it) } * out
    }
}

// ───────────────────────────────────────────────────────────────── Baffle

internal enum class CabClass { GUITAR_4X12, GUITAR_2X12, GUITAR_1X12, JAZZ, BASS, ACOUSTIC, GENERIC }

internal object Cabs {
    fun classOf(name: String): CabClass = when {
        name == "JZ120" -> CabClass.JAZZ
        name in setOf("DR112", "CALI 112", "A112", "BUDDA112", "VIBROKING310") -> CabClass.GUITAR_1X12
        name in setOf("TR212", "MATCH212", "A212", "Z212", "SUPERVERB410") -> CabClass.GUITAR_2X12
        name in setOf("BS410", "AMP_SV212", "AMP_SV410", "AMP_SV810", "BASSGUY410", "EDEN410", "MKB410", "AGL_DB810") -> CabClass.BASS
        name in setOf("G-HBIRD", "G-J15", "M-D45") -> CabClass.ACOUSTIC
        name.startsWith("IR perso") -> CabClass.GENERIC
        else -> CabClass.GUITAR_4X12
    }
}

internal class CabBlock(private val sr: Double, name: String) : Block() {
    private val cls = Cabs.classOf(name)
    private val hp = Biquad()
    private val res = Biquad()
    private val mid = Biquad()
    private val dip = Biquad()
    private val lpA = Biquad()
    private val lpB = Biquad()
    private val userHp = Biquad()
    private val userLp = Biquad()
    private var level = 1f

    override fun configure(c: ModuleConfig) {
        val p = c.p
        val (hpHz, resHz, resDb, midHz, midDb, lpHz) = when (cls) {
            CabClass.GUITAR_4X12 -> Sextuple(85.0, 110.0, 4.0, 2300.0, 4.0, 5200.0)
            CabClass.GUITAR_2X12 -> Sextuple(80.0, 105.0, 3.0, 2500.0, 3.0, 5800.0)
            CabClass.GUITAR_1X12 -> Sextuple(80.0, 125.0, 3.0, 2600.0, 3.0, 6200.0)
            CabClass.JAZZ -> Sextuple(70.0, 110.0, 3.0, 1800.0, 1.5, 4500.0)
            CabClass.BASS -> Sextuple(38.0, 80.0, 2.5, 1200.0, 2.0, 7000.0)
            CabClass.ACOUSTIC -> Sextuple(70.0, 100.0, 2.0, 3000.0, 2.0, 14000.0)
            CabClass.GENERIC -> Sextuple(80.0, 110.0, 2.0, 2500.0, 2.0, 8000.0)
        }
        hp.highpass(sr, hpHz, 0.7071)
        res.peaking(sr, resHz, 1.2, resDb)
        mid.peaking(sr, midHz, 1.0, midDb)
        dip.peaking(sr, if (cls == CabClass.BASS) 400.0 else 400.0, 1.0, if (cls == CabClass.ACOUSTIC) -2.0 else -1.5)
        lpA.lowpass(sr, lpHz, 0.5412)
        lpB.lowpass(sr, lpHz, 1.3066)
        val lowCut = p.human("Low Cut", 20.0)
        val highCut = p.human("High Cut", 20000.0)
        if (lowCut > 24.0) userHp.highpass(sr, lowCut, 0.7071) else userHp.passThrough()
        if (highCut < 19000.0) userLp.lowpass(sr, highCut, 0.7071) else userLp.passThrough()
        level = dbToLin((p.norm("Level", default = 50) - 0.5) * 24.0).toFloat()
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            var x = hp.process(buf[i])
            x = dip.process(mid.process(res.process(x)))
            x = lpB.process(lpA.process(x))
            x = userLp.process(userHp.process(x))
            buf[i] = x * level
        }
    }
}

private data class Sextuple(
    val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double,
)

// ───────────────────────────────────────────────────────────────── Égaliseur

internal class EqBlock(private val sr: Double) : Block() {
    private val bands = Array(10) { Biquad() }
    private var count = 0
    private var level = 1f

    override fun configure(c: ModuleConfig) {
        val p = c.p
        val ten = c.effect.name == "10-Band"
        val freqs = if (ten) doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
        else doubleArrayOf(100.0, 220.0, 500.0, 1200.0, 2600.0, 6400.0)
        count = freqs.size
        var k = 0
        for ((i, prm) in c.effect.params.withIndex()) {
            if (prm.name.equals("Vol", ignoreCase = true)) {
                level = dbToLin((c.values[i] - 50) / 50.0 * 12.0).toFloat()
                continue
            }
            if (k >= count) break
            val db = when (prm.kind) {
                com.studiotab.engine.plugpro.ParamKind.DB12, com.studiotab.engine.plugpro.ParamKind.DB15 -> p.humanByIndex(i)
                else -> (c.values[i] - 50) / 50.0 * 12.0
            }
            bands[k].peaking(sr, freqs[k], if (ten) 1.4 else 1.0, db)
            k++
        }
        if (!ten) level = 1f
    }

    override fun process(buf: FloatArray, n: Int) {
        for (i in 0 until n) {
            var x = buf[i]
            for (b in 0 until count) x = bands[b].process(x)
            buf[i] = x * level
        }
    }
}

internal fun ln2(x: Double) = ln(x) / ln(2.0)
internal fun minF(a: Float, b: Float) = min(a, b)
