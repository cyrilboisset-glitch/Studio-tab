package com.studiotab.app.setlists

import com.studiotab.engine.practice.Setlist
import com.studiotab.engine.practice.Setlists
import java.io.File
import java.io.IOException

/** Les listes de morceaux, dans un seul fichier. Aucun type Android ici, pour pouvoir le tester sur ordinateur. */
class SetlistStore(private val file: File) {

    /** Les listes gardées. Un fichier illisible est mis de côté (et non écrasé) : on repart d'une liste vide. */
    fun load(): List<Setlist> {
        if (!file.isFile) return emptyList()
        return try {
            Setlists.decode(file.readText())
        } catch (_: Exception) {
            file.renameTo(File(file.path + ".illisible"))
            emptyList()
        }
    }

    fun save(all: List<Setlist>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(Setlists.encode(all))
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw IOException("Impossible d'enregistrer les listes.")
        }
    }
}
