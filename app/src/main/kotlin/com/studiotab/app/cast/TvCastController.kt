package com.studiotab.app.cast

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Un écran externe que l'appli peut utiliser comme second écran (télé en HDMI, USB-C vidéo ou diffusion sans fil de type Miracast). */
data class TvDisplay(val id: Int, val name: String)

/**
 * Suit les seconds écrans disponibles et l'interrupteur « afficher la tablature sur la télé ». Seule l'image de la tablature
 * est envoyée sur cet écran : l'appli ne lui envoie aucun son (voir [com.studiotab.app.audio.AudioRouting]).
 */
class TvCastController(context: Context) {
    private val manager = context.getSystemService(DisplayManager::class.java)

    private val _displays = MutableStateFlow<List<TvDisplay>>(emptyList())
    val displays: StateFlow<List<TvDisplay>> = _displays

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled

    init {
        manager.registerDisplayListener(
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = refresh()
                override fun onDisplayRemoved(displayId: Int) = refresh()
                override fun onDisplayChanged(displayId: Int) = refresh()
            },
            Handler(Looper.getMainLooper()),
        )
        refresh()
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on && _displays.value.isNotEmpty()
    }

    fun display(id: Int): Display? = manager.getDisplay(id)

    private fun refresh() {
        val list = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .filter { it.displayId != Display.DEFAULT_DISPLAY }
            .map { TvDisplay(it.displayId, it.name.ifBlank { "Écran externe" }) }
        _displays.value = list
        // Télé débranchée : l'interrupteur retombe, il faudra le remettre quand elle reviendra.
        if (list.isEmpty()) _enabled.value = false
    }
}
