package com.studiotab.app.studio

import java.io.File
import java.util.Properties

/** Une prise enregistrée sur un morceau. Les fichiers audio sont à côté : brut (.di) et, si l'ampli est activé, passé par l'ampli (.amp). */
data class Take(
    val id: String,
    val name: String,
    /** Début de la prise dans le morceau (échantillons à 44,1 kHz), avant compensation de latence. */
    val startFrame: Long,
    /** Avance donnée à la prise pour compenser la latence de la carte son (ms). */
    val compensationMs: Int,
    val amp: Boolean,
    val volume: Float,
    val muted: Boolean,
    val createdAt: Long,
    /** Canal retenu à l'enregistrement : « left », « right » ou « both » (information). */
    val channel: String,
)

/** Prises gardées dans le stockage privé de l'appli, un dossier par morceau. Aucun type Android : testable sur ordinateur. */
class TakeStore(private val root: File) {

    fun dir(base: String): File = File(root, safe(base))

    fun rawFile(base: String, id: String) = File(dir(base), "take-$id.raw")
    fun diFile(base: String, id: String) = File(dir(base), "take-$id.di")
    fun ampFile(base: String, id: String) = File(dir(base), "take-$id.amp")
    private fun propsFile(base: String, id: String) = File(dir(base), "take-$id.properties")

    fun newId(): String = System.currentTimeMillis().toString(36) + (0..99).random().toString().padStart(2, '0')

    /** Prises complètes (fichier brut présent), de la plus ancienne à la plus récente. */
    fun list(base: String): List<Take> {
        val files = dir(base).listFiles { f -> f.name.startsWith("take-") && f.name.endsWith(".properties") } ?: return emptyList()
        return files.mapNotNull { read(base, it) }.sortedBy { it.createdAt }
    }

    fun save(base: String, take: Take) {
        dir(base).mkdirs()
        val p = Properties()
        p["name"] = take.name
        p["start"] = take.startFrame.toString()
        p["comp"] = take.compensationMs.toString()
        p["amp"] = take.amp.toString()
        p["volume"] = take.volume.toString()
        p["muted"] = take.muted.toString()
        p["created"] = take.createdAt.toString()
        p["channel"] = take.channel
        // Écriture dans un fichier temporaire puis renommage : jamais de fichier à moitié écrit.
        val tmp = File(dir(base), "take-${take.id}.properties.tmp")
        tmp.outputStream().use { p.store(it, null) }
        if (!tmp.renameTo(propsFile(base, take.id))) {
            propsFile(base, take.id).delete()
            tmp.renameTo(propsFile(base, take.id))
        }
    }

    fun delete(base: String, id: String) {
        propsFile(base, id).delete()
        diFile(base, id).delete()
        ampFile(base, id).delete()
        rawFile(base, id).delete()
    }

    /** Le morceau a été renommé : ses prises suivent. */
    fun move(oldBase: String, newBase: String) {
        val from = dir(oldBase)
        val to = dir(newBase)
        if (!from.exists() || from == to || to.exists()) return
        to.parentFile?.mkdirs()
        from.renameTo(to)
    }

    fun deleteAll(base: String) {
        dir(base).deleteRecursively()
    }

    /** Prochain nom : « Prise 1 », « Prise 2 »… sans reprendre un numéro déjà utilisé. */
    fun nextName(existing: List<Take>): String {
        val used = existing.mapNotNull { Regex("^Prise (\\d+)$").find(it.name)?.groupValues?.get(1)?.toIntOrNull() }
        return "Prise ${(used.maxOrNull() ?: 0) + 1}"
    }

    fun usedBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Supprime les fichiers sans fiche (prise interrompue par l'arrêt de l'appli, par exemple). */
    fun cleanup(base: String) {
        val d = dir(base)
        val ids = list(base).map { it.id }.toSet()
        d.listFiles()?.forEach { f ->
            val id = Regex("^take-(.+?)\\.(raw|di|amp|properties(?:\\.tmp)?)$").find(f.name)?.groupValues?.get(1)
            if (id != null && id !in ids) f.delete()
        }
    }

    private fun read(base: String, file: File): Take? = try {
        val id = file.name.removePrefix("take-").removeSuffix(".properties")
        val p = Properties().also { pr -> file.inputStream().use { pr.load(it) } }
        if (!diFile(base, id).exists()) {
            null
        } else {
            Take(
                id = id,
                name = p.getProperty("name") ?: "Prise",
                startFrame = p.getProperty("start").toLong(),
                compensationMs = p.getProperty("comp").toInt().coerceIn(MIN_COMP_MS, MAX_COMP_MS),
                amp = p.getProperty("amp") == "true",
                volume = p.getProperty("volume").toFloat().coerceIn(0f, 1.5f),
                muted = p.getProperty("muted") == "true",
                createdAt = p.getProperty("created").toLong(),
                channel = p.getProperty("channel") ?: "both",
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun safe(base: String): String {
        val clean = base.replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().ifBlank { "morceau" }.take(60)
        return clean + "-" + Integer.toHexString(base.hashCode())
    }

    companion object {
        const val MIN_COMP_MS = 0
        const val MAX_COMP_MS = 400
        const val DEFAULT_COMP_MS = 80
    }
}
