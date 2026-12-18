package com.studiotab.engine.plugpro

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** État d'un module (ampli, delay…) : quel effet, allumé ou non, et ses réglages en valeurs brutes. */
class ModuleState(val def: ModuleDef, var effectPos: Int, var enabled: Boolean, var values: IntArray) {
    val effect: EffectDef get() = def.effects[effectPos]

    fun copy() = ModuleState(def, effectPos, enabled, values.copyOf())
}

/**
 * Un preset du Plug Pro, tel qu'on l'édite : un état par module, le niveau général et l'ordre des modules.
 *
 * Les valeurs sont les valeurs brutes du fil (0..100 pour presque tout, voir [ParamKind]) : c'est exactement
 * ce que l'on envoie en CC et ce que l'on lit dans le preset.
 */
class PlugProPreset(
    val modules: List<ModuleState>,
    var master: Int,
    /** En-têtes de module (1..9) dans l'ordre de la chaîne d'effets. */
    var order: List<Int>,
) {
    fun module(key: String) = modules.first { it.def.key == key }

    fun copy() = PlugProPreset(modules.map { it.copy() }, master, order.toList())

    // ------------------------------------------------------------------ modification

    /** Change d'effet dans un module : les réglages repartent des valeurs par défaut du nouvel effet. */
    fun selectEffect(key: String, pos: Int) {
        val m = module(key)
        require(pos in m.def.effects.indices)
        m.effectPos = pos
        m.values = defaultsOf(m.def.effects[pos])
    }

    fun setValue(key: String, paramIndex: Int, value: Int) {
        val m = module(key)
        m.values[paramIndex] = value.coerceIn(0, maxOf(1, if (m.effect.params[paramIndex].kind == ParamKind.SWITCH) m.effect.params[paramIndex].switchLabels.size - 1 else 100))
    }

    // ------------------------------------------------------------------ envoi

    /** Messages qui recréent un module sur l'appareil : l'en-tête (effet + marche) puis chaque réglage. */
    fun messagesForModule(m: ModuleState): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        out += PlugProProtocol.setModuleHead(m.def, m.effect.index, m.enabled)
        m.effect.params.forEachIndexed { i, p -> if (p.cc >= 0) out += PlugProProtocol.setParam(p, m.values[i]) }
        return out
    }

    /**
     * Tous les messages qui amènent l'appareil dans cet état, dans l'ordre utilisé par Mightier Amp :
     * niveau général, chaque module, puis (si [includeOrder]) l'ordre de la chaîne. Ne contient PAS la commande d'enregistrement.
     */
    fun messagesFull(includeOrder: Boolean = true): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        out += PlugProProtocol.setMasterLevel(master)
        for (m in modules) out += messagesForModule(m)
        if (includeOrder) out += PlugProProtocol.setModuleOrder(order)
        return out
    }

    companion object {
        /** Ordre par défaut de la chaîne : gate, comp, mod, efx, amp, cab, eq, reverb, delay. */
        val DEFAULT_ORDER = listOf(5, 1, 6, 2, 3, 9, 4, 8, 7)

        // Positions dans le bloc de données d'un preset.
        private const val PAYLOAD_MASTER = 84
        private const val PAYLOAD_LINK1 = 89
        private const val PAYLOAD_MIN_SIZE = PAYLOAD_LINK1 + 9

        fun defaultsOf(e: EffectDef) = IntArray(e.params.size) { e.params[it].default }

        /** Preset de départ : premier effet de chaque module, réglages par défaut. */
        fun defaults(): PlugProPreset {
            val mods = PlugProCatalog.modules.map { d ->
                ModuleState(d, 0, d.key != "comp" && d.key != "efx" && d.key != "mod" && d.key != "delay", defaultsOf(d.effects[0]))
            }
            return PlugProPreset(mods, 50, DEFAULT_ORDER)
        }

        /** Lit le bloc de données d'un preset renvoyé par l'appareil. Retourne null si le bloc est trop court. */
        fun fromPayload(nux: IntArray): PlugProPreset? {
            if (nux.size <= PAYLOAD_MASTER) return null
            val mods = PlugProCatalog.modules.map { d ->
                val head = nux[d.head]
                val idx = head and 0x3F
                val pos = d.effects.indexOfFirst { it.index == idx }.takeIf { it >= 0 } ?: 0
                val e = d.effects[pos]
                val vals = IntArray(e.params.size) { i ->
                    val at = e.params[i].payloadIndex
                    if (at < nux.size) nux[at] else e.params[i].default
                }
                ModuleState(d, pos, (head and 0x40) == 0, vals)
            }
            val order = if (nux.size >= PAYLOAD_MIN_SIZE) {
                val o = (0 until 9).map { nux[PAYLOAD_LINK1 + it] }
                if (o.sorted() == (1..9).toList()) o else DEFAULT_ORDER
            } else DEFAULT_ORDER
            return PlugProPreset(mods, nux[PAYLOAD_MASTER].coerceIn(0, 100), order)
        }
    }
}

/** Assemble les morceaux d'un preset reçus un par un. */
class PresetAssembler {
    private val pieces = HashMap<Int, Array<IntArray?>>()

    /** Retourne le bloc complet quand tous les morceaux du preset sont arrivés, sinon null. */
    fun add(piece: PlugProProtocol.Incoming.PresetPiece): Pair<Int, IntArray>? {
        if (piece.total == 0 || piece.part >= piece.total) return null
        var arr = pieces[piece.preset]
        if (arr == null || arr.size != piece.total) {
            arr = arrayOfNulls(piece.total)
            pieces[piece.preset] = arr
        }
        arr[piece.part] = piece.payload
        if (arr.any { it == null }) return null
        pieces.remove(piece.preset)
        val all = ArrayList<Int>()
        for (a in arr) a!!.forEach { all += it }
        return piece.preset to all.toIntArray()
    }
}

/** Écriture : garde-fou. Seul l'emplacement réservé peut être enregistré, et seulement après confirmation. */
class SaveGuard(val reservedSlot: Int) {
    init {
        require(reservedSlot in 0 until PlugProProtocol.PRESET_COUNT)
    }

    sealed interface Decision {
        data object Allowed : Decision
        class Refused(val reason: String) : Decision
    }

    fun check(slot: Int, confirmed: Boolean): Decision = when {
        slot != reservedSlot ->
            Decision.Refused("Seul le preset ${reservedSlot + 1} est réservé à Studio Tab : le preset ${slot + 1} ne sera pas modifié.")
        !confirmed -> Decision.Refused("Écriture non confirmée.")
        else -> Decision.Allowed
    }

    /** Message d'enregistrement, ou une erreur si le garde-fou refuse. */
    fun saveMessage(slot: Int, confirmed: Boolean): ByteArray = when (val d = check(slot, confirmed)) {
        Decision.Allowed -> PlugProProtocol.savePreset(slot)
        is Decision.Refused -> throw IllegalStateException(d.reason)
    }
}

// ---------------------------------------------------------------------- conversions et libellés

object PlugProValues {
    // Durées de delay en secondes aux positions 0, 25, 50, 75 et 100 du curseur (tables de Mightier Amp).
    private val TEMPO_TABLE = doubleArrayOf(.07972789115646259, .16124716553287982, .5031292517006802, .7398412698412699, .9902292)
    private val TEMPO_TABLE_ANALOG = doubleArrayOf(0.0402708333333333, 0.1602916666666667, 0.2803125, 0.3307291666666667, 0.4007708333333333)
    private val TEMPO_TABLE_TAPE = doubleArrayOf(0.0533125, 0.1883125, 0.3980416666666667, 0.4881458333333333, 0.5459375)
    private val TEMPO_TABLE_MOD = doubleArrayOf(0.01825, 0.198292, 0.5982083, 1.0399583, 1.1918125)

    private fun tempoTable(kind: ParamKind): DoubleArray? = when (kind) {
        ParamKind.TEMPO -> TEMPO_TABLE
        ParamKind.TEMPO_ANALOG -> TEMPO_TABLE_ANALOG
        ParamKind.TEMPO_TAPE -> TEMPO_TABLE_TAPE
        ParamKind.TEMPO_MOD -> TEMPO_TABLE_MOD
        else -> null
    }

    /** Durée de delay (secondes) correspondant à la position [wire] du curseur. */
    fun delaySeconds(kind: ParamKind, wire: Int): Double {
        val t = tempoTable(kind) ?: return wire.toDouble()
        val x = wire.coerceIn(0, 100) / 25.0
        val lo = x.toInt().coerceAtMost(3)
        val frac = x - lo
        return t[lo] * (1 - frac) + t[lo + 1] * frac
    }

    /** Position du curseur (0..100) qui donne le plus près possible la durée [seconds], et la durée réellement obtenue. */
    fun delayWireFor(kind: ParamKind, seconds: Double): Int {
        val t = tempoTable(kind) ?: return 50
        if (seconds <= t[0]) return 0
        if (seconds >= t[4]) return 100
        var seg = 0
        while (seg < 3 && seconds > t[seg + 1]) seg++
        return (25 * (seg + (seconds - t[seg]) / (t[seg + 1] - t[seg]))).roundToInt().coerceIn(0, 100)
    }

    /** Valeur « humaine » (dB, Hz, secondes…) d'une valeur brute, quand elle existe. */
    fun toHuman(kind: ParamKind, wire: Int): Double = when (kind) {
        ParamKind.DB12 -> wire / 100.0 * 24 - 12
        ParamKind.DB15 -> wire / 100.0 * 30 - 15
        ParamKind.LOWFREQ -> wire / 100.0 * 280 + 20
        ParamKind.HIGHFREQ -> 10.0.pow(log10(5000.0) + (log10(20000.0) - log10(5000.0)) * (wire / 100.0))
        ParamKind.TEMPO, ParamKind.TEMPO_ANALOG, ParamKind.TEMPO_TAPE, ParamKind.TEMPO_MOD -> delaySeconds(kind, wire)
        else -> wire.toDouble()
    }

    fun label(p: ParamDef, wire: Int): String = when (p.kind) {
        ParamKind.PERCENT -> "$wire"
        ParamKind.TEMPO, ParamKind.TEMPO_ANALOG, ParamKind.TEMPO_TAPE, ParamKind.TEMPO_MOD ->
            "${(delaySeconds(p.kind, wire) * 1000).roundToInt()} ms"
        ParamKind.DB12, ParamKind.DB15 -> "%+.1f dB".format(java.util.Locale.FRANCE, toHuman(p.kind, wire))
        ParamKind.LOWFREQ -> "${toHuman(p.kind, wire).roundToInt()} Hz"
        ParamKind.HIGHFREQ -> {
            val hz = toHuman(p.kind, wire)
            if (hz >= 1000) "%.1f kHz".format(java.util.Locale.FRANCE, hz / 1000) else "${hz.roundToInt()} Hz"
        }
        ParamKind.SWITCH -> p.switchLabels.getOrElse(wire) { "$wire" }
    }

    /** Valeur maximale du curseur (valeurs brutes de 0 à ce maximum). */
    fun max(p: ParamDef): Int = if (p.kind == ParamKind.SWITCH) p.switchLabels.size - 1 else 100
}
