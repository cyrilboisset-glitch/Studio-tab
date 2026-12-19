package com.studiotab.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputPickerTest {
    private val speaker = OutCandidate(1, OutKind.BUILTIN, "Haut-parleur")
    private val hdmi = OutCandidate(2, OutKind.HDMI, "Télé salon")
    private val usbPlug = OutCandidate(3, OutKind.USB, "NUX Mighty Plug Pro")
    private val usbOther = OutCandidate(4, OutKind.USB, "Interface Truc")
    private val btPlug = OutCandidate(5, OutKind.BLUETOOTH, "MIGHTY PLUG PRO")
    private val btHeadset = OutCandidate(6, OutKind.BLUETOOTH, "Casque de Marie")

    @Test fun usbPlugBeatsEverythingEvenWithATvConnected() {
        val c = OutputPicker.choose(OutputMode.PLUG, listOf(speaker, hdmi, btPlug, usbOther, usbPlug))
        assertEquals(usbPlug, c.candidate)
        assertEquals("Plug Pro (USB)", c.label)
        assertFalse("la télé ne reçoit pas le son quand le Plug est verrouillé", c.tvRisk)
    }

    @Test fun bluetoothPlugWhenNoUsbPlug() {
        val c = OutputPicker.choose(OutputMode.PLUG, listOf(speaker, hdmi, btHeadset, btPlug))
        assertEquals(btPlug, c.candidate)
        assertEquals("Plug Pro (Bluetooth)", c.label)
    }

    @Test fun namedPlugBeatsAnyOtherUsbDevice() {
        assertEquals(usbPlug, OutputPicker.choose(OutputMode.PLUG, listOf(usbOther, usbPlug)).candidate)
        assertEquals(btPlug, OutputPicker.choose(OutputMode.PLUG, listOf(usbOther, btPlug)).candidate)
    }

    @Test fun anyUsbOutputIsTheLastResort() {
        val c = OutputPicker.choose(OutputMode.PLUG, listOf(speaker, btHeadset, usbOther))
        assertEquals(usbOther, c.candidate)
        assertEquals("Interface Truc (USB)", c.label)
    }

    @Test fun anotherBluetoothHeadsetIsNeverForced() {
        val c = OutputPicker.choose(OutputMode.PLUG, listOf(speaker, btHeadset))
        assertNull(c.candidate)
        assertFalse(c.tvRisk)
    }

    @Test fun noPlugWithATvWarnsThatTheTvCouldGetTheSound() {
        val c = OutputPicker.choose(OutputMode.PLUG, listOf(speaker, hdmi))
        assertNull(c.candidate)
        assertTrue(c.tvRisk)
        assertTrue(c.label.contains("télé"))
    }

    @Test fun systemModeNeverForcesAnything() {
        val c = OutputPicker.choose(OutputMode.SYSTEM, listOf(usbPlug, btPlug, hdmi))
        assertNull(c.candidate)
        assertTrue(c.tvRisk)
    }

    @Test fun unknownKeyFallsBackToPlug() {
        assertEquals(OutputMode.PLUG, OutputMode.fromKey(null))
        assertEquals(OutputMode.PLUG, OutputMode.fromKey("n'importe quoi"))
        assertEquals(OutputMode.SYSTEM, OutputMode.fromKey("system"))
    }

    @Test fun plugNamesAreRecognised() {
        assertTrue(OutputPicker.looksLikePlug("NUX MIGHTY PLUG PRO"))
        assertTrue(OutputPicker.looksLikePlug("Mighty Plug"))
        assertFalse(OutputPicker.looksLikePlug("Casque de Marie"))
    }
}
