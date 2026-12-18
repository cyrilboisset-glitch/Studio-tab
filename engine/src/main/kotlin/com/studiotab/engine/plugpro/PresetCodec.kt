package com.studiotab.engine.plugpro

/**
 * Texte compact d'un [PlugProPreset], pour le garder dans les réglages de l'appli (preset du simulateur).
 * Format : `master;ordre;module:effet:marche:v,v,v|module:…` (valeurs brutes du fil).
 */
object PresetCodec {
    fun encode(p: PlugProPreset): String =
        buildString {
            append(p.master).append(';').append(p.order.joinToString(","))
            append(';')
            append(p.modules.joinToString("|") { m ->
                "${m.def.key}:${m.effectPos}:${if (m.enabled) 1 else 0}:${m.values.joinToString(",")}"
            })
        }

    /** Relit un texte produit par [encode] ; renvoie null s'il est abîmé ou ne correspond plus au catalogue. */
    fun decode(text: String): PlugProPreset? = try {
        val parts = text.split(';')
        if (parts.size != 3) null else {
            val master = parts[0].toInt().coerceIn(0, 100)
            val order = parts[1].split(',').map { it.toInt() }
            val result = PlugProPreset.defaults()
            val seen = HashSet<String>()
            for (chunk in parts[2].split('|')) {
                val f = chunk.split(':')
                if (f.size != 4) return null
                val mod = result.modules.firstOrNull { it.def.key == f[0] } ?: return null
                val pos = f[1].toInt()
                if (pos !in mod.def.effects.indices) return null
                mod.effectPos = pos
                mod.enabled = f[2] == "1"
                val vals = f[3].split(',').map { it.toInt() }
                val eff = mod.def.effects[pos]
                if (vals.size != eff.params.size) return null
                mod.values = IntArray(vals.size) { vals[it].coerceIn(0, PlugProValues.max(eff.params[it])) }
                seen += f[0]
            }
            if (seen.size != result.modules.size) return null
            result.master = master
            result.order = if (order.sorted() == (1..9).toList()) order else PlugProPreset.DEFAULT_ORDER
            result
        }
    } catch (_: NumberFormatException) {
        null
    }
}
