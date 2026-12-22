package com.studiotab.engine.practice

import com.studiotab.engine.plugpro.MiniJson

/** Un passage à répéter, avec son nom (« Intro », « Riff », « Solo »…). */
data class NamedLoop(val name: String, val startMs: Long, val endMs: Long)

/** Les boucles nommées d'un morceau : opérations et écriture en texte. */
object Loops {
    const val MAX_LOOPS = 24
    const val MAX_NAME = 30
    val SUGGESTIONS = listOf("Intro", "Couplet", "Refrain", "Riff", "Pont", "Solo", "Outro")

    /**
     * Ajoute la boucle [name] de [startMs] à [endMs] ; une boucle du même nom (sans tenir compte de la casse) est
     * remplacée. La liste reste triée par début. Retourne null si la boucle est invalide ou la liste pleine.
     */
    fun put(loops: List<NamedLoop>, name: String, startMs: Long, endMs: Long): List<NamedLoop>? {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isEmpty() || startMs < 0 || endMs <= startMs) return null
        val others = loops.filterNot { it.name.equals(clean, ignoreCase = true) }
        if (others.size >= MAX_LOOPS) return null
        return (others + NamedLoop(clean, startMs, endMs)).sortedWith(compareBy({ it.startMs }, { it.endMs }))
    }

    fun remove(loops: List<NamedLoop>, name: String): List<NamedLoop> = loops.filterNot { it.name == name }

    /**
     * La boucle qui suit celle en cours ([startMs] à [endMs]) dans l'ordre de la liste, en revenant au début après la
     * dernière. Sans boucle en cours reconnue : la première.
     */
    fun next(loops: List<NamedLoop>, startMs: Long?, endMs: Long?): NamedLoop? {
        if (loops.isEmpty()) return null
        val i = indexOf(loops, startMs, endMs)
        return loops[(i + 1) % loops.size]
    }

    /** L'indice de la boucle enregistrée qui correspond aux points A et B (à la milliseconde près d'un arrondi), ou -1. */
    fun indexOf(loops: List<NamedLoop>, startMs: Long?, endMs: Long?): Int {
        if (startMs == null || endMs == null) return -1
        return loops.indexOfFirst { kotlin.math.abs(it.startMs - startMs) <= 2 && kotlin.math.abs(it.endMs - endMs) <= 2 }
    }

    fun encode(loops: List<NamedLoop>): String =
        MiniJson.write(loops.map { linkedMapOf("nom" to it.name, "a" to it.startMs, "b" to it.endMs) })

    /** Relit [encode] ; les entrées abîmées sont ignorées. */
    fun decode(text: String?): List<NamedLoop> {
        if (text == null) return emptyList()
        val list = try { MiniJson.parse(text) as? List<*> } catch (_: MiniJson.ParseError) { null } ?: return emptyList()
        var out = emptyList<NamedLoop>()
        for (item in list) {
            val m = item as? Map<*, *> ?: continue
            val name = m["nom"] as? String ?: continue
            val a = (m["a"] as? Double)?.toLong() ?: continue
            val b = (m["b"] as? Double)?.toLong() ?: continue
            out = put(out, name, a, b) ?: out
        }
        return out
    }
}
