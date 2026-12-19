package com.studiotab.engine

import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mélangeur de pistes : volume, muet et solo. Les gains changent en douceur (rampe linéaire sur le bloc demandé)
 * pour éviter les claquements. Les réglages peuvent être modifiés depuis n'importe quel thread ;
 * [mix] est appelé par un seul thread à la fois.
 */
class Mixer(private val sources: List<PcmSource>) {
    val size: Int = sources.size
    val frames: Long = sources.maxOfOrNull { it.frames } ?: 0L

    @Volatile private var volumes = FloatArray(size) { 1f }
    @Volatile private var muted = BooleanArray(size)
    @Volatile private var solo = BooleanArray(size)

    private val applied = FloatArray(size) { 1f }
    private var tmpL = FloatArray(0)
    private var tmpR = FloatArray(0)

    fun setVolume(i: Int, v: Float) { volumes = volumes.copyOf().also { it[i] = v.coerceIn(0f, 1.5f) } }
    fun setMuted(i: Int, m: Boolean) { muted = muted.copyOf().also { it[i] = m } }
    fun setSolo(i: Int, s: Boolean) { solo = solo.copyOf().also { it[i] = s } }

    fun volume(i: Int) = volumes[i]
    fun isMuted(i: Int) = muted[i]
    fun isSolo(i: Int) = solo[i]

    /** Applique tout de suite les gains cibles (sans rampe) : au chargement, ou avant un export. */
    fun snapGains() {
        for (i in 0 until size) applied[i] = targetGain(i)
    }

    /** Gain réellement appliqué à la piste [i] : s'il y a un solo, seules les pistes en solo sonnent. */
    fun targetGain(i: Int): Float {
        val s = solo
        val anySolo = s.any { it }
        val audible = if (anySolo) s[i] else !muted[i]
        return if (audible) volumes[i] else 0f
    }

    /** Écrit [count] échantillons du mélange à partir de [start] dans [outL]/[outR] (à partir de [outOffset]). */
    fun mix(start: Long, count: Int, outL: FloatArray, outR: FloatArray, outOffset: Int = 0) {
        java.util.Arrays.fill(outL, outOffset, outOffset + count, 0f)
        java.util.Arrays.fill(outR, outOffset, outOffset + count, 0f)
        if (tmpL.size < count) {
            tmpL = FloatArray(count)
            tmpR = FloatArray(count)
        }
        for (t in 0 until size) {
            val target = targetGain(t)
            val from = applied[t]
            if (target == 0f && from == 0f) continue
            sources[t].read(start, count, tmpL, tmpR)
            val step = (target - from) / count
            var g = from
            for (i in 0 until count) {
                g += step
                outL[outOffset + i] += tmpL[i] * g
                outR[outOffset + i] += tmpR[i] * g
            }
            applied[t] = target
        }
        for (i in outOffset until outOffset + count) {
            outL[i] = outL[i].coerceIn(-1f, 1f)
            outR[i] = outR[i].coerceIn(-1f, 1f)
        }
    }
}

/** Boucle A-B, en échantillons ; [a] < [b]. */
data class Loop(val a: Long, val b: Long) {
    init { require(a in 0 until b) }
    val length: Long get() = b - a
}

/**
 * Compte à rebours : [beats] clics espacés de [beatFrames] échantillons, après un court silence de [LEAD_FRAMES]
 * (le temps que la carte son démarre). La musique reprend pile un temps après le dernier clic.
 */
class CountIn(val beats: Int, val beatFrames: Int) {
    init { require(beats >= 1 && beatFrames >= 1) }

    /** Durée totale avant la musique, en échantillons. */
    val totalFrames: Long get() = LEAD_FRAMES + beats.toLong() * beatFrames

    /** Numéro du temps (1..[beats]) en cours à l'échantillon [frame] du compte à rebours ; 0 s'il est terminé. */
    fun beatAt(frame: Long): Int = when {
        frame >= totalFrames -> 0
        frame < LEAD_FRAMES -> 1
        else -> ((frame - LEAD_FRAMES) / beatFrames + 1).toInt().coerceIn(1, beats)
    }

    /** Écrit le clic à l'échantillon [frame] du compte à rebours (silence entre les clics). */
    fun sample(frame: Long): Float {
        if (frame < LEAD_FRAMES || frame >= totalFrames) return 0f
        val rel = frame - LEAD_FRAMES
        val beat = (rel / beatFrames).toInt()
        val t = (rel % beatFrames).toInt()
        if (t >= CLICK_FRAMES) return 0f
        val freq = if (beat == 0) ACCENT_HZ else CLICK_HZ
        val env = exp(-t / (0.010 * SAMPLE_RATE)) * (if (t < 20) t / 20.0 else 1.0)
        return (CLICK_LEVEL * env * sin(2.0 * Math.PI * freq * t / SAMPLE_RATE)).toFloat()
    }

    companion object {
        const val SAMPLE_RATE = 44100
        const val LEAD_FRAMES = 2646 // 60 ms
        const val CLICK_FRAMES = 2205 // 50 ms
        const val ACCENT_HZ = 1760.0
        const val CLICK_HZ = 1320.0
        const val CLICK_LEVEL = 0.7f
    }
}

/**
 * Cœur de lecture : produit l'audio à envoyer à la carte son (aucune dépendance Android).
 *
 * - Vitesse 100 % : lecture directe du mélange.
 * - Autre vitesse : étirement temporel par WSOLA (recouvrement et addition synchronisés sur la forme d'onde),
 *   appliqué UNE FOIS sur le mélange des pistes — la hauteur des notes ne change pas et les pistes restent synchrones.
 * - Boucle A-B : le passage B → A est continu (les lectures « s'enroulent » dans la boucle).
 *
 * [render] doit être appelé par un seul thread ; les autres méthodes sont utilisables de n'importe quel thread.
 */
class PlayerCore(val mixer: Mixer) {
    val totalFrames: Long = mixer.frames

    @Volatile var speed: Float = 1f
        set(v) { field = v.coerceIn(MIN_SPEED, MAX_SPEED) }
    @Volatile var loop: Loop? = null
    @Volatile var masterTarget: Float = 1f

    /** Position de lecture approximative, en échantillons. */
    @Volatile var position: Long = 0L
        private set
    @Volatile var ended: Boolean = false
        private set

    @Volatile private var pendingSeek: Long = -1L

    // ── compte à rebours ──
    private val plannedCount = AtomicReference<CountIn?>(null)
    @Volatile private var cancelCount = false
    private var activeCount: CountIn? = null

    /** Compte à rebours en cours ou terminé (conservé jusqu'au suivant) ; null s'il n'y en a pas eu. */
    @Volatile var countIn: CountIn? = null
        private set

    /** Échantillons du compte à rebours déjà produits (sans tenir compte du tampon de la carte son). */
    @Volatile var countFramesDone: Long = 0L
        private set

    /** Joue [count] avant la musique, à partir de la prochaine lecture de blocs. La musique reprend ensuite à [position]. */
    fun startCountIn(count: CountIn) {
        cancelCount = false
        countFramesDone = 0L
        countIn = count
        plannedCount.set(count)
    }

    /** Abandonne le compte à rebours (pause, nouveau déplacement). */
    fun cancelCountIn() {
        plannedCount.set(null)
        cancelCount = true
        countIn = null
        countFramesDone = 0L
    }

    fun seek(frame: Long) {
        pendingSeek = frame.coerceIn(0L, maxOf(0L, totalFrames))
        ended = false
    }

    // ── état du thread de rendu ──
    private var analysisPos = 0.0
    private var master = 1f
    private val fifoL = FloatArray(FIFO)
    private val fifoR = FloatArray(FIFO)
    private var fifoCount = 0

    private var hasPrev = false
    private val tailL = FloatArray(HOP)
    private val tailR = FloatArray(HOP)
    private val refM = FloatArray(HOP)
    private val candL = FloatArray(FRAME + 2 * TOL)
    private val candR = FloatArray(FRAME + 2 * TOL)
    private val candM = FloatArray(FRAME + 2 * TOL)
    private val blockL = FloatArray(HOP)
    private val blockR = FloatArray(HOP)
    private val window = FloatArray(FRAME) { (0.5 - 0.5 * cos(2.0 * Math.PI * it / FRAME)).toFloat() }

    fun render(outL: FloatArray, outR: FloatArray, count: Int) {
        var done = 0
        while (done < count) {
            val n = minOf(count - done, MAX_RENDER)
            renderChunk(outL, outR, done, n)
            done += n
        }
    }

    private fun renderChunk(outL: FloatArray, outR: FloatArray, offset0: Int, count0: Int) {
        var offset = offset0
        var count = count0
        if (cancelCount) {
            activeCount = null
            cancelCount = false
        }
        plannedCount.getAndSet(null)?.let { activeCount = it }
        val ci = activeCount
        if (ci != null) {
            var done = countFramesDone
            val n = minOf(count.toLong(), ci.totalFrames - done).toInt()
            for (i in 0 until n) {
                val v = ci.sample(done + i)
                outL[offset + i] = v
                outR[offset + i] = v
            }
            done += n
            countFramesDone = done
            offset += n
            count -= n
            if (done >= ci.totalFrames) activeCount = null
            if (count == 0) return
        }
        val seekTo = pendingSeek
        if (seekTo >= 0) {
            pendingSeek = -1L
            analysisPos = seekTo.toDouble()
            fifoCount = 0
            hasPrev = false
        }
        while (fifoCount < count && !finished()) produce()

        val take = minOf(count, fifoCount)
        System.arraycopy(fifoL, 0, outL, offset, take)
        System.arraycopy(fifoR, 0, outR, offset, take)
        for (i in take until count) {
            outL[offset + i] = 0f
            outR[offset + i] = 0f
        }
        System.arraycopy(fifoL, take, fifoL, 0, fifoCount - take)
        System.arraycopy(fifoR, take, fifoR, 0, fifoCount - take)
        fifoCount -= take

        // Volume général (fondu à la mise en pause / reprise).
        val target = masterTarget
        if (master != target || target != 1f) {
            val step = (target - master) / count
            var g = master
            for (i in 0 until count) {
                g += step
                outL[offset + i] *= g
                outR[offset + i] *= g
            }
            master = target
        }

        if (finished() && fifoCount == 0) ended = true
        position = (analysisPos - fifoCount * speed).toLong().coerceIn(0L, totalFrames)
    }

    private fun finished(): Boolean = loop == null && analysisPos >= totalFrames

    private fun produce() {
        if (speed == 1f) produceDirect() else produceStretched()
    }

    /** Lecture à vitesse normale. */
    private fun produceDirect() {
        readWrapped(analysisPos.toLong(), HOP, blockL, blockR)
        if (hasPrev) {
            // On vient de la lecture étirée : on termine son dernier demi-segment en fondu.
            for (i in 0 until HOP) {
                blockL[i] = tailL[i] + window[i] * blockL[i]
                blockR[i] = tailR[i] + window[i] * blockR[i]
            }
            hasPrev = false
        }
        push(blockL, blockR, HOP)
        advance(HOP.toDouble())
    }

    /** Lecture ralentie ou accélérée (WSOLA). */
    private fun produceStretched() {
        val nominal = analysisPos.toLong()
        readWrapped(nominal - TOL, FRAME + 2 * TOL, candL, candR)
        for (i in candM.indices) candM[i] = 0.5f * (candL[i] + candR[i])

        var best = TOL
        if (hasPrev) best = bestOffset()

        for (k in 0 until HOP) {
            blockL[k] = tailL[k] + window[k] * candL[best + k]
            blockR[k] = tailR[k] + window[k] * candR[best + k]
            tailL[k] = window[HOP + k] * candL[best + HOP + k]
            tailR[k] = window[HOP + k] * candR[best + HOP + k]
            refM[k] = candM[best + HOP + k]
        }
        hasPrev = true
        push(blockL, blockR, HOP)
        advance(HOP * speed.toDouble())
    }

    /** Position (dans [candM]) qui prolonge le mieux le segment précédent : corrélation normalisée maximale. */
    private fun bestOffset(): Int {
        var best = TOL
        var bestScore = -Double.MAX_VALUE
        fun score(s: Int): Double {
            var dot = 0.0
            var energy = 1e-9
            for (i in 0 until HOP) {
                val c = candM[s + i]
                dot += refM[i] * c
                energy += c * c
            }
            return dot / sqrt(energy)
        }
        // Recherche grossière (un candidat sur trois), puis affinée autour du meilleur.
        var s = 0
        while (s <= 2 * TOL) {
            val sc = score(s)
            if (sc > bestScore) { bestScore = sc; best = s }
            s += 3
        }
        val lo = maxOf(0, best - 2)
        val hi = minOf(2 * TOL, best + 2)
        for (c in lo..hi) {
            val sc = score(c)
            if (sc > bestScore) { bestScore = sc; best = c }
        }
        return best
    }

    private fun advance(frames: Double) {
        analysisPos += frames
        val l = loop
        if (l != null && analysisPos >= l.b) {
            analysisPos = l.a + (analysisPos - l.b) % l.length
        }
    }

    private fun push(l: FloatArray, r: FloatArray, n: Int) {
        System.arraycopy(l, 0, fifoL, fifoCount, n)
        System.arraycopy(r, 0, fifoR, fifoCount, n)
        fifoCount += n
    }

    /** Lit le mélange ; dans une boucle A-B, ce qui dépasse B reprend à A. */
    private fun readWrapped(start: Long, count: Int, outL: FloatArray, outR: FloatArray) {
        val l = loop
        if (l == null) {
            mixer.mix(start, count, outL, outR)
            return
        }
        var done = 0
        while (done < count) {
            var pos = start + done
            if (pos >= l.b) pos = l.a + (pos - l.b) % l.length
            val run = minOf((count - done).toLong(), if (pos < l.b) l.b - pos else (count - done).toLong()).toInt()
            mixer.mix(pos, run, outL, outR, done)
            done += run
        }
    }

    companion object {
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 1.25f

        const val HOP = 1024
        const val FRAME = 2 * HOP
        /** Décalage maximal de recherche (≈ 17 ms) : couvre la période de la note la plus grave de la basse. */
        const val TOL = 768
        private const val FIFO = 16384
        private const val MAX_RENDER = 4096
    }
}
