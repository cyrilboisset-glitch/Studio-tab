package com.studiotab.app.domain

/** Noms de dossiers imposés par le cahier des charges + règles de nommage « Artiste - Titre ». */
object Naming {
    const val ROOT_NAME = "Backing Tracks"
    const val SOURCES = "1 Sources"
    const val STEMS = "2 Pistes"
    const val BACKING = "3 Backing tracks"
    const val TABS = "4 Tablatures"

    const val UNKNOWN_ARTIST = "Artiste inconnu"
    const val UNKNOWN_TITLE = "Sans titre"

    val STEM_NAMES = listOf("batterie", "basse", "guitare", "piano", "voix", "autres")

    /** Tous les formats audio courants : MP3, FLAC, AAC/M4A, OGG/Opus, WAV, etc. */
    val AUDIO_EXTENSIONS = setOf(
        "mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma",
        "aif", "aiff", "alac", "mka", "ape", "wv", "mp2", "amr", "3gp",
    )

    /** Tablatures Guitar Pro lisibles par l'appli. */
    val GUITAR_PRO_EXTENSIONS = setOf("gp3", "gp4", "gp5", "gp")

    val TAB_EXTENSIONS = setOf("txt", "musicxml", "mid", "midi") + GUITAR_PRO_EXTENSIONS

    private const val MAX_PART_LENGTH = 100

    fun extension(fileName: String): String =
        if (fileName.contains('.')) fileName.substringAfterLast('.').lowercase() else ""

    fun isAudio(fileName: String, mime: String? = null): Boolean =
        extension(fileName) in AUDIO_EXTENSIONS || mime?.startsWith("audio/") == true

    /** Nom sans l'extension audio. Les noms sans extension audio connue sont laissés tels quels. */
    fun stem(fileName: String): String {
        val ext = extension(fileName)
        return if (ext in AUDIO_EXTENSIONS) fileName.dropLast(ext.length + 1) else fileName
    }

    /** Retire les caractères interdits dans les noms de fichiers, en gardant les accents. */
    fun clean(raw: String): String {
        var s = raw
        s = s.replace(Regex("\\s*:\\s*"), " - ")
        s = s.replace(Regex("\\s*[/\\\\]\\s*"), "-")
        s = s.replace(Regex("[*?\"<>|\\u0000-\\u001F]"), "")
        s = s.replace(Regex("\\s+"), " ").trim().trim('.').trim()
        if (s.length > MAX_PART_LENGTH) s = s.take(MAX_PART_LENGTH).trim()
        return s
    }

    fun baseName(artist: String, title: String): String {
        val a = clean(artist).ifBlank { UNKNOWN_ARTIST }
        val t = clean(title).ifBlank { UNKNOWN_TITLE }
        return "$a - $t"
    }

    data class Names(val artist: String, val title: String)

    /** « Artiste - Titre » → (Artiste, Titre). Refuse les préfixes purement numériques (« 01 - Titre »). */
    fun parse(stem: String): Names? {
        val idx = stem.indexOf(" - ")
        if (idx <= 0) return null
        val artist = stem.substring(0, idx).trim()
        val title = stem.substring(idx + 3).trim()
        if (artist.isEmpty() || title.isEmpty()) return null
        if (artist.all { it.isDigit() }) return null
        return Names(artist, title)
    }

    /**
     * Détermine artiste et titre.
     * @param tagsFirst true à l'import (les tags ID3 sont plus fiables que le nom d'un fichier téléchargé),
     *                  false pour un fichier déjà présent dans « 1 Sources » (son nom fait foi).
     */
    fun resolve(stem: String, tagArtist: String?, tagTitle: String?, tagsFirst: Boolean): Names {
        val ta = tagArtist?.trim().orEmpty()
        val tt = tagTitle?.trim().orEmpty()
        val tagsOk = ta.isNotEmpty() && tt.isNotEmpty()
        val parsed = parse(stem)
        return when {
            tagsFirst && tagsOk -> Names(ta, tt)
            parsed != null -> parsed
            tagsOk -> Names(ta, tt)
            else -> Names(ta.ifEmpty { UNKNOWN_ARTIST }, tt.ifEmpty { stem.ifBlank { UNKNOWN_TITLE } })
        }
    }

    /** « X » → « X (2) » → « X (3) »… tant que le nom est pris (comparaison insensible à la casse). */
    fun uniqueBase(base: String, takenLowercase: Set<String>): String {
        if (base.lowercase() !in takenLowercase) return base
        var n = 2
        while ("$base ($n)".lowercase() in takenLowercase) n++
        return "$base ($n)"
    }
}
