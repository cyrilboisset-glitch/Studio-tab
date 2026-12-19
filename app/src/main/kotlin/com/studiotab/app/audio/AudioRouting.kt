package com.studiotab.app.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Dirige le son du lecteur vers le Plug Pro (USB ou Bluetooth) quoi qu'il arrive aux autres sorties : une télé branchée ou
 * diffusée ne reçoit alors pas le son. Réapplique le choix quand un appareil audio apparaît ou disparaît.
 */
class AudioRouting(context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)

    @Volatile private var mode = OutputMode.PLUG
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val _route = MutableStateFlow(OutChoice(null, "…"))

    /** Sortie retenue en ce moment, pour l'affichage. */
    val route: StateFlow<OutChoice> = _route

    init {
        manager.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = changed()
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = changed()
            },
            Handler(Looper.getMainLooper()),
        )
        recompute()
    }

    fun setMode(newMode: OutputMode) {
        if (mode == newMode) return
        mode = newMode
        changed()
    }

    /** Applique le choix à la piste audio ; sans sortie voulue, la préférence est effacée (Android décide). */
    fun applyTo(track: AudioTrack) {
        val devices = outputs()
        val choice = OutputPicker.choose(mode, devices.map(::candidate))
        val target = choice.candidate?.let { c -> devices.firstOrNull { it.id == c.id } }
        try {
            track.setPreferredDevice(target)
        } catch (_: IllegalStateException) {
            // piste déjà libérée
        }
    }

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }

    private fun changed() {
        recompute()
        listeners.forEach { it() }
    }

    private fun recompute() {
        _route.value = OutputPicker.choose(mode, outputs().map(::candidate))
    }

    private fun outputs(): List<AudioDeviceInfo> = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    private fun candidate(d: AudioDeviceInfo) = OutCandidate(d.id, kindOf(d.type), d.productName?.toString().orEmpty())

    private fun kindOf(type: Int): OutKind = when (type) {
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> OutKind.USB
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> OutKind.BLUETOOTH
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> OutKind.HDMI
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX, AudioDeviceInfo.TYPE_IP -> OutKind.REMOTE
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> OutKind.WIRED
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> OutKind.BUILTIN
        else -> OutKind.OTHER
    }
}
