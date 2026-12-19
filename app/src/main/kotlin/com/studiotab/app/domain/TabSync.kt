package com.studiotab.app.domain

import java.util.Locale

/**
 * Calage d'une tablature Guitar Pro sur le fichier audio d'un morceau.
 *
 * Temps de la partition = (position audio − [offsetMs]) × [scale]. Un [scale] de 1,05 veut dire que la partition
 * avance 5 % plus vite que la musique (par exemple parce que son tempo écrit est plus lent que celui du morceau).
 */
data class TabSync(val offsetMs: Long = 0L, val scale: Double = 1.0, val track: Int = 0) {
    fun encode(): String = "$offsetMs|" + String.format(Locale.ROOT, "%.5f", scale) + "|$track"

    companion object {
        const val MIN_SCALE = 0.5
        const val MAX_SCALE = 2.0
        const val MAX_OFFSET_MS = 600_000L

        fun decode(text: String): TabSync? {
            val f = text.split('|')
            if (f.size != 3) return null
            val offset = f[0].toLongOrNull() ?: return null
            val scale = f[1].toDoubleOrNull() ?: return null
            val track = f[2].toIntOrNull() ?: return null
            return TabSync(offset.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS), scale.coerceIn(MIN_SCALE, MAX_SCALE), track.coerceAtLeast(0))
        }
    }
}
