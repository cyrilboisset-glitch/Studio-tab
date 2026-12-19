package com.studiotab.app.profiles

import com.studiotab.engine.plugpro.PresetFile
import com.studiotab.engine.plugpro.PresetImport
import com.studiotab.engine.plugpro.PresetJson
import java.io.File
import java.text.Normalizer
import java.util.Locale

/** Un profil gardé sur le téléphone : son identifiant (nom du fichier) et son contenu. */
class StoredProfile(val id: String, val file: PresetFile)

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
                ?.let { StoredProfile(f.name.removeSuffix(".json"), it) }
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
        val kept = if (name == file.name) file else PresetFile(name, file.instrument, file.notes, file.preset)
        val id = freeId(slug(name))
        val tmp = File(root, "$id.json.tmp")
        tmp.writeText(PresetJson.write(listOf(kept)))
        if (!tmp.renameTo(File(root, "$id.json"))) {
            tmp.delete()
            throw java.io.IOException("Impossible d'enregistrer le profil.")
        }
        return StoredProfile(id, kept)
    }

    fun delete(id: String) {
        if (!id.matches(ID)) return
        File(root, "$id.json").delete()
    }

    private fun freeId(base: String): String {
        var id = base
        var n = 2
        while (File(root, "$id.json").exists()) id = "$base-${n++}"
        return id
    }

    companion object {
        private val ID = Regex("[a-z0-9-]{1,60}")

        /** Nom de fichier sûr : minuscules sans accents, lettres, chiffres et tirets. */
        fun slug(name: String): String {
            val ascii = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            val s = ascii.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(50).trim('-')
            return s.ifEmpty { "profil" }
        }
    }
}
