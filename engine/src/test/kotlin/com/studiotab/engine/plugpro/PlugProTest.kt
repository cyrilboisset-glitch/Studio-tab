package com.studiotab.engine.plugpro

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Les octets attendus sont recopiés à la main depuis le code de Mightier Amp
 * (createCCMessage, createPCMessage, createSysExMessagePro, createFirmwareMessage) : ils prouvent que
 * Studio Tab construit les mêmes trames, pas que le Plug Pro les accepte (aucun appareil n'a été utilisé).
 */
class PlugProTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02X".format(it) }

    // ------------------------------------------------------------------ trames sortantes

    @Test
    fun framesMatchMightierAmp() {
        // createCCMessage(73, 50) : [0x80, 0x80, 0xB0, 73, 50]
        assertArrayEquals(bytes(0x80, 0x80, 0xB0, 73, 50), BleMidi.cc(73, 50))
        // createPCMessage(6) : [0x80, 0x80, 0xC0, 6]
        assertArrayEquals(bytes(0x80, 0x80, 0xC0, 6), PlugProProtocol.selectPreset(6))
        // createFirmwareMessage : F0 43 58 00 puis [0x80, 0xF7]
        assertArrayEquals(bytes(0x80, 0x80, 0xF0, 0x43, 0x58, 0x00, 0x80, 0xF7), PlugProProtocol.requestFirmware())
        // requestPresetByIndex(3) : PRIVATE(70), PRESET(0B), REQ(02), [3]
        assertArrayEquals(
            bytes(0x80, 0x80, 0xF0, 0x43, 0x58, 0x70, 0x0B, 0x02, 3, 0x80, 0xF7),
            PlugProProtocol.requestPreset(3),
        )
        // requestCurrentChannel : CURPRESET(0C), REQ(02), sans données
        assertArrayEquals(
            bytes(0x80, 0x80, 0xF0, 0x43, 0x58, 0x70, 0x0C, 0x02, 0x80, 0xF7),
            PlugProProtocol.requestCurrentPreset(),
        )
        // saveCurrentPreset(6) : SPEC_CMD(75), SET(01), [syscmd_save = 48, 6]
        assertArrayEquals(
            bytes(0x80, 0x80, 0xF0, 0x43, 0x58, 0x70, 0x75, 0x01, 48, 6, 0x80, 0xF7),
            PlugProProtocol.savePreset(6),
        )
        // sendSlotOrder : MODULELINK(0D), SET(01), [9, fxid…]
        assertArrayEquals(
            bytes(0x80, 0x80, 0xF0, 0x43, 0x58, 0x70, 0x0D, 0x01, 9, 5, 1, 6, 2, 3, 9, 4, 8, 7, 0x80, 0xF7),
            PlugProProtocol.setModuleOrder(PlugProPreset.DEFAULT_ORDER),
        )
        // tunerSetSettings : TUNER_SETTINGS(6F), SET(01), [on, mode, ref, muted, 0, 0, 0]
        assertArrayEquals(
            bytes(0x80, 0x80, 0xF0, 0x43, 0x58, 0x70, 0x6F, 0x01, 1, 3, 10, 0, 0, 0, 0, 0x80, 0xF7),
            PlugProProtocol.setTuner(true, TunerMode.BASS, 10, false),
        )
    }

    @Test
    fun moduleHeadCombinesEffectAndSwitch() {
        val amp = PlugProCatalog.modules.first { it.key == "amp" }
        // sendSlotData : valeur = effet | (activé ? 0x00 : 0x40), CC = en-tête du module (AMP = 3)
        assertArrayEquals(bytes(0x80, 0x80, 0xB0, 3, 5), PlugProProtocol.setModuleHead(amp, 5, true))
        assertArrayEquals(bytes(0x80, 0x80, 0xB0, 3, 5 or 0x40), PlugProProtocol.setModuleHead(amp, 5, false))
    }

    // ------------------------------------------------------------------ catalogue

    @Test
    fun catalogHasTheExpectedCounts() {
        fun n(key: String) = PlugProCatalog.modules.first { it.key == key }.effects.size
        assertEquals(29, n("amp"))
        assertEquals(3, n("comp"))
        assertEquals(14, n("efx"))
        assertEquals(14, n("mod"))
        assertEquals(6, n("delay"))
        assertEquals(6, n("reverb"))
        assertEquals(2, n("eq"))
        assertEquals(1, n("gate"))
        assertEquals(34 + 20, n("cab"))
    }

    @Test
    fun catalogIsInternallyConsistent() {
        val heads = PlugProCatalog.modules.map { it.head }
        assertEquals(heads.size, heads.toSet().size)
        for (m in PlugProCatalog.modules) {
            val indices = m.effects.map { it.index }
            assertEquals("${m.key} : numéros d'effet en double", indices.size, indices.toSet().size)
            for (e in m.effects) {
                assertTrue("${e.name} : numéro d'effet > 63", e.index in 0..0x3F)
                val pay = e.params.map { it.payloadIndex }
                assertEquals("${e.name} : positions de preset en double", pay.size, pay.toSet().size)
                val cc = e.params.map { it.cc }
                assertEquals("${e.name} : CC en double", cc.size, cc.toSet().size)
                for (p in e.params) {
                    assertTrue("${e.name}/${p.name} : CC ${p.cc} hors 13..70", p.cc in 13..70)
                    assertTrue("${e.name}/${p.name} : défaut ${p.default}", p.default in 0..PlugProValues.max(p))
                    if (p.kind == ParamKind.SWITCH) assertTrue(p.switchLabels.size >= 2)
                }
            }
        }
    }

    @Test
    fun ccRangesFollowMightierAmpTables() {
        // Plages de CC par module (MidiCCValuesPro) : comp 13-16, efx 17-22, amp 23-30, eq 31-42, gate 43-46,
        // mod 47-52, delay 53-60, reverb 61-64, cab 65-70.
        val ranges = mapOf(
            "comp" to 13..16, "efx" to 17..22, "amp" to 23..30, "eq" to 31..42, "gate" to 43..46,
            "mod" to 47..52, "delay" to 53..60, "reverb" to 61..64, "cab" to 65..70,
        )
        for (m in PlugProCatalog.modules) for (e in m.effects) for (p in e.params) {
            assertTrue("${m.key}/${e.name}/${p.name} CC ${p.cc}", p.cc in ranges.getValue(m.key))
        }
    }

    @Test
    fun knownAmpsAndCabs() {
        val amp = PlugProCatalog.modules.first { it.key == "amp" }
        val jazz = amp.effects.first { it.name == "Jazz Clean" }
        assertEquals(1, jazz.index)
        assertEquals(listOf("Gain", "Master", "Bass", "Middle"), jazz.params.take(4).map { it.name })
        // Gain par défaut 65 (valeur du code de Mightier Amp), CC 23 ; position dans le preset 27
        assertEquals(65, jazz.params[0].default)
        assertEquals(23, jazz.params[0].cc)
        assertEquals(27, jazz.params[0].payloadIndex)
        val cab = PlugProCatalog.modules.first { it.key == "cab" }
        assertEquals(listOf("Level", "Low Cut", "High Cut"), cab.effects[0].params.map { it.name })
        assertEquals(68, cab.effects[0].params[0].cc)
        assertEquals(35, cab.effects.first { it.name == "IR perso 1" }.index)
        assertEquals(1, cab.effects[0].index)
    }

    // ------------------------------------------------------------------ valeurs

    @Test
    fun valueConversionsMatchTheFormatters() {
        // decibelMPPro : floor((v + 12) / 24 * 100)
        val db = PlugProCatalog.modules.first { it.key == "cab" }.effects[0].params[0]
        assertEquals("-12,0 dB", PlugProValues.label(db, 0))
        assertEquals("+0,0 dB", PlugProValues.label(db, 50))
        assertEquals("+12,0 dB", PlugProValues.label(db, 100))
        val lo = PlugProCatalog.modules.first { it.key == "cab" }.effects[0].params[1]
        assertEquals("20 Hz", PlugProValues.label(lo, 0))
        assertEquals("300 Hz", PlugProValues.label(lo, 100))
        val hi = PlugProCatalog.modules.first { it.key == "cab" }.effects[0].params[2]
        assertEquals("5,0 kHz", PlugProValues.label(hi, 0))
        assertEquals("20,0 kHz", PlugProValues.label(hi, 100))
    }

    // ------------------------------------------------------------------ lecture BLE MIDI

    @Test
    fun parserReadsCcAndProgramChange() {
        val p = BleMidiParser()
        val ev = p.feed(bytes(0x80, 0x80, 0xB0, 72, 63))
        assertEquals(listOf<MidiEvent>(MidiEvent.Cc(72, 63)), ev)
        assertEquals(listOf<MidiEvent>(MidiEvent.ProgramChange(4)), p.feed(bytes(0x90, 0x91, 0xC0, 4)))
    }

    @Test
    fun parserReadsSysExSplitAcrossPackets() {
        val p = BleMidiParser()
        val first = p.feed(bytes(0x80, 0x80, 0xF0, 0x43, 0x58, 0x70, 0x0B))
        assertTrue(first.isEmpty())
        val second = p.feed(bytes(0x80, 0x02, 0x01, 0x23, 0x80, 0xF7))
        assertEquals(1, second.size)
        assertArrayEquals(intArrayOf(0x43, 0x58, 0x70, 0x0B, 0x02, 0x01, 0x23), (second[0] as MidiEvent.SysEx).body)
    }

    @Test
    fun parserReadsSeveralMessagesInOnePacket() {
        val p = BleMidiParser()
        val ev = p.feed(
            bytes(
                0x80,
                0x80, 0xF0, 0x43, 0x58, 0x70, 0x0B, 0x02, 0x00, 0x12, 0x11, 0x80, 0xF7,
                0x81, 0xF0, 0x43, 0x58, 0x70, 0x0B, 0x02, 0x00, 0x22, 0x33, 0x81, 0xF7,
                0x82, 0xB0, 11, 1,
            ),
        )
        assertEquals(3, ev.size)
        assertTrue(ev[0] is MidiEvent.SysEx && ev[1] is MidiEvent.SysEx)
        assertEquals(MidiEvent.Cc(11, 1), ev[2])
    }

    @Test
    fun parserHandlesRunningStatusAfterATimestamp() {
        val p = BleMidiParser()
        val ev = p.feed(bytes(0x80, 0x80, 0xB0, 1, 2, 0x81, 3, 4))
        assertEquals(listOf<MidiEvent>(MidiEvent.Cc(1, 2), MidiEvent.Cc(3, 4)), ev)
    }

    // ------------------------------------------------------------------ messages entrants

    private fun decode(vararg body: Int): PlugProProtocol.Incoming =
        PlugProProtocol.decode(MidiEvent.SysEx(body))

    @Test
    fun decodesFirmwareReply() {
        val text = "2020/04/09"
        val d = decode(0x43, 0x58, 0x10, *text.map { it.code }.toIntArray())
        assertEquals(text, (d as PlugProProtocol.Incoming.Firmware).text)
    }

    @Test
    fun decodesOnlyTheLastCurrentPresetMessage() {
        // L'appareil envoie 3 fois le canal actif ; seule la dernière (octet 0x32) est retenue.
        assertTrue(decode(0x43, 0x58, 0x70, 0x0C, 0x03, 2, 0x10) is PlugProProtocol.Incoming.Unknown)
        val d = decode(0x43, 0x58, 0x70, 0x0C, 0x03, 2, 0x32)
        assertEquals(2, (d as PlugProProtocol.Incoming.CurrentPreset).preset)
    }

    @Test
    fun decodesTunerReadings() {
        val n = PlugProProtocol.decode(MidiEvent.Cc(PlugProProtocol.CC_TUNER_NOTE, 3))
        n as PlugProProtocol.Incoming.TunerReading
        assertEquals(PlugProProtocol.TunerField.NOTE, n.kind)
        assertEquals(3, n.value)
        assertEquals("Do", TUNER_NOTE_NAMES[n.value])
        val c = PlugProProtocol.decode(MidiEvent.Cc(PlugProProtocol.CC_TUNER_CENTS, 50)) as PlugProProtocol.Incoming.TunerReading
        assertEquals(PlugProProtocol.TunerField.CENTS, c.kind)
    }

    @Test
    fun decodesTunerSettingsReply() {
        val d = decode(0x43, 0x58, 0x70, 0x6F, 2, 1, 3, 12, 1) as PlugProProtocol.Incoming.TunerSettings
        assertEquals(TunerMode.BASS, d.mode)
        assertEquals(442, tunerReferenceHz(d.referencePitch))
        assertTrue(d.muted)
    }

    @Test
    fun decodesModuleOrder() {
        val d = decode(0x43, 0x58, 0x70, 0x0D, 2, 9, 5, 1, 6, 2, 3, 9, 4, 8, 7) as PlugProProtocol.Incoming.ModuleOrder
        assertEquals(PlugProPreset.DEFAULT_ORDER, d.order)
    }

    // ------------------------------------------------------------------ preset

    /** Bloc de données d'un preset, construit avec les positions de Mightier Amp (PresetDataIndexPlugPro). */
    private fun samplePayload(): IntArray {
        val nux = IntArray(110)
        nux[3] = 4 or 0x00          // ampli n° 4 (Tweedy), allumé
        nux[7] = 2 or 0x40          // delay n° 2 (Digital), coupé
        nux[9] = 8                  // baffle n° 8 (M1960AX), allumé
        nux[27] = 77                // AMP_Para1 (Gain)
        nux[28] = 33                // AMP_Para2 (Master)
        nux[84] = 62                // niveau général
        val order = listOf(5, 1, 6, 2, 3, 9, 4, 8, 7)
        order.forEachIndexed { i, v -> nux[89 + i] = v }
        // modules restants : premier effet, allumés
        for (h in listOf(1, 2, 4, 5, 6, 8)) nux[h] = 1
        return nux
    }

    @Test
    fun readsAPresetPayload() {
        val p = PlugProPreset.fromPayload(samplePayload())
        assertNotNull(p)
        p!!
        val amp = p.module("amp")
        assertEquals("Tweedy", amp.effect.name)
        assertTrue(amp.enabled)
        assertEquals(77, amp.values[0])
        assertEquals(33, amp.values[1])
        val dly = p.module("delay")
        assertEquals("Digital Delay", dly.effect.name)
        assertFalse(dly.enabled)
        assertEquals("M1960AX", p.module("cab").effect.name)
        assertEquals(62, p.master)
        assertEquals(PlugProPreset.DEFAULT_ORDER, p.order)
    }

    @Test
    fun rejectsATooShortPayload() {
        assertNull(PlugProPreset.fromPayload(IntArray(20)))
    }

    @Test
    fun fullSendUsesHeadsThenParamsAndNeverSaves() {
        val p = PlugProPreset.defaults()
        p.selectEffect("amp", 3)
        p.setValue("amp", 0, 80)
        val msgs = p.messagesFull()
        val all = msgs.map { hex(it) }
        // niveau général en premier
        assertEquals("80 80 B0 49 32", all.first())
        // l'en-tête de l'ampli (CC 3) porte le numéro d'effet 4 (Tweedy), allumé
        assertTrue(all.contains("80 80 B0 03 04"))
        // le gain (CC 23) vaut 80
        assertTrue(all.contains("80 80 B0 17 50"))
        // l'ordre des modules est envoyé en dernier
        assertTrue(all.last().startsWith("80 80 F0 43 58 70 0D 01 09"))
        // aucune commande d'enregistrement (SPEC_CMD = 0x75) dans l'envoi complet
        assertTrue(msgs.none { it.size > 6 && it[6].toInt() == 0x75 })
    }

    @Test
    fun selectingAnEffectResetsItsValuesToDefaults() {
        val p = PlugProPreset.defaults()
        p.setValue("amp", 0, 12)
        p.selectEffect("amp", 1)
        assertEquals(PlugProCatalog.modules.first { it.key == "amp" }.effects[1].params[0].default, p.module("amp").values[0])
    }

    @Test
    fun assemblerJoinsPiecesInAnyOrder() {
        val a = PresetAssembler()
        assertNull(a.add(PlugProProtocol.Incoming.PresetPiece(2, 1, 2, intArrayOf(3, 4))))
        val done = a.add(PlugProProtocol.Incoming.PresetPiece(2, 0, 2, intArrayOf(1, 2)))
        assertNotNull(done)
        assertEquals(2, done!!.first)
        assertArrayEquals(intArrayOf(1, 2, 3, 4), done.second)
    }

    // ------------------------------------------------------------------ garde-fou d'écriture

    @Test
    fun saveGuardOnlyAllowsTheReservedConfirmedSlot() {
        val g = SaveGuard(reservedSlot = 6)
        assertTrue(g.check(6, true) is SaveGuard.Decision.Allowed)
        assertTrue(g.check(6, false) is SaveGuard.Decision.Refused)
        for (slot in 0..5) assertTrue(g.check(slot, true) is SaveGuard.Decision.Refused)
        assertArrayEquals(PlugProProtocol.savePreset(6), g.saveMessage(6, true))
        try {
            g.saveMessage(2, true)
            fail("aurait dû refuser")
        } catch (_: IllegalStateException) {
        }
    }
}
