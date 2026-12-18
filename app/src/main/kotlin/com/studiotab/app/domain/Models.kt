package com.studiotab.app.domain

/** Une chanson de la bibliothèque. L'état se déduit des fichiers présents sur le disque. */
data class Song(
    val baseName: String,
    val artist: String,
    val title: String,
    val sourceName: String,
    val coverPath: String?,
    val hasStems: Boolean,
    val hasTabs: Boolean,
) {
    /** Libellés d'état affichés dans la bibliothèque. */
    val statusLabels: List<String>
        get() = buildList {
            if (hasStems) add("Pistes prêtes")
            if (hasTabs) add("Tablatures prêtes")
            if (isEmpty()) add("Non traitée")
        }
}

enum class FolderKind(val label: String) {
    SOURCES("Source"),
    STEMS("Pistes"),
    BACKING("Backing tracks"),
    TABS("Tablatures"),
}

enum class ConflictMode { SKIP, REPLACE, KEEP_BOTH }

class AlreadyExistsException(val baseName: String) : Exception("« $baseName » existe déjà")
