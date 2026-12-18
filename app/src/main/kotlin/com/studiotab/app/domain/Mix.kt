package com.studiotab.app.domain

import java.util.Locale

/** Réglage du mélange d'un morceau, mémorisé pour la prochaine ouverture. Les listes suivent l'ordre de [Naming.STEM_NAMES]. */
data class MixSettings(
    val volumes: List<Float>,
    val muted: List<Boolean>,
    val solo: List<Boolean>,
    val speed: Float,
) {
    fun encode(): String =
        volumes.joinToString(",") { String.format(Locale.ROOT, "%.3f", it) } + "|" +
            muted.joinToString("") { if (it) "1" else "0" } + "|" +
            solo.joinToString("") { if (it) "1" else "0" } + "|" +
            String.format(Locale.ROOT, "%.3f", speed)

    companion object {
        fun default(count: Int) = MixSettings(List(count) { 1f }, List(count) { false }, List(count) { false }, 1f)

        fun decode(text: String, count: Int): MixSettings? {
            val f = text.split('|')
            if (f.size != 4) return null
            return try {
                val volumes = f[0].split(',').map { it.toFloat().coerceIn(0f, 1.5f) }
                if (volumes.size != count || f[1].length != count || f[2].length != count) return null
                MixSettings(volumes, f[1].map { it == '1' }, f[2].map { it == '1' }, f[3].toFloat().coerceIn(0.5f, 1.25f))
            } catch (_: NumberFormatException) {
                null
            }
        }
    }
}

/** Nom automatique d'un export : « Artiste - Titre - sans basse », « … - solo guitare », « … - complet ». */
object MixNaming {
    /**
     * @param audible pour chaque piste, vrai si elle est entendue dans le mélange (volume > 0, pas coupée, solo respecté)
     * @return null si rien n'est audible
     */
    fun label(names: List<String>, audible: List<Boolean>, anySolo: Boolean, allVolumesDefault: Boolean): String? {
        if (audible.none { it }) return null
        val heard = names.filterIndexed { i, _ -> audible[i] }
        val excluded = names.filterIndexed { i, _ -> !audible[i] }
        return when {
            anySolo -> "solo " + join(heard)
            excluded.isNotEmpty() -> "sans " + join(excluded)
            allVolumesDefault -> "complet"
            else -> "mix"
        }
    }

    fun fileName(base: String, label: String, copy: Int = 1): String =
        Naming.clean("$base - $label" + if (copy > 1) " ($copy)" else "")

    private fun join(items: List<String>): String = when (items.size) {
        1 -> items[0]
        2 -> "${items[0]} et ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + " et " + items.last()
    }
}
