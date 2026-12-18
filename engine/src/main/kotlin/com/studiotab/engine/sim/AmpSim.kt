package com.studiotab.engine.sim

import com.studiotab.engine.plugpro.EffectDef
import com.studiotab.engine.plugpro.PlugProCatalog
import com.studiotab.engine.plugpro.PlugProPreset
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.sqrt

internal object BlockFactory {
    fun create(key: String, effect: EffectDef, sr: Double): Block = when (key) {
        "gate" -> GateBlock(sr)
        "comp" -> CompBlock(sr)
        "efx" -> if (effect.name == "Touch Wah") WahBlock(sr) else PedalBlock(sr, Pedals.voices[effect.name] ?: Pedals.voices.getValue("Crunch"), effect.name)
        "amp" -> AmpBlock(sr, effect.name)
        "cab" -> CabBlock(sr, effect.name)
        "eq" -> EqBlock(sr)
        "mod" -> when (effect.name) {
            "Phase 90", "Phase 100", "U-Vibe" -> PhaserBlock(sr, effect.name)
            "Tremolo", "Rotary" -> TremoloBlock(sr, effect.name)
            "Detune" -> DetuneBlock(sr)
            "Mono Octave" -> OctaveBlock(sr)
            else -> ChorusBlock(sr, effect.name)
        }
        "delay" -> DelayBlock(sr, effect.name)
        "reverb" -> ReverbBlock(sr, effect.name)
        else -> error("Module inconnu : $key")
    }
}

/**
 * Calibrage de volume : l'ampli ou la pédale est réglé à plat (tonalité, volume général au milieu) et on règle son
 * gain de sortie pour que le niveau d'une suite de notes pincées reste le même, quel que soit le réglage de gain.
 * Sans cela, monter le gain monterait aussi énormément le volume.
 */
internal object Calibrator {
    private val NEUTRAL = setOf(
        "Bass", "Middle", "Treble", "Presence", "Master", "Tone", "Cut", "Mid Freq", "Bright", "Level", "Volume", "Output",
        "Filter",
    )

    fun trim(key: String, effect: EffectDef, values: IntArray, sr: Double): Double {
        val flat = IntArray(values.size) { i ->
            val prm = effect.params[i]
            if (prm.name in NEUTRAL) 50.coerceAtMost(com.studiotab.engine.plugpro.PlugProValues.max(prm)) else values[i]
        }
        val bass = effect.name in setOf("Bass Mate", "AGL", "MLD")
        val input = TestSignals.plucks(
            sr.toInt(), 1.6, if (bass) TestSignals.BASS_NOTES else TestSignals.GUITAR_NOTES, 0.4, 0.3, 0.1,
        )
        val block = BlockFactory.create(key, effect, sr)
        block.configure(ModuleConfig(effect, true, flat, 1.0))
        val work = input.copyOf()
        var i = 0
        while (i < work.size) { val n = minOf(256, work.size - i); val t = work.copyOfRange(i, i + n); block.process(t, n); t.copyInto(work, i); i += n }
        val skip = (0.1 * sr).toInt()
        val outRms = TestSignals.rms(work, skip)
        val inRms = TestSignals.rms(input, skip)
        return if (outRms < 1e-6) 1.0 else (inRms / outRms).coerceIn(0.03, 30.0)
    }
}

/**
 * Simulateur d'ampli et d'effets : joue un [PlugProPreset] sur un signal mono (la guitare ou la basse).
 *
 * Les voicings (courbes de saturation, filtres des baffles, durées de réverbération…) sont des ESTIMATIONS faites
 * sans pouvoir comparer à l'appareil : ils donnent l'esprit de chaque ampli, pas une copie du Plug Pro.
 *
 * Fils d'exécution : [setPreset] peut être appelé depuis n'importe quel fil (il prépare les blocs hors de l'audio) ;
 * [process] est appelé par le fil audio uniquement et n'alloue rien.
 */
class AmpSim(val sampleRate: Int) {
    private val sr = sampleRate.toDouble()

    private class Slot(val key: String, val head: Int) {
        var block: Block? = null
        var enabled = false
        var effectPos = -1
    }

    private class Item(val key: String, val newBlock: Block?, val enabled: Boolean, val cfg: ModuleConfig, val effectPos: Int)
    private class Update(val items: List<Item>, val order: IntArray, val masterGain: Float)

    private val slots = PlugProCatalog.modules.associate { it.key to Slot(it.key, it.head) }
    private val byHead = slots.values.associateBy { it.head }
    private var order = IntArray(0)
    private var masterGain = 1f
    private val queue = ConcurrentLinkedQueue<Update>()
    private val known = HashMap<String, Int>()
    private val trimCache = HashMap<String, Double>()
    private var work = FloatArray(4096)

    /** Gain d'entrée (dB) à régler selon le niveau de la guitare ; lisible depuis n'importe quel fil. */
    @Volatile var inputGainDb: Double = 0.0

    /** Dernier niveau crête mesuré à l'entrée et à la sortie (pour les voyants). */
    @Volatile var inputPeak: Float = 0f
    @Volatile var outputPeak: Float = 0f

    @Synchronized
    fun setPreset(preset: PlugProPreset) {
        val items = ArrayList<Item>()
        for (m in preset.modules) {
            val key = m.def.key
            var trim = 1.0
            if (key == "amp" || key == "efx") {
                val relevant = m.values.joinToString(",") + "|" + m.effectPos
                // Seuls le gain et le choix de l'effet comptent : on ne recalibre pas quand on touche la tonalité.
                val sig = key + m.effectPos + ":" + m.effect.params.indices.filter { i ->
                    m.effect.params[i].name !in setOf("Bass", "Middle", "Treble", "Presence", "Master", "Tone", "Cut", "Mid Freq", "Bright", "Level", "Volume", "Output", "Filter")
                }.joinToString(",") { m.values[it].toString() }
                trim = trimCache.getOrPut(sig) { Calibrator.trim(key, m.effect, m.values, sr) }
                if (relevant.isEmpty()) trim = 1.0
            }
            val cfg = ModuleConfig(m.effect, m.enabled, m.values.copyOf(), trim)
            val create = known[key] != m.effectPos
            val block = if (create) BlockFactory.create(key, m.effect, sr).also { it.configure(cfg) } else null
            known[key] = m.effectPos
            items += Item(key, block, m.enabled, cfg, m.effectPos)
        }
        val gain = Math.pow(10.0, ((preset.master - 50) / 50.0 * 12.0) / 20.0).toFloat()
        queue.add(Update(items, preset.order.toIntArray(), gain))
    }

    /** Traite [n] échantillons mono de [input] et écrit la sortie stéréo (même signal à gauche et à droite). */
    fun process(input: FloatArray, outL: FloatArray, outR: FloatArray, n: Int) {
        drainUpdates()
        if (work.size < n) work = FloatArray(n)
        val g = Math.pow(10.0, inputGainDb / 20.0).toFloat()
        var inPeak = 0f
        for (i in 0 until n) {
            val v = input[i] * g
            work[i] = v
            val a = abs(v)
            if (a > inPeak) inPeak = a
        }
        inputPeak = inPeak
        for (head in order) {
            val slot = byHead[head] ?: continue
            val block = slot.block ?: continue
            if (slot.enabled) block.process(work, n)
        }
        var outPeak = 0f
        for (i in 0 until n) {
            var v = work[i] * masterGain
            if (v != v) v = 0f
            if (abs(v) > 0.8f) v = softLimit(v)
            outL[i] = v
            outR[i] = v
            val a = abs(v)
            if (a > outPeak) outPeak = a
        }
        outputPeak = outPeak
    }

    private fun softLimit(v: Float): Float {
        val s = if (v < 0) -1f else 1f
        val a = abs(v) - 0.8f
        return s * (0.8f + 0.2f * fastTanh(a / 0.2f))
    }

    private fun drainUpdates() {
        while (true) {
            val u = queue.poll() ?: break
            for (it in u.items) {
                val slot = slots.getValue(it.key)
                if (it.newBlock != null) slot.block = it.newBlock else slot.block?.configure(it.cfg)
                slot.enabled = it.enabled
                slot.effectPos = it.effectPos
            }
            order = u.order
            masterGain = u.masterGain
        }
    }

    /** Version hors ligne : traite tout un signal mono et le renvoie (gain de sortie compris). */
    fun render(input: FloatArray, preset: PlugProPreset, block: Int = 512): FloatArray {
        setPreset(preset)
        val out = FloatArray(input.size)
        val inBuf = FloatArray(block)
        val l = FloatArray(block)
        val r = FloatArray(block)
        var i = 0
        while (i < input.size) {
            val n = minOf(block, input.size - i)
            System.arraycopy(input, i, inBuf, 0, n)
            process(inBuf, l, r, n)
            System.arraycopy(l, 0, out, i, n)
            i += n
        }
        return out
    }

    private fun unused() = sqrt(0.0)
}
