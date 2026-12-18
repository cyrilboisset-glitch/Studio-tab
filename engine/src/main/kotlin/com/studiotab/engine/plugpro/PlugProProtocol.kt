package com.studiotab.engine.plugpro

/**
 * Protocole du NUX Mighty Plug Pro : construction des messages à envoyer et lecture de ceux qu'il renvoie.
 *
 * Numéros de CC, types de SysEx et formats d'après Mightier Amp (© 2020-2021 Dian Iliev, licence MIT).
 * Aucun de ces éléments n'a été vérifié sur un vrai Plug Pro par l'auteur de ce code : voir les tests.
 */
object PlugProProtocol {
    /** Service et caractéristique MIDI BLE standard. */
    const val MIDI_SERVICE_UUID = "03b80e5a-ede8-4b33-a751-6ce34ec4c700"
    const val MIDI_CHARACTERISTIC_UUID = "7772e5db-3868-4112-a1a9-f2669d106bf3"

    /** Nom Bluetooth annoncé par le Plug Pro. */
    const val DEVICE_NAME_FRAGMENT = "MIGHTY PLUG PRO"

    const val PRESET_COUNT = 7

    // --- SysEx ---
    private const val MANUFACTURER = 0x43
    private const val MODEL = 0x58
    private const val PRIVACY_PUBLIC = 0x00
    private const val PRIVACY_PUBLIC_REPLY = 0x10
    private const val PRIVACY_PRIVATE = 0x70

    private const val DIR_GET = 0
    private const val DIR_SET = 1
    private const val DIR_REQ = 2

    private const val MSG_PRESET = 0x0B
    private const val MSG_CURPRESET = 0x0C
    private const val MSG_MODULELINK = 0x0D
    private const val MSG_TUNER_SETTINGS = 0x6F
    private const val MSG_SPEC_CMD = 0x75

    /** Commande « enregistrer le preset » (sous-commande de SPEC_CMD). */
    private const val SYSCMD_SAVE = 48

    // --- Control Change ---
    const val CC_TUNER_STATE = 11
    const val CC_TUNER_NOTE = 12
    const val CC_TUNER_STRING = 71
    const val CC_TUNER_CENTS = 72
    const val CC_MASTER = 73

    private fun sysExPro(msg: Int, dir: Int, data: IntArray = IntArray(0)): ByteArray =
        BleMidi.sysEx(intArrayOf(MANUFACTURER, MODEL, PRIVACY_PRIVATE, msg, dir) + data)

    /** Demande la version du firmware (message public, sert aussi de « bonjour »). */
    fun requestFirmware(): ByteArray = BleMidi.sysEx(intArrayOf(MANUFACTURER, MODEL, PRIVACY_PUBLIC))

    /** Demande le contenu du preset [index] (0 à 6). */
    fun requestPreset(index: Int): ByteArray {
        require(index in 0 until PRESET_COUNT)
        return sysExPro(MSG_PRESET, DIR_REQ, intArrayOf(index))
    }

    /** Demande quel preset est actif sur l'appareil. */
    fun requestCurrentPreset(): ByteArray = sysExPro(MSG_CURPRESET, DIR_REQ)

    /** Demande l'ordre des modules. */
    fun requestModuleOrder(): ByteArray = sysExPro(MSG_MODULELINK, DIR_REQ)

    /** Change le preset actif de l'appareil. */
    fun selectPreset(index: Int): ByteArray {
        require(index in 0 until PRESET_COUNT)
        return BleMidi.programChange(index)
    }

    /**
     * Enregistre dans la mémoire du preset [index] ce que l'appareil a actuellement en édition.
     * C'est la SEULE commande qui écrit dans la mémoire permanente.
     */
    fun savePreset(index: Int): ByteArray {
        require(index in 0 until PRESET_COUNT)
        return sysExPro(MSG_SPEC_CMD, DIR_SET, intArrayOf(SYSCMD_SAVE, index))
    }

    /** Fixe l'ordre des modules (les numéros sont les en-têtes de module : voir [ModuleDef.head]). */
    fun setModuleOrder(order: List<Int>): ByteArray =
        sysExPro(MSG_MODULELINK, DIR_SET, intArrayOf(order.size) + order.toIntArray())

    fun setMasterLevel(wireValue: Int): ByteArray = BleMidi.cc(CC_MASTER, wireValue.coerceIn(0, 100))

    /** Sélection de l'effet d'un module ET activation, dans un seul CC : numéro d'effet, bit 0x40 si coupé. */
    fun setModuleHead(module: ModuleDef, effectIndex: Int, enabled: Boolean): ByteArray =
        BleMidi.cc(module.head, effectIndex or (if (enabled) 0x00 else 0x40))

    fun setParam(param: ParamDef, wireValue: Int): ByteArray {
        require(param.cc >= 0) { "${param.name} n'a pas de CC" }
        return BleMidi.cc(param.cc, wireValue.coerceIn(0, 127))
    }

    /** Active ou coupe l'accordeur, en renvoyant mode et diapason. */
    fun setTuner(on: Boolean, mode: TunerMode, referencePitch: Int, muted: Boolean): ByteArray =
        sysExPro(
            MSG_TUNER_SETTINGS, DIR_SET,
            intArrayOf(if (on) 1 else 0, mode.wire, referencePitch.coerceIn(0, 20), if (muted) 1 else 0, 0, 0, 0),
        )

    fun requestTunerSettings(): ByteArray = sysExPro(MSG_TUNER_SETTINGS, DIR_GET, IntArray(7))

    // ------------------------------------------------------------------ lecture

    /** Un message envoyé par le Plug Pro, interprété. */
    sealed interface Incoming {
        /** Un morceau de preset : [part] sur [total] (0-indexé). */
        class PresetPiece(val preset: Int, val part: Int, val total: Int, val payload: IntArray) : Incoming
        class CurrentPreset(val preset: Int) : Incoming
        class Firmware(val text: String) : Incoming
        class ModuleOrder(val order: List<Int>) : Incoming
        class TunerSettings(val mode: TunerMode, val referencePitch: Int, val muted: Boolean) : Incoming
        class TunerReading(val kind: TunerField, val value: Int) : Incoming
        class Cc(val controller: Int, val value: Int) : Incoming
        class Unknown(val event: MidiEvent) : Incoming
    }

    enum class TunerField { STATE, NOTE, STRING, CENTS }

    fun decode(event: MidiEvent): Incoming = when (event) {
        is MidiEvent.Cc -> when (event.controller) {
            CC_TUNER_STATE -> Incoming.TunerReading(TunerField.STATE, event.value)
            CC_TUNER_NOTE -> Incoming.TunerReading(TunerField.NOTE, event.value)
            CC_TUNER_STRING -> Incoming.TunerReading(TunerField.STRING, event.value)
            CC_TUNER_CENTS -> Incoming.TunerReading(TunerField.CENTS, event.value)
            else -> Incoming.Cc(event.controller, event.value)
        }
        is MidiEvent.ProgramChange -> Incoming.CurrentPreset(event.program)
        is MidiEvent.SysEx -> decodeSysEx(event)
    }

    private fun decodeSysEx(event: MidiEvent.SysEx): Incoming {
        val b = event.body
        if (b.size < 4 || b[0] != MANUFACTURER || b[1] != MODEL) return Incoming.Unknown(event)
        if (b[2] == PRIVACY_PUBLIC_REPLY) {
            // Réponse au « bonjour » : la date de compilation du firmware, en ASCII, est à partir de b[3].
            val text = b.drop(3).takeWhile { it in 32..126 }.map { it.toChar() }.joinToString("")
            return Incoming.Firmware(text)
        }
        if (b[2] != PRIVACY_PRIVATE) return Incoming.Unknown(event)
        return when (b[3]) {
            MSG_PRESET -> {
                if (b.size < 8) return Incoming.Unknown(event)
                val pieces = b[6]
                Incoming.PresetPiece(
                    preset = b[5],
                    part = pieces and 0x0F,
                    total = (pieces and 0xF0) shr 4,
                    payload = b.copyOfRange(7, b.size),
                )
            }
            // L'appareil l'envoie 3 fois : seule la dernière (b[6] == 0x32) est le canal définitif.
            MSG_CURPRESET -> if (b.size >= 7 && b[6] == 0x32) Incoming.CurrentPreset(b[5]) else Incoming.Unknown(event)
            MSG_MODULELINK -> if (b.size >= 6 && b[4] == DIR_REQ) {
                val len = b[5]
                if (b.size >= 6 + len) Incoming.ModuleOrder(b.slice(6 until 6 + len)) else Incoming.Unknown(event)
            } else Incoming.Unknown(event)
            // b[4] = sens (2 = réponse), b[5] = état, b[6] = mode, b[7] = diapason, b[8] = muet
            MSG_TUNER_SETTINGS -> if (b.size >= 9 && b[4] == 2) {
                Incoming.TunerSettings(TunerMode.fromWire(b[6]) ?: TunerMode.CHROMATIC, b[7], b[8] == 1)
            } else Incoming.Unknown(event)
            else -> Incoming.Unknown(event)
        }
    }
}

/** Modes de l'accordeur du Plug Pro (valeur envoyée sur le fil). */
enum class TunerMode(val wire: Int, val label: String) {
    CHROMATIC(0, "Chromatique"),
    GUITAR_COMPENSATED(1, "Guitare compensé"),
    GUITAR_STANDARD(2, "Guitare"),
    BASS(3, "Basse");

    companion object {
        fun fromWire(v: Int) = entries.firstOrNull { it.wire == v }
    }
}

/** Notes de l'accordeur : 0 = la, 1 = la#, … 11 = sol#. */
val TUNER_NOTE_NAMES = listOf("La", "La♯", "Si", "Do", "Do♯", "Ré", "Ré♯", "Mi", "Fa", "Fa♯", "Sol", "Sol♯")

/** Diapason : 0..20 → 430..450 Hz (10 = 440 Hz). */
fun tunerReferenceHz(value: Int): Int = 430 + value
