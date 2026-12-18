package com.studiotab.app.player

import com.studiotab.app.data.storage.StemVersion
import com.studiotab.app.domain.Naming
import java.io.File
import java.security.MessageDigest

/**
 * Pistes « préparées » : les 6 pistes d'un morceau décodées une fois pour toutes en PCM 16 bits, gardées dans le
 * stockage privé de l'appli (pas dans le cache, que le système peut vider). Ouvrir le lecteur sur un morceau préparé
 * est alors instantané, et plusieurs morceaux peuvent rester prêts en même temps.
 *
 * Un dossier par morceau, avec un fichier `ready.txt` écrit EN DERNIER : sans lui, le morceau n'est pas prêt.
 * Il contient le nom du morceau puis l'empreinte des pistes M4A d'origine (nom, taille, date) : si on les remplace
 * (nouvelle séparation), l'empreinte ne correspond plus et la préparation est refaite.
 */
class PreparedStore(private val root: File) {
    init {
        root.mkdirs()
    }

    private fun dir(base: String) = File(root, key(base))

    private fun key(base: String): String =
        MessageDigest.getInstance("SHA-1").digest(base.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    private fun marker(base: String) = File(dir(base), MARKER)

    /** Nom de fichier de travail d'une piste, lié à la version du fichier d'origine. */
    private fun fileName(stem: String, e: StemVersion) = "${stem}_${e.size}_${e.modified}.pcm"

    /** Empreinte des pistes d'origine, dans l'ordre de [Naming.STEM_NAMES]. */
    fun fingerprint(stems: List<StemVersion>): String =
        Naming.STEM_NAMES.indices.joinToString(";") { i -> "${Naming.STEM_NAMES[i]}:${stems[i].size}:${stems[i].modified}" }

    fun wantedFiles(base: String, stems: List<StemVersion>): List<File> =
        Naming.STEM_NAMES.mapIndexed { i, n -> File(dir(base), fileName(n, stems[i])) }

    /** Les 6 fichiers prêts si la préparation est complète ET correspond à l'empreinte donnée, sinon null. */
    fun readyFiles(base: String, stems: List<StemVersion>): List<File>? {
        val m = marker(base)
        if (!m.isFile) return null
        val lines = runCatching { m.readLines() }.getOrNull() ?: return null
        if (lines.size < 2 || lines[1] != fingerprint(stems)) return null
        val files = wantedFiles(base, stems)
        return files.takeIf { f -> f.all { it.isFile && it.length() > 0 } }
    }

    /** Noms des morceaux préparés (complets). Rapide : ne regarde que les fichiers repères. */
    fun readyBases(): Set<String> =
        root.listFiles()?.mapNotNull { d ->
            val m = File(d, MARKER)
            if (m.isFile) runCatching { m.useLines { it.firstOrNull() } }.getOrNull() else null
        }?.toSet().orEmpty()

    /** Dossier de travail du morceau (créé au besoin) ; les fichiers d'une ancienne version en sont retirés. */
    fun workDir(base: String, wanted: List<File>): File {
        val d = dir(base).apply { mkdirs() }
        marker(base).delete() // la préparation redevient « incomplète » tant qu'elle n'est pas finie
        d.listFiles()?.filter { it.name != MARKER && it !in wanted }?.forEach { it.delete() }
        return d
    }

    fun commit(base: String, stems: List<StemVersion>) {
        val tmp = File(dir(base), "$MARKER.tmp")
        tmp.writeText(base + "\n" + fingerprint(stems) + "\n")
        tmp.renameTo(marker(base))
    }

    /** Reprend les 6 fichiers PCM produits par la séparation : la préparation est alors gratuite. */
    fun adopt(base: String, stems: List<StemVersion>, pcmByStem: Map<String, File>): Boolean {
        val wanted = wantedFiles(base, stems)
        workDir(base, wanted)
        for ((i, n) in Naming.STEM_NAMES.withIndex()) {
            val src = pcmByStem[n] ?: return false
            if (!src.renameTo(wanted[i])) {
                src.copyTo(wanted[i], overwrite = true)
                src.delete()
            }
        }
        commit(base, stems)
        return true
    }

    fun touch(base: String) {
        marker(base).setLastModified(System.currentTimeMillis())
    }

    fun delete(base: String) {
        dir(base).deleteRecursively()
    }

    fun usedBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Libère de la place en supprimant les morceaux utilisés le moins récemment, sauf ceux de [keep]. */
    fun evict(limitBytes: Long, keep: Set<String>) {
        var used = usedBytes()
        if (used <= limitBytes) return
        val keepKeys = keep.map(::key).toSet()
        val candidates = root.listFiles()?.filter { it.isDirectory && it.name !in keepKeys }
            ?.sortedBy { File(it, MARKER).takeIf(File::isFile)?.lastModified() ?: 0L }.orEmpty()
        for (d in candidates) {
            if (used <= limitBytes) break
            val size = d.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            d.deleteRecursively()
            used -= size
        }
    }

    fun clear(keep: Set<String>) {
        val keepKeys = keep.map(::key).toSet()
        root.listFiles()?.filter { it.isDirectory && it.name !in keepKeys }?.forEach { it.deleteRecursively() }
    }

    private companion object {
        const val MARKER = "ready.txt"
    }
}
