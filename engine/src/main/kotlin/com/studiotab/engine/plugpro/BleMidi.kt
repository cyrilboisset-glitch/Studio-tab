package com.studiotab.engine.plugpro

/**
 * Encapsulation « BLE MIDI » telle que l'utilise le NUX Mighty Plug Pro.
 *
 * Chaque envoi est un paquet `[0x80, 0x80, status, données…]` : un octet d'en-tête, un octet d'horodatage
 * (le Plug Pro ignore l'horodatage), puis le message MIDI. Un message SysEx se termine par
 * `[0x80, 0xF7]` (horodatage + fin de SysEx).
 *
 * Format et valeurs d'après Mightier Amp (© 2020-2021 Dian Iliev, licence MIT).
 */
object BleMidi {
    private const val HEADER = 0x80
    private const val TIMESTAMP = 0x80
    const val SYSEX_START = 0xF0
    const val SYSEX_END = 0xF7
    const val STATUS_CC = 0xB0
    const val STATUS_PC = 0xC0

    /** Control Change (canal 1). */
    fun cc(controller: Int, value: Int): ByteArray {
        require(controller in 0..127) { "CC hors limites : $controller" }
        require(value in 0..127) { "Valeur CC hors limites : $value" }
        return byteArrayOf(HEADER.toByte(), TIMESTAMP.toByte(), STATUS_CC.toByte(), controller.toByte(), value.toByte())
    }

    /** Program Change (canal 1) : choisit le preset 0..6 du Plug Pro. */
    fun programChange(program: Int): ByteArray {
        require(program in 0..127) { "Programme hors limites : $program" }
        return byteArrayOf(HEADER.toByte(), TIMESTAMP.toByte(), STATUS_PC.toByte(), program.toByte())
    }

    /** SysEx : [body] est tout ce qui se trouve entre F0 et F7 (octets de 0 à 127). */
    fun sysEx(body: IntArray): ByteArray {
        val out = ByteArray(body.size + 5)
        out[0] = HEADER.toByte()
        out[1] = TIMESTAMP.toByte()
        out[2] = SYSEX_START.toByte()
        for (i in body.indices) {
            require(body[i] in 0..127) { "Octet SysEx hors limites : ${body[i]}" }
            out[3 + i] = body[i].toByte()
        }
        out[3 + body.size] = TIMESTAMP.toByte()
        out[4 + body.size] = SYSEX_END.toByte()
        return out
    }
}

/** Message MIDI décodé depuis une notification BLE. */
sealed interface MidiEvent {
    data class Cc(val controller: Int, val value: Int) : MidiEvent
    data class ProgramChange(val program: Int) : MidiEvent

    /** [body] : octets entre F0 et F7. */
    class SysEx(val body: IntArray) : MidiEvent {
        override fun toString() = "SysEx(${body.joinToString(" ") { "%02X".format(it) }})"
    }
}

/**
 * Découpe les notifications BLE MIDI en messages. Garde l'état entre deux paquets, car un SysEx peut être
 * coupé sur plusieurs notifications (les suites n'ont alors qu'un en-tête, sans horodatage).
 *
 * Règle BLE MIDI : un octet >= 0x80 est d'abord un horodatage ; l'octet >= 0x80 qui le suit est le statut.
 * Dans un SysEx, un octet >= 0x80 est soit un horodatage, soit le F7 de fin.
 */
class BleMidiParser {
    private var sysex: MutableList<Int>? = null
    private var runningStatus = 0
    private val data = IntArray(2)
    private var dataCount = 0
    private var dataNeeded = 0
    private var haveTimestamp = false

    fun reset() {
        sysex = null
        runningStatus = 0
        dataCount = 0
        haveTimestamp = false
    }

    fun feed(packet: ByteArray): List<MidiEvent> {
        val events = ArrayList<MidiEvent>()
        haveTimestamp = false
        var i = 1 // l'octet 0 est l'en-tête du paquet
        while (i < packet.size) {
            val b = packet[i].toInt() and 0xFF
            i++
            val cur = sysex
            if (b >= 0x80) {
                if (cur != null) {
                    if (b == BleMidi.SYSEX_END) {
                        events += MidiEvent.SysEx(cur.toIntArray())
                        sysex = null
                    } // sinon : horodatage au milieu d'un SysEx, ignoré
                } else if (!haveTimestamp) {
                    haveTimestamp = true
                } else {
                    haveTimestamp = false
                    when {
                        b == BleMidi.SYSEX_START -> sysex = ArrayList()
                        b >= 0xF1 -> Unit // messages système ou temps réel : ignorés
                        else -> {
                            runningStatus = b
                            dataCount = 0
                            dataNeeded = if ((b and 0xF0) == 0xC0 || (b and 0xF0) == 0xD0) 1 else 2
                        }
                    }
                }
            } else if (cur != null) {
                cur += b
            } else if (runningStatus != 0) {
                haveTimestamp = false
                data[dataCount++] = b
                if (dataCount == dataNeeded) {
                    when (runningStatus and 0xF0) {
                        0xB0 -> events += MidiEvent.Cc(data[0], data[1])
                        0xC0 -> events += MidiEvent.ProgramChange(data[0])
                    }
                    dataCount = 0
                }
            }
        }
        return events
    }
}
