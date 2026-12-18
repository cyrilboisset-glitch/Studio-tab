package com.studiotab.engine.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class Instrument(val label: String) { GUITAR("Guitare"), BASS("Basse") }

enum class Confidence(val label: String) { LOW("faible"), MEDIUM("moyenne"), HIGH("bonne") }

enum class DriveClass(val label: String) { CLEAN("clair"), CRUNCH("crunch"), SATURATED("saturé") }

/** Niveaux (dB) de quatre bandes, relativement à la bande des médiums. */
class BandLevels(val names: List<String>, val rangesHz: List<IntRange>, val dbRelMid: DoubleArray)

class ReverbEstimate(
    val detected: Boolean,
    /** Durée de décroissance (−60 dB) estimée, en secondes. */
    val decaySeconds: Double?,
    /** Niveau de la queue de son, en dB sous la note qui précède. */
    val tailDb: Double?,
    /** Nombre d'arrêts nets de note exploitables. */
    val offsets: Int,
    val confidence: Confidence,
    val note: String? = null,
)

class DelayEstimate(
    val detected: Boolean,
    val timeSeconds: Double?,
    /** Netteté de l'écho dans le rythme du son (0 = aucune, > 0,1 = très net). */
    val strength: Double,
    val confidence: Confidence,
    /** Pourquoi rien n'est détecté, quand c'est utile à l'utilisateur. */
    val note: String? = null,
)

class ToneReport(
    val instrument: Instrument,
    val seconds: Double,
    /** Part du morceau où la piste sonne (hors silences). */
    val activeRatio: Double,
    val drive: Double,
    val driveClass: DriveClass,
    /** Pente de l'extinction des notes isolées, en dB/s (≈ −17 clair, ≈ −1 très saturé), si mesurable. */
    val sustainSlopeDbPerS: Double?,
    val isolatedNotes: Int,
    val crestDb: Double,
    val driveConfidence: Confidence,
    val bands: BandLevels,
    val centroidHz: Double,
    val reverb: ReverbEstimate,
    val delay: DelayEstimate,
)

/**
 * Mesures sur une piste séparée (guitare ou basse) : saturation, égalisation, réverbération, delay.
 *
 * Les méthodes sont volontairement simples et explicables. Les seuils ont été réglés sur des signaux
 * synthétiques aux réglages connus et recoupés avec une vraie basse saturée : ce sont des ESTIMATIONS.
 * La modulation (chorus, flanger, phaser) n'est pas mesurée : aucun détecteur n'a pu être validé.
 */
object ToneAnalyzer {
    private const val ENV_HOP_SEC = 0.01

    fun analyze(
        mono: FloatArray,
        sampleRate: Int,
        instrument: Instrument,
        onProgress: (Float) -> Unit = {},
    ): ToneReport {
        require(mono.size >= sampleRate * 3) { "Piste trop courte pour être analysée (moins de 3 s)." }
        val seconds = mono.size.toDouble() / sampleRate
        val env = envelopeDb(mono, sampleRate)
        val top = env.max()
        require(top > -70) { "La piste est silencieuse : rien à analyser." }
        onProgress(0.05f)

        val floor = top - 50
        val onsets = findOnsets(env, floor)
        val activeRatio = env.count { it > top - 45 }.toDouble() / env.size

        // Saturation
        val crest = crestDb(mono, sampleRate)
        val slopes = sustainSlopes(env, onsets, floor)
        val slope = if (slopes.size >= 6) median(slopes) else null
        val drive = if (slope != null) (100.0 * (1.0 - (-slope) / 18.0)).coerceIn(0.0, 100.0)
        else (100.0 * (12.0 - crest) / 8.0).coerceIn(0.0, 100.0)
        val driveClass = when {
            drive < 25 -> DriveClass.CLEAN
            drive < 60 -> DriveClass.CRUNCH
            else -> DriveClass.SATURATED
        }
        val driveConf = when {
            slopes.size >= 12 -> Confidence.HIGH
            slopes.size >= 6 -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        onProgress(0.15f)

        val (bands, centroid) = bandLevels(mono, sampleRate, env, top, instrument)
        onProgress(0.4f)

        val reverb = estimateReverb(env, onsets, top)
        onProgress(0.5f)

        val delay = estimateDelay(mono, sampleRate) { onProgress(0.5f + 0.5f * it) }
        onProgress(1f)

        return ToneReport(
            instrument, seconds, activeRatio, drive, driveClass, slope, slopes.size, crest, driveConf,
            bands, centroid, reverb, delay,
        )
    }

    // ------------------------------------------------------------------ enveloppe

    /** Niveau RMS en dB par tranche de 10 ms. */
    internal fun envelopeDb(x: FloatArray, sr: Int): DoubleArray {
        val n = (ENV_HOP_SEC * sr).toInt()
        val frames = x.size / n
        return DoubleArray(frames) { f ->
            var s = 0.0
            val base = f * n
            for (i in 0 until n) {
                val v = x[base + i].toDouble()
                s += v * v
            }
            20 * log10(sqrt(s / n) + 1e-9)
        }
    }

    /** Attaques : montée d'au moins 5 dB en 30 ms, au-dessus du plancher, espacées de plus de 80 ms. */
    internal fun findOnsets(e: DoubleArray, floor: Double): List<Int> {
        val on = ArrayList<Int>()
        for (i in 3 until e.size - 3) {
            if (e[i] > floor && e[i] - e[i - 3] >= 5 && e[i] >= e[i - 1] && e[i] >= e[i + 1] - 0.5) {
                if (on.isEmpty() || i - on.last() > 8) on += i
            }
        }
        return on
    }

    // ------------------------------------------------------------------ saturation

    /**
     * Pente (dB/s) de l'extinction de chaque note qui n'est suivie d'aucune autre attaque pendant 450 ms.
     * Un son propre s'éteint vite ; un son saturé (et comprimé) tient presque sans baisser.
     */
    internal fun sustainSlopes(e: DoubleArray, onsets: List<Int>, floor: Double): List<Double> {
        val out = ArrayList<Double>()
        for (k in onsets.indices) {
            val i = onsets[k]
            val next = if (k + 1 < onsets.size) onsets[k + 1] else e.size
            if (next - i < 45 || i + 45 > e.size) continue
            var ok = true
            for (j in i + 5 until i + 45) if (e[j] < floor) { ok = false; break }
            if (!ok) continue
            out += regressionSlope(e, i + 5, i + 45) / ENV_HOP_SEC
        }
        return out
    }

    private fun regressionSlope(y: DoubleArray, from: Int, to: Int): Double {
        val n = (to - from).toDouble()
        var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
        for (j in from until to) {
            val x = (j - from).toDouble()
            sx += x; sy += y[j]; sxx += x * x; sxy += x * y[j]
        }
        return (n * sxy - sx * sy) / (n * sxx - sx * sx)
    }

    /** Facteur de crête médian (crête / RMS) sur des tranches de 50 ms actives, en dB. */
    internal fun crestDb(x: FloatArray, sr: Int): Double {
        val n = (0.05 * sr).toInt()
        val frames = x.size / n
        val rms = DoubleArray(frames)
        val pk = DoubleArray(frames)
        for (f in 0 until frames) {
            var s = 0.0; var p = 0.0
            for (i in 0 until n) {
                val v = abs(x[f * n + i].toDouble())
                s += v * v
                if (v > p) p = v
            }
            rms[f] = sqrt(s / n)
            pk[f] = p
        }
        val db = DoubleArray(frames) { 20 * log10(rms[it] + 1e-9) }
        val top = db.max()
        val c = ArrayList<Double>()
        for (f in 0 until frames) if (db[f] > top - 45) c += 20 * log10(pk[f] / (rms[f] + 1e-9))
        return if (c.isEmpty()) 12.0 else median(c)
    }

    // ------------------------------------------------------------------ égalisation

    internal fun bandRanges(instrument: Instrument): List<IntRange> = when (instrument) {
        Instrument.GUITAR -> listOf(80..249, 250..1499, 1500..4499, 4500..8999)
        Instrument.BASS -> listOf(40..149, 150..799, 800..2499, 2500..5999)
    }

    private fun bandLevels(
        x: FloatArray, sr: Int, env: DoubleArray, top: Double, instrument: Instrument,
    ): Pair<BandLevels, Double> {
        val n = 8192
        val fft = Fft(n)
        val win = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val power = DoubleArray(n / 2 + 1)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        var count = 0
        val hopFrames = 20 // une fenêtre toutes les 200 ms
        var f = 0
        while (f < env.size) {
            val start = f * (ENV_HOP_SEC * sr).toInt()
            if (env[f] > top - 45 && start + n <= x.size) {
                for (i in 0 until n) {
                    re[i] = x[start + i] * win[i]
                    im[i] = 0.0
                }
                fft.forward(re, im)
                for (k in 0..n / 2) power[k] += re[k] * re[k] + im[k] * im[k]
                count++
            }
            f += hopFrames
        }
        require(count > 0) { "Aucun passage assez fort pour mesurer le timbre." }
        val ranges = bandRanges(instrument)
        val binHz = sr.toDouble() / n
        val energy = ranges.map { r ->
            var e = 0.0
            for (k in 1..n / 2) if (k * binHz >= r.first && k * binHz < r.last + 1) e += power[k]
            e
        }
        val mid = energy[1] + 1e-30
        val rel = DoubleArray(4) { 10 * log10((energy[it] + 1e-30) / mid) }
        var num = 0.0; var den = 0.0
        for (k in 1..n / 2) {
            val hz = k * binHz
            if (hz in 40.0..10000.0) { num += hz * power[k]; den += power[k] }
        }
        val names = listOf("Graves", "Médiums", "Aigus", "Présence")
        return BandLevels(names, ranges, rel) to (num / (den + 1e-30))
    }

    // ------------------------------------------------------------------ réverbération

    /**
     * Cherche les endroits où le son s'arrête net (étouffement de la main, fin de note coupée) et mesure ce qui
     * reste ensuite : sans réverbération la queue tombe sous le bruit, avec elle elle décroît lentement.
     */
    internal fun estimateReverb(e: DoubleArray, onsets: List<Int>, top: Double): ReverbEstimate {
        val levels = ArrayList<Double>()
        val slopes = ArrayList<Double>()
        var i = 2
        while (i < e.size - 40) {
            if (e[i - 2] > top - 35 && e[i - 2] - e[i + 2] >= 8) {
                val j = i + 2
                val nextOnset = onsets.firstOrNull { it > i && it < j + 36 }
                if (nextOnset == null) {
                    var s = 0.0
                    for (t in j + 5 until j + 35) s += e[t]
                    val level = s / 30 - e[i - 2]
                    // Un vrai arrêt laisse une queue bien plus faible que la note. Une simple baisse de niveau
                    // (note suivante plus douce, même sans nouvelle attaque) n'est pas un arrêt.
                    if (level <= -8) {
                        levels += level
                        slopes += regressionSlope(e, j + 5, j + 35) / ENV_HOP_SEC
                    }
                    i += 60
                    continue
                }
            }
            i++
        }
        if (levels.size < 4) {
            return ReverbEstimate(
                false, null, null, levels.size, Confidence.LOW,
                "Pas assez d'arrêts nets de notes pour mesurer une réverbération.",
            )
        }
        val lvl = median(levels)
        val slope = median(slopes)
        // Une réverbération s'éteint : queue audible mais qui décroît (RT60 de 0,15 à 7 s).
        val detected = lvl > -42 && slope < -8
        val decay = if (detected) (-60.0 / slope).coerceIn(0.15, 6.0) else null
        val conf = when {
            levels.size >= 10 -> Confidence.HIGH
            levels.size >= 5 -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        return ReverbEstimate(detected, decay, lvl, levels.size, conf)
    }

    // ------------------------------------------------------------------ delay

    private const val FLUX_HOP_SEC = 0.01
    private const val DELAY_THRESHOLD = 0.04

    /**
     * Autocorrélation du « flux spectral » (apparition de nouvelle énergie) : un delay recopie chaque note un peu
     * plus tard, ce qui fait ressortir un pic à ce retard. Un rythme régulier peut faire le même effet : c'est
     * pourquoi la confiance reste modérée.
     */
    internal fun estimateDelay(x: FloatArray, sr: Int, onProgress: (Float) -> Unit = {}): DelayEstimate {
        val flux = spectralFlux(x, sr, onProgress)
        if (flux.size < 200) return DelayEstimate(false, null, 0.0, Confidence.LOW)
        val mean = flux.average()
        val o = DoubleArray(flux.size) { flux[it] - mean }
        val n = Fft.nextPow2(2 * o.size)
        val fft = Fft(n)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (i in o.indices) re[i] = o[i]
        fft.forward(re, im)
        for (k in 0 until n) {
            re[k] = re[k] * re[k] + im[k] * im[k]
            im[k] = 0.0
        }
        fft.inverse(re, im)
        val r0 = re[0]
        if (r0 <= 0) return DelayEstimate(false, null, 0.0, Confidence.LOW)
        val lo = (0.12 / FLUX_HOP_SEC).toInt()
        val hiDelay = min((1.0 / FLUX_HOP_SEC).toInt(), o.size - 1)
        val hiCount = min((1.5 / FLUX_HOP_SEC).toInt(), o.size - 1)
        val seg = DoubleArray(hiCount - lo) { re[lo + it] / r0 }
        val half = 6
        val prom = DoubleArray(seg.size) { i ->
            val w = ArrayList<Double>()
            for (j in max(0, i - half)..min(seg.size - 1, i + half)) w += seg[j]
            seg[i] - median(w)
        }
        val searchLen = hiDelay - lo
        var maxProm = 0.0
        for (i in 0 until searchLen) maxProm = max(maxProm, prom[i])
        if (maxProm < DELAY_THRESHOLD) return DelayEstimate(false, null, maxProm, Confidence.LOW)

        fun isPeak(i: Int) = (i == 0 || prom[i] >= prom[i - 1]) && (i == prom.size - 1 || prom[i] >= prom[i + 1])
        // Un delay donne un pic au retard puis quelques répétitions qui s'éteignent. Un rythme régulier donne
        // au contraire une longue série de pics comparables : on ne peut alors pas le distinguer d'un écho.
        var significant = 0
        for (i in prom.indices) if (isPeak(i) && prom[i] >= max(DELAY_THRESHOLD, 0.5 * maxProm)) significant++
        if (significant > 4) {
            return DelayEstimate(
                false, null, maxProm, Confidence.LOW,
                "Rythme trop régulier : un écho de delay ne peut pas s'y distinguer.",
            )
        }
        // Plus petit retard dont le pic atteint 60 % du meilleur : évite de prendre un multiple du vrai retard.
        var best = -1
        for (i in 0 until searchLen) {
            if (isPeak(i) && prom[i] >= 0.6 * maxProm) { best = i; break }
        }
        if (best < 0) return DelayEstimate(false, null, maxProm, Confidence.LOW)
        val time = (lo + best) * FLUX_HOP_SEC
        val strength = prom[best]
        val conf = if (strength >= 0.1) Confidence.MEDIUM else Confidence.LOW
        return DelayEstimate(true, time, strength, conf)
    }

    private fun spectralFlux(x: FloatArray, sr: Int, onProgress: (Float) -> Unit): DoubleArray {
        val win = (0.02 * sr).toInt()
        val hop = (FLUX_HOP_SEC * sr).toInt()
        val n = Fft.nextPow2(win)
        val fft = Fft(n)
        val w = DoubleArray(win) { 0.5 - 0.5 * cos(2 * PI * it / (win - 1)) }
        val frames = (x.size - win) / hop
        val maxBin = min(n / 2, (8000.0 * n / sr).toInt())
        val prev = DoubleArray(maxBin)
        val out = DoubleArray(frames)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (f in 0 until frames) {
            val start = f * hop
            for (i in 0 until win) re[i] = x[start + i] * w[i]
            for (i in win until n) re[i] = 0.0
            java.util.Arrays.fill(im, 0.0)
            fft.forward(re, im)
            var flux = 0.0
            for (k in 0 until maxBin) {
                val s = ln(1.0 + 30.0 * sqrt(re[k] * re[k] + im[k] * im[k]))
                if (f > 0) flux += max(0.0, s - prev[k])
                prev[k] = s
            }
            out[f] = flux
            if (f % 2000 == 0) onProgress(f.toFloat() / frames)
        }
        return out
    }

    internal fun median(v: List<Double>): Double {
        val s = v.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }
}
