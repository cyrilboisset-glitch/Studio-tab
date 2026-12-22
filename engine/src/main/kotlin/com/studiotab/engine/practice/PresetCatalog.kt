package com.studiotab.engine.practice

import com.studiotab.engine.plugpro.PresetFile
import com.studiotab.engine.plugpro.PresetImport
import com.studiotab.engine.plugpro.PresetJson
import com.studiotab.engine.plugpro.SongMatch

/** Un morceau du catalogue et ses presets (guitare, basse). */
data class CatalogSong(val artist: String, val title: String, val presets: List<PresetFile>) {
    /** Le nom tel qu'il apparaît dans la bibliothèque : « Artiste - Titre ». */
    val base: String get() = "$artist - $title"
}

/**
 * Le catalogue de presets livré avec l'appli, hors ligne : un fichier au format d'import ordinaire
 * (`ressources/catalogue/presets.json`), où chaque preset nomme son morceau.
 */
object PresetCatalog {
    private const val PATH = "/catalogue/presets.json"

    val songs: List<CatalogSong> by lazy {
        val text = PresetCatalog::class.java.getResourceAsStream(PATH)?.use { it.readBytes().toString(Charsets.UTF_8) }
        val parsed = text?.let { PresetJson.parse(it) } as? PresetImport.Ok
        group(parsed?.presets.orEmpty())
    }

    fun group(presets: List<PresetFile>): List<CatalogSong> =
        presets.filter { it.song != null && " - " in it.song }
            .groupBy { it.song!! }
            .map { (song, list) ->
                CatalogSong(song.substringBefore(" - "), song.substringAfter(" - "), list.sortedBy { SongMatch.SLOTS.indexOf(SongMatch.slotOf(it.instrument)) })
            }
            .sortedWith(compareBy({ SongMatch.key(it.artist) }, { SongMatch.key(it.title) }))

    /** Recherche par groupe ou par titre (casse, accents et ponctuation ignorés) ; une recherche vide donne tout. */
    fun search(query: String, all: List<CatalogSong> = songs): List<CatalogSong> {
        val words = query.trim().split(Regex("\\s+")).map { SongMatch.key(it) }.filter { it.isNotEmpty() }
        return all.filter { s -> val k = SongMatch.key(s.base); words.all { it in k } }
    }

    /**
     * Les morceaux du catalogue qui correspondent à un nom de la bibliothèque : le même nom, ou le même nom suivi
     * d'une précision entre parenthèses ou crochets (« … (live) », « … [remaster] »).
     */
    fun forSong(base: String, all: List<CatalogSong> = songs): List<CatalogSong> {
        val keys = setOf(SongMatch.key(base), SongMatch.key(base.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]\\s*$"), "")))
        return all.filter { SongMatch.key(it.base) in keys }
    }
}
