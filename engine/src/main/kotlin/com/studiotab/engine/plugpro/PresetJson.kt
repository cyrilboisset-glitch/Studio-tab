package com.studiotab.engine.plugpro

import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** Un preset avec ses informations : ce qu'on échange en JSON. */
class PresetFile(
    val name: String,
    /** « guitare », « basse »… (libre, facultatif). */
    val instrument: String?,
    /** Sources, hypothèses, conseils : tout ce qui aide à juger le réglage. */
    val notes: String?,
    val preset: PlugProPreset,
    /** Le morceau visé, écrit comme dans la bibliothèque (« Artiste - Titre ») : l'appli y rattache le preset. */
    val song: String? = null,
)

/** Rattachement d'un preset à un morceau : l'instrument (« guitare » ou « basse ») et le nom du morceau, comparés sans accents ni ponctuation. */
object SongMatch {
    const val GUITAR = "guitare"
    const val BASS = "basse"
    val SLOTS = listOf(GUITAR, BASS)

    /** « guitare » ou « basse » d'après le texte libre de `instrument` (casse et accents ignorés), sinon null. */
    fun slotOf(instrument: String?): String? {
        val t = key(instrument ?: return null)
        return when {
            t.startsWith("guitar") -> GUITAR
            t.startsWith("bass") -> BASS
            else -> null
        }
    }

    /** Forme comparable d'un nom : minuscules, sans accents, lettres et chiffres seulement (« Muse – Hysteria » = « muse hysteria »). */
    fun key(name: String): String =
        java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT)
}

sealed interface PresetImport {
    class Ok(val presets: List<PresetFile>, val warnings: List<String>) : PresetImport
    class Failed(val errors: List<String>) : PresetImport
}

/** Résumé d'une ligne : ampli + baffle, puis les effets allumés. */
fun PlugProPreset.summaryLine(): String {
    val amp = module("amp")
    val parts = mutableListOf(amp.effect.name + if (amp.enabled) "" else " (coupé)")
    module("cab").let { if (it.enabled) parts += it.effect.name }
    for (key in listOf("efx", "mod", "delay", "reverb")) {
        val m = module(key)
        if (m.enabled) parts += m.effect.name
    }
    return parts.joinToString(" · ")
}

/**
 * Le preset Plug Pro en JSON lisible, pour l'importer et l'exporter.
 *
 * Un fichier contient soit un preset (`{ "nom": …, "modules": {…} }`), soit plusieurs
 * (`{ "presets": [ … ] }` ou une simple liste). Les noms d'effets et de réglages sont ceux de l'éditeur.
 * Un module absent du fichier est coupé. Un réglage absent garde la valeur par défaut de l'effet.
 *
 * Valeurs d'un réglage : un entier de 0 à 100 (valeur du fil), ou un texte avec unité pour les réglages en
 * dB (`"+3 dB"`), en fréquence (`"80 Hz"`, `"8 kHz"`) et en durée de delay (`"420 ms"`), ou le nom d'un interrupteur (`"On"`).
 */
object PresetJson {
    const val FORMAT = "studiotab-preset"
    const val FORMAT_BUNDLE = "studiotab-presets"
    const val VERSION = 1
    const val MAX_PRESETS = 200
    private const val MAX_ERRORS = 10
    private const val MAX_NAME = 80
    private const val MAX_NOTES = 4000

    private val TOP_KEYS = setOf("format", "version", "nom", "morceau", "instrument", "notes", "niveau", "ordre", "modules")
    private val MODULE_KEYS = setOf("effet", "actif", "reglages")

    // ------------------------------------------------------------------ lecture

    private class Ctx {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        fun err(where: String, msg: String) { errors += if (where.isEmpty()) msg else "$where : $msg" }
    }

    fun parse(text: String): PresetImport {
        if (text.isBlank()) return PresetImport.Failed(listOf("Le texte est vide."))
        val root = try {
            MiniJson.parse(text)
        } catch (e: MiniJson.ParseError) {
            return PresetImport.Failed(listOf(e.message ?: "JSON invalide."))
        }
        val ctx = Ctx()
        val items: List<Pair<String, Any?>> = when (root) {
            is List<*> -> root.mapIndexed { i, v -> "presets[${i + 1}]" to v }
            is Map<*, *> -> {
                val f = root["format"]
                if (f != null && f != FORMAT && f != FORMAT_BUNDLE) {
                    ctx.err("format", "« $f » n'est pas reconnu (attendu : « $FORMAT » ou « $FORMAT_BUNDLE »).")
                }
                checkVersion(root, ctx)
                val list = root["presets"]
                when {
                    list == null -> listOf("" to root)
                    list !is List<*> -> { ctx.err("presets", "doit être une liste de presets."); emptyList() }
                    else -> list.mapIndexed { i, v -> "presets[${i + 1}]" to v }
                }
            }
            else -> return PresetImport.Failed(listOf("Le JSON doit être un objet { … } ou une liste de presets."))
        }
        if (items.isEmpty() && ctx.errors.isEmpty()) ctx.err("", "aucun preset dans ce fichier.")
        if (items.size > MAX_PRESETS) ctx.err("", "trop de presets (${items.size}) : $MAX_PRESETS au maximum par fichier.")

        val out = ArrayList<PresetFile>()
        if (items.size <= MAX_PRESETS) for ((where, item) in items) {
            if (item !is Map<*, *>) { ctx.err(where, "doit être un objet { … }."); continue }
            // Dans une liste, on cite le nom du preset pour retrouver lequel est fautif.
            val label = if (where.isEmpty()) where
            else (item["nom"] as? String)?.takeIf { it.isNotBlank() }?.let { "$where « ${it.trim()} »" } ?: where
            parsePreset(item, label, ctx)?.let { out += it }
        }
        return if (ctx.errors.isNotEmpty()) {
            val shown = ctx.errors.take(MAX_ERRORS)
            val more = ctx.errors.size - shown.size
            PresetImport.Failed(if (more > 0) shown + "… et $more autre(s) problème(s)." else shown)
        } else PresetImport.Ok(out, ctx.warnings)
    }

    private fun checkVersion(o: Map<*, *>, ctx: Ctx) {
        val v = o["version"] ?: return
        if (v !is Double || v != Math.rint(v)) ctx.err("version", "doit être un nombre entier.")
        else if (v > VERSION) ctx.err("version", "${v.toInt()} est plus récente que ce que cette appli sait lire ($VERSION). Mettez l'appli à jour.")
    }

    private fun parsePreset(o: Map<*, *>, where: String, ctx: Ctx): PresetFile? {
        val before = ctx.errors.size
        fun at(path: String) = if (where.isEmpty()) path else "$where › $path"

        for (k in o.keys) if (k != "presets" && k !in TOP_KEYS) ctx.warnings += "${at(k.toString())} : champ inconnu, ignoré."
        if (where.isNotEmpty()) checkVersion(o, ctx)

        val name = (o["nom"] as? String)?.trim()
        if (o["nom"] !is String || name.isNullOrEmpty()) ctx.err(at("nom"), "le nom du preset est obligatoire (texte).")
        else if (name.length > MAX_NAME) ctx.err(at("nom"), "trop long (${name.length} caractères, $MAX_NAME au maximum).")

        val instrument = optString(o, "instrument", where, ctx, 40)
        val song = optString(o, "morceau", where, ctx, 120)
        if (song != null && SongMatch.slotOf(instrument) == null) {
            ctx.warnings += "${at("morceau")} : sans instrument « guitare » ou « basse », le preset ne sera pas rattaché tout seul au morceau."
        }
        val notes = optString(o, "notes", where, ctx, MAX_NOTES)

        val master = when (val v = o["niveau"]) {
            null -> 50
            is Double -> if (v == Math.rint(v) && v in 0.0..100.0) v.toInt()
            else { ctx.err(at("niveau"), "doit être un entier de 0 à 100."); 50 }
            else -> { ctx.err(at("niveau"), "doit être un nombre de 0 à 100."); 50 }
        }

        val preset = PlugProPreset.defaults()
        for (m in preset.modules) m.enabled = false

        // Chaîne d'effets.
        when (val ord = o["ordre"]) {
            null -> {}
            is List<*> -> {
                val heads = ArrayList<Int>()
                for ((i, k) in ord.withIndex()) {
                    val mod = PlugProCatalog.modules.firstOrNull { it.key == k }
                    if (mod == null) ctx.err(at("ordre[${i + 1}]"), "« $k » n'est pas un module. Modules : ${moduleKeys()}.")
                    else heads += mod.head
                }
                if (heads.size == ord.size) {
                    if (heads.sorted() != PlugProPreset.DEFAULT_ORDER.sorted()) {
                        ctx.err(at("ordre"), "doit citer chacun des 9 modules une seule fois (${moduleKeys()}).")
                    } else preset.order = heads
                }
            }
            else -> ctx.err(at("ordre"), "doit être une liste de modules.")
        }

        // Modules.
        val mods = o["modules"]
        if (mods !is Map<*, *>) ctx.err(at("modules"), "obligatoire : un objet qui décrit les modules (${moduleKeys()}).")
        else for ((key, body) in mods) {
            val mod = preset.modules.firstOrNull { it.def.key == key }
            if (mod == null) { ctx.err(at("modules.$key"), "module inconnu. Modules : ${moduleKeys()}."); continue }
            parseModule(mod, body, at("modules.$key"), ctx)
        }

        if (ctx.errors.size > before || name == null) return null
        preset.master = master
        return PresetFile(name, instrument, notes, preset, song)
    }

    private fun optString(o: Map<*, *>, key: String, where: String, ctx: Ctx, max: Int): String? {
        val v = o[key] ?: return null
        val path = if (where.isEmpty()) key else "$where › $key"
        if (v !is String) { ctx.err(path, "doit être un texte."); return null }
        if (v.length > max) { ctx.err(path, "trop long (${v.length} caractères, $max au maximum)."); return null }
        return v.trim().ifEmpty { null }
    }

    private fun moduleKeys() = PlugProCatalog.modules.joinToString(", ") { it.key }

    private fun parseModule(m: ModuleState, body: Any?, path: String, ctx: Ctx) {
        if (body !is Map<*, *>) { ctx.err(path, "doit être un objet { \"effet\": …, \"actif\": …, \"reglages\": {…} }."); return }
        for (k in body.keys) if (k !in MODULE_KEYS) ctx.err("$path.$k", "champ inconnu (attendu : ${MODULE_KEYS.joinToString(", ")}).")

        val pos = when (val e = body["effet"]) {
            null -> 0
            is String -> {
                val found = m.def.effects.indexOfFirst { norm(it.name) == norm(e) }
                if (found < 0) ctx.err("$path.effet", "« $e » n'existe pas dans ce module. Choix : ${effectChoices(m.def)}.")
                found.coerceAtLeast(0)
            }
            else -> { ctx.err("$path.effet", "doit être le nom d'un effet (texte)."); 0 }
        }
        m.effectPos = pos
        m.values = PlugProPreset.defaultsOf(m.def.effects[pos])
        m.enabled = when (val a = body["actif"]) {
            null -> true
            is Boolean -> a
            else -> { ctx.err("$path.actif", "doit être true ou false."); true }
        }

        val reg = body["reglages"] ?: return
        if (reg !is Map<*, *>) { ctx.err("$path.reglages", "doit être un objet { \"Gain\": 60, … }."); return }
        val eff = m.def.effects[pos]
        for ((name, v) in reg) {
            val pi = eff.params.indexOfFirst { norm(it.name) == norm(name.toString()) }
            if (pi < 0) {
                ctx.err("$path.reglages.$name", "réglage inconnu pour « ${eff.name} ». Réglages : ${eff.params.joinToString(", ") { it.name }}.")
                continue
            }
            paramValue(eff.params[pi], v, "$path.reglages.$name", ctx)?.let { m.values[pi] = it }
        }
    }

    private fun effectChoices(d: ModuleDef): String {
        val names = d.effects.map { it.name }
        val shown = names.filterNot { it.startsWith("IR perso") }
        return shown.joinToString(", ") + if (shown.size < names.size) " (et IR perso 1 à ${names.size - shown.size})" else ""
    }

    /** Compare sans tenir compte de la casse, des espaces ni de la ponctuation (« Phase 90 » = « phase90 »). */
    private fun norm(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun paramValue(p: ParamDef, v: Any?, path: String, ctx: Ctx): Int? {
        val max = PlugProValues.max(p)
        when (v) {
            is Double -> {
                if (v != Math.rint(v)) { ctx.err(path, "doit être un entier (reçu $v)."); return null }
                if (v < 0 || v > max) { ctx.err(path, "${v.toInt()} est hors de 0 à $max."); return null }
                return v.toInt()
            }
            is String -> {
                if (p.kind == ParamKind.SWITCH) {
                    val i = p.switchLabels.indexOfFirst { norm(it) == norm(v) }
                    if (i < 0) ctx.err(path, "« $v » inconnu. Choix : ${p.switchLabels.joinToString(", ")}.")
                    return i.takeIf { it >= 0 }
                }
                return humanToWire(p.kind, v, path, ctx)
            }
            else -> { ctx.err(path, "doit être un nombre ou un texte avec unité."); return null }
        }
    }

    private val HUMAN = Regex("""^\s*([+-]?\d+(?:[.,]\d+)?)\s*([a-zA-Z]*)\s*$""")

    private fun humanToWire(kind: ParamKind, text: String, path: String, ctx: Ctx): Int? {
        val m = HUMAN.matchEntire(text)
        val num = m?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        val unit = m?.groupValues?.get(2)?.lowercase(Locale.ROOT)
        fun bad(expect: String): Int? { ctx.err(path, "« $text » illisible : $expect."); return null }
        if (num == null || unit == null) return bad(expectedUnit(kind))
        return when (kind) {
            ParamKind.DB12, ParamKind.DB15 -> {
                if (unit != "db") return bad(expectedUnit(kind))
                val span = if (kind == ParamKind.DB12) 12.0 else 15.0
                if (num < -span || num > span) return bad("hors de −${span.toInt()} à +${span.toInt()} dB")
                ((num + span) / (2 * span) * 100).roundToInt()
            }
            ParamKind.LOWFREQ -> {
                if (unit != "hz") return bad(expectedUnit(kind))
                if (num < 20 || num > 300) return bad("hors de 20 à 300 Hz")
                ((num - 20) / 280 * 100).roundToInt()
            }
            ParamKind.HIGHFREQ -> {
                val hz = when (unit) { "hz" -> num; "khz" -> num * 1000; else -> return bad(expectedUnit(kind)) }
                if (hz < 5000 || hz > 20000) return bad("hors de 5 à 20 kHz")
                ((log10(hz) - log10(5000.0)) / (log10(20000.0) - log10(5000.0)) * 100).roundToInt()
            }
            ParamKind.TEMPO, ParamKind.TEMPO_ANALOG, ParamKind.TEMPO_TAPE, ParamKind.TEMPO_MOD -> {
                val sec = when (unit) { "ms" -> num / 1000; "s" -> num; else -> return bad(expectedUnit(kind)) }
                val lo = PlugProValues.delaySeconds(kind, 0)
                val hi = PlugProValues.delaySeconds(kind, 100)
                // Marge d'un demi-milliseconde : l'export arrondit les durées au dixième de ms.
                if (sec < lo - 0.0005 || sec > hi + 0.0005) {
                    return bad("hors de ${(lo * 1000).roundToInt()} à ${(hi * 1000).roundToInt()} ms pour cet effet")
                }
                PlugProValues.delayWireFor(kind, sec)
            }
            else -> bad("ce réglage s'écrit en entier de 0 à 100")
        }
    }

    private fun expectedUnit(kind: ParamKind) = when (kind) {
        ParamKind.DB12 -> "écrivez par exemple \"+3 dB\" (de −12 à +12 dB)"
        ParamKind.DB15 -> "écrivez par exemple \"+3 dB\" (de −15 à +15 dB)"
        ParamKind.LOWFREQ -> "écrivez par exemple \"80 Hz\" (de 20 à 300 Hz)"
        ParamKind.HIGHFREQ -> "écrivez par exemple \"8 kHz\" (de 5 à 20 kHz)"
        else -> "écrivez par exemple \"420 ms\""
    }

    // ------------------------------------------------------------------ écriture

    /** Un preset seul donne un objet ; plusieurs donnent `{ "presets": [ … ] }`. */
    fun write(files: List<PresetFile>): String {
        require(files.isNotEmpty())
        return if (files.size == 1) MiniJson.write(toMap(files[0], header = true))
        else MiniJson.write(
            linkedMapOf<String, Any?>(
                "format" to FORMAT_BUNDLE, "version" to VERSION,
                "presets" to files.map { toMap(it, header = false) },
            ),
        )
    }

    private fun toMap(f: PresetFile, header: Boolean): Map<String, Any?> {
        val p = f.preset
        val out = LinkedHashMap<String, Any?>()
        if (header) { out["format"] = FORMAT; out["version"] = VERSION }
        out["nom"] = f.name
        f.song?.let { out["morceau"] = it }
        f.instrument?.let { out["instrument"] = it }
        f.notes?.let { out["notes"] = it }
        out["niveau"] = p.master
        out["ordre"] = p.order.map { h -> PlugProCatalog.modules.first { it.head == h }.key }
        val mods = LinkedHashMap<String, Any?>()
        for (h in p.order) {
            val m = p.modules.first { it.def.head == h }
            val reg = LinkedHashMap<String, Any?>()
            m.effect.params.forEachIndexed { i, d -> reg[d.name] = wireToJson(d, m.values[i]) }
            mods[m.def.key] = linkedMapOf("effet" to m.effect.name, "actif" to m.enabled, "reglages" to reg)
        }
        out["modules"] = mods
        return out
    }

    /** Entier pour les pourcentages ; texte avec unité pour dB, fréquences et durées ; nom pour les interrupteurs. */
    private fun wireToJson(p: ParamDef, wire: Int): Any = when (p.kind) {
        ParamKind.PERCENT -> wire
        ParamKind.SWITCH -> p.switchLabels.getOrElse(wire) { wire.toString() }
        ParamKind.DB12 -> fmt("%+.2f dB", wire / 100.0 * 24 - 12)
        ParamKind.DB15 -> fmt("%+.1f dB", wire / 100.0 * 30 - 15)
        ParamKind.LOWFREQ -> fmt("%.1f Hz", wire / 100.0 * 280 + 20)
        ParamKind.HIGHFREQ -> fmt("%.0f Hz", 10.0.pow(log10(5000.0) + (log10(20000.0) - log10(5000.0)) * (wire / 100.0)))
        ParamKind.TEMPO, ParamKind.TEMPO_ANALOG, ParamKind.TEMPO_TAPE, ParamKind.TEMPO_MOD ->
            fmt("%.1f ms", PlugProValues.delaySeconds(p.kind, wire) * 1000)
    }

    private fun fmt(f: String, v: Double) = String.format(Locale.ROOT, f, v)
}
