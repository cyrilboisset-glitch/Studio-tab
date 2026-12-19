package com.studiotab.engine.plugpro

/**
 * Lecteur et écrivain JSON minimaux (le moteur n'a aucune dépendance, et `org.json` n'existe pas dans les tests sur ordinateur).
 *
 * Valeurs lues : Map (objet, ordre conservé), List, String, Double, Boolean, null.
 */
object MiniJson {
    class ParseError(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = Parser(text.removePrefix("\uFEFF"))
        p.skipSpace()
        val v = p.value(0)
        p.skipSpace()
        if (!p.atEnd()) p.fail("texte en trop après la fin du JSON")
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun atEnd() = i >= s.length

        fun fail(what: String): Nothing {
            val line = s.substring(0, minOf(i, s.length)).count { it == '\n' } + 1
            val col = i - (s.lastIndexOf('\n', i - 1).let { if (it < 0) -1 else it }) 
            throw ParseError("JSON invalide (ligne $line, colonne $col) : $what.")
        }

        fun skipSpace() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        fun value(depth: Int): Any? {
            if (depth > 40) fail("imbrication trop profonde")
            if (atEnd()) fail("fin inattendue")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else fail("caractère inattendu « $c »")
            }
        }

        fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) fail("mot inconnu")
            i += word.length
            return v
        }

        fun num(): Double {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i] in '0'..'9' || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            return s.substring(st, i).toDoubleOrNull() ?: run { i = st; fail("nombre illisible") }
        }

        fun str(): String {
            i++ // guillemet ouvrant
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) fail("texte non terminé (guillemet manquant)")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) fail("échappement incomplet")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                if (i + 4 > s.length) fail("séquence \\u incomplète")
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: fail("séquence \\u invalide")
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> fail("échappement inconnu « \\$e »")
                        }
                    }
                    '\n' -> fail("saut de ligne dans un texte")
                    else -> sb.append(c)
                }
            }
        }

        fun arr(depth: Int): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            skipSpace()
            if (!atEnd() && s[i] == ']') { i++; return out }
            while (true) {
                skipSpace()
                out += value(depth + 1)
                skipSpace()
                if (atEnd()) fail("liste non terminée")
                when (s[i++]) {
                    ',' -> {}
                    ']' -> return out
                    else -> { i--; fail("virgule ou « ] » attendu") }
                }
            }
        }

        fun obj(depth: Int): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            skipSpace()
            if (!atEnd() && s[i] == '}') { i++; return out }
            while (true) {
                skipSpace()
                if (atEnd() || s[i] != '"') fail("nom de champ entre guillemets attendu")
                val key = str()
                skipSpace()
                if (atEnd() || s[i] != ':') fail("« : » attendu après « $key »")
                i++
                skipSpace()
                if (out.containsKey(key)) fail("le champ « $key » apparaît deux fois")
                out[key] = value(depth + 1)
                skipSpace()
                if (atEnd()) fail("objet non terminé (« } » manquant)")
                when (s[i++]) {
                    ',' -> {}
                    '}' -> return out
                    else -> { i--; fail("virgule ou « } » attendu") }
                }
            }
        }
    }

    // ------------------------------------------------------------------ écriture

    /** Écrit [v] (Map, List, String, nombre, Boolean, null) avec retraits de 2 espaces. Les listes de nombres restent sur une ligne. */
    fun write(v: Any?): String = StringBuilder().also { put(it, v, 0) }.append('\n').toString()

    private fun put(sb: StringBuilder, v: Any?, level: Int) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v)
            is Double -> sb.append(if (v == Math.rint(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString())
            is String -> quote(sb, v)
            is List<*> -> {
                if (v.isEmpty()) { sb.append("[]"); return }
                if (v.all { it is Number || it is String || it is Boolean }) {
                    sb.append('[')
                    v.forEachIndexed { k, x -> if (k > 0) sb.append(", "); put(sb, x, level) }
                    sb.append(']')
                    return
                }
                sb.append("[\n")
                v.forEachIndexed { k, x ->
                    indent(sb, level + 1); put(sb, x, level + 1)
                    sb.append(if (k < v.size - 1) ",\n" else "\n")
                }
                indent(sb, level); sb.append(']')
            }
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append("{\n")
                val entries = v.entries.toList()
                entries.forEachIndexed { k, e ->
                    indent(sb, level + 1); quote(sb, e.key.toString()); sb.append(": "); put(sb, e.value, level + 1)
                    sb.append(if (k < entries.size - 1) ",\n" else "\n")
                }
                indent(sb, level); sb.append('}')
            }
            else -> throw IllegalArgumentException("Type JSON non géré : ${v::class}")
        }
    }

    private fun indent(sb: StringBuilder, level: Int) { repeat(level) { sb.append("  ") } }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u%04x".format(c.code))
            else -> sb.append(c)
        }
        sb.append('"')
    }
}
