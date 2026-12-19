package com.studiotab.app.profiles

import com.studiotab.engine.plugpro.MiniJson
import com.studiotab.engine.plugpro.PresetFile
import com.studiotab.engine.plugpro.PresetImport
import com.studiotab.engine.plugpro.PresetJson
import com.studiotab.engine.plugpro.SongMatch
import java.io.File
import java.text.Normalizer
import java.util.Locale

/** Un profil gardé sur le téléphone : son identifiant (nom du fichier) et son contenu. */
class StoredProfile(val id: String, val file: PresetFile, val modified: Long = 0)

/**
 * Les profils (presets Plug Pro) enregistrés dans l'appli : un fichier JSON par profil, dans [root].
 * Aucun type Android ici, pour pouvoir le tester sur ordinateur.
 */
class ProfileStore(private val root: File) {

    /** Tous les profils lisibles, par ordre alphabétique. Un fichier abîmé est ignoré. */
    fun list(): List<StoredProfile> {
        val files = root.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { f ->
            val text = try { f.readText() } catch (_: Exception) { return@mapNotNull null }
            (PresetJson.parse(text) as? PresetImport.Ok)?.presets?.singleOrNull()
                ?.let { StoredProfile(f.name.removeSuffix(".json"), it, f.lastModified()) }
        }.sortedBy { it.file.name.lowercase(Locale.ROOT) }
    }

    /**
     * Enregistre [file]. Si un profil porte déjà ce nom, le nouveau devient « Nom (2) », « Nom (3) »… :
     * rien n'est jamais écrasé. Retourne le profil tel qu'il est gardé.
     */
    fun add(file: PresetFile): StoredProfile {
        root.mkdirs()
        val names = list().map { it.file.name.lowercase(Locale.ROOT) }.toSet()
        var name = file.name
        var n = 2
        while (name.lowercase(Locale.ROOT) in names) name = "${file.name} (${n++})"
        val kept = if (name == file.name) file else PresetFile(name, file.instrument, file.notes, file.preset, file.song)
        val id = freeId(slug(name))
        val tmp = File(root, "$id.json.tmp")
        tmp.writeText(PresetJson.write(listOf(kept)))
        if (!tmp.renameTo(File(root, "$id.json"))) {
            tmp.delete()
            throw java.io.IOException("Impossible d'enregistrer le profil.")
        }
        return StoredProfile(id, kept, File(root, "$id.json").lastModified())
    }

    fun delete(id: String) {
        if (!id.matches(ID)) return
        File(root, "$id.json").delete()
        // Les choix qui pointaient vers ce profil sont effacés : un autre profil du même nom ne doit pas en hériter.
        val all = links()
        if (all.values.any { m -> m.any { (k, v) -> k in SongMatch.SLOTS && v == id } }) {
            writeLinks(
                all.mapValues { (_, m) -> m.filter { (k, v) -> !(k in SongMatch.SLOTS && v == id) } }.filterValues { it.isNotEmpty() },
            )
        }
    }

    // ------------------------------------------------------------------ profils choisis pour un morceau

    private val linksFile get() = File(root, LINKS_FILE)

    /** Choix faits à la main : morceau → (« guitare » ou « basse » → identifiant du profil, ou « - » pour aucun). */
    fun links(): Map<String, Map<String, String>> {
        val f = linksFile
        if (!f.isFile) return emptyMap()
        val root = try { MiniJson.parse(f.readText()) as? Map<*, *> } catch (_: Exception) { null } ?: return emptyMap()
        val out = LinkedHashMap<String, Map<String, String>>()
        for ((base, slots) in root) {
            if (base !is String || slots !is Map<*, *>) continue
            val m = LinkedHashMap<String, String>()
            for ((slot, id) in slots) {
                if (id !is String) continue
                if (slot in SongMatch.SLOTS && (id == NONE || id.matches(ID))) m[slot as String] = id
                else if (slot == PLAYED && id in SongMatch.SLOTS) m[PLAYED] = id
            }
            if (m.isNotEmpty()) out[base] = m
        }
        return out
    }

    /** Choisit le profil d'un morceau pour un instrument : [value] est un identifiant, [NONE] pour aucun, null pour revenir au choix automatique. */
    fun setLink(base: String, slot: String, value: String?) {
        require(slot in SongMatch.SLOTS)
        require(value == null || value == NONE || value.matches(ID))
        setKey(base, slot, value)
    }

    /** L'instrument que l'on joue sur ce morceau (« guitare » ou « basse »), ou null pour laisser l'appli décider d'après la piste coupée. */
    fun setPlayed(base: String, slot: String?) {
        require(slot == null || slot in SongMatch.SLOTS)
        setKey(base, PLAYED, slot)
    }

    private fun setKey(base: String, key: String, value: String?) {
        val all = LinkedHashMap(links().mapValues { LinkedHashMap(it.value) })
        val m = all.getOrPut(base) { LinkedHashMap() }
        if (value == null) m.remove(key) else m[key] = value
        if (m.isEmpty()) all.remove(base)
        writeLinks(all)
    }

    /** Le morceau a changé de nom : ses choix le suivent. */
    fun moveLinks(oldBase: String, newBase: String) {
        if (oldBase == newBase) return
        val all = LinkedHashMap(links().mapValues { LinkedHashMap(it.value) })
        val m = all.remove(oldBase) ?: return
        all[newBase] = m
        writeLinks(all)
    }

    // ------------------------------------------------------------------ options

    /** Envoyer tout seul au Plug Pro le preset du morceau quand on l'ouvre dans le lecteur (oui par défaut). */
    fun autoSend(): Boolean {
        val f = File(root, OPTIONS_FILE)
        if (!f.isFile) return true
        val m = try { MiniJson.parse(f.readText()) as? Map<*, *> } catch (_: Exception) { null }
        return (m?.get("envoiAuto") as? Boolean) ?: true
    }

    fun setAutoSend(on: Boolean) {
        root.mkdirs()
        val tmp = File(root, "$OPTIONS_FILE.tmp")
        tmp.writeText(MiniJson.write(linkedMapOf("envoiAuto" to on)))
        if (!tmp.renameTo(File(root, OPTIONS_FILE))) {
            tmp.delete()
            throw java.io.IOException("Impossible d'enregistrer l'option.")
        }
    }

    private fun writeLinks(all: Map<String, Map<String, String>>) {
        root.mkdirs()
        val tmp = File(root, "$LINKS_FILE.tmp")
        tmp.writeText(MiniJson.write(all))
        if (!tmp.renameTo(linksFile)) {
            tmp.delete()
            throw java.io.IOException("Impossible d'enregistrer le choix.")
        }
    }

    private fun freeId(base: String): String {
        var id = base
        var n = 2
        while (File(root, "$id.json").exists()) id = "$base-${n++}"
        return id
    }

    companion object {
        private val ID = Regex("[a-z0-9-]{1,60}")
        private const val LINKS_FILE = "liens.txt"
        private const val OPTIONS_FILE = "options.txt"

        /** Clé, dans le choix d'un morceau, de l'instrument que l'on joue. */
        const val PLAYED = "joue"

        /** Valeur d'un choix « aucun preset pour ce morceau et cet instrument ». */
        const val NONE = "-"

        /** Nom de fichier sûr : minuscules sans accents, lettres, chiffres et tirets. */
        fun slug(name: String): String {
            val ascii = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            val s = ascii.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(50).trim('-')
            return s.ifEmpty { "profil" }
        }
    }
}
