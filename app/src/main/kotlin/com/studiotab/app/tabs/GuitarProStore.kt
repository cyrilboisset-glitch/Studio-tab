package com.studiotab.app.tabs

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.Naming
import com.studiotab.engine.gp.GpFormatException
import com.studiotab.engine.gp.GpSong
import com.studiotab.engine.gp.GuitarProParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Une tablature lue dans « 4 Tablatures/Artiste - Titre/ ». */
class LoadedTab(val fileName: String, val song: GpSong)

/** Garde le fichier Guitar Pro d'un morceau dans « 4 Tablatures/Artiste - Titre/ » (visible par l'utilisateur) et le relit. */
class GuitarProStore(
    private val context: Context,
    private val storage: StorageRepository,
    private val saf: Saf,
) {
    /**
     * Vérifie que [source] est un fichier Guitar Pro lisible, puis le copie dans le dossier du morceau
     * (en remplaçant l'ancien). Le fichier n'est copié qu'une fois reconnu : un mauvais fichier ne remplace rien.
     */
    suspend fun import(base: String, source: Uri): LoadedTab = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(source)?.use { readLimited(it) }
            ?: throw IOException("Impossible d'ouvrir ce fichier.")
        val song = GuitarProParser.parse(bytes)
        val original = displayName(source)
        val ext = original?.let { Naming.extension(it) }?.takeIf { it in Naming.GUITAR_PRO_EXTENSIONS } ?: if (song.version == "7") "gp" else "gp${song.version.substringBefore('.')}"
        val name = (original?.let { Naming.stem(it).takeIf { s -> s.isNotBlank() && !s.contains('/') } } ?: "tablature").let { "$it.$ext" }
        write(base, name, bytes)
        LoadedTab(name, song)
    }

    /** Enregistre un fichier Guitar Pro produit par l'appli (conversion d'un PDF) ; il est relu pour garantir qu'il s'ouvre. */
    suspend fun saveBytes(base: String, fileName: String, bytes: ByteArray): LoadedTab = withContext(Dispatchers.IO) {
        val song = GuitarProParser.parse(bytes)
        write(base, fileName, bytes)
        LoadedTab(fileName, song)
    }

    /** Remplace la tablature du morceau par [bytes] sous le nom [name]. */
    private suspend fun write(base: String, name: String, bytes: ByteArray) {
        val layout = storage.layout() ?: throw IOException("Le dossier « Backing Tracks » n'est pas accessible.")
        val dir = saf.ensureDir(layout.tabs, base)
        saf.list(dir).filter { isGuitarPro(it.name) }.forEach { saf.delete(it.uri) }
        val uri = saf.createFile(dir, name, "application/octet-stream")
        context.contentResolver.openOutputStream(uri, "w")?.use { it.write(bytes) } ?: throw IOException("Impossible d'écrire le fichier.")
    }

    /** Lit un PDF choisi par l'utilisateur (texte et traits). Lève [PdfReadException] avec un message affichable. */
    suspend fun readPdf(source: Uri): List<com.studiotab.engine.gp.PdfPageContent> = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(source)?.use { readLimited(it, PDF_MAX_BYTES, "Ce PDF est trop volumineux (plus de 40 Mo).") }
            ?: throw PdfReadException("Impossible d'ouvrir ce fichier.")
        PdfExtractor.extract(context, bytes.inputStream())
    }

    /** La tablature Guitar Pro du morceau, ou null s'il n'y en a pas. Lève [GpFormatException] si le fichier est abîmé. */
    suspend fun load(base: String): LoadedTab? = withContext(Dispatchers.IO) {
        val layout = storage.layout() ?: return@withContext null
        val dirEntry = saf.findChild(layout.tabs, base)?.takeIf { it.isDir } ?: return@withContext null
        val file = saf.list(dirEntry.asFolder).filter { isGuitarPro(it.name) }.maxByOrNull { it.modified } ?: return@withContext null
        val bytes = context.contentResolver.openInputStream(file.uri)?.use { readLimited(it) }
            ?: throw IOException("Impossible d'ouvrir « ${file.name} ».")
        LoadedTab(file.name, GuitarProParser.parse(bytes))
    }

    suspend fun remove(base: String): Boolean = withContext(Dispatchers.IO) {
        val layout = storage.layout() ?: return@withContext false
        val dirEntry = saf.findChild(layout.tabs, base)?.takeIf { it.isDir } ?: return@withContext false
        saf.list(dirEntry.asFolder).filter { isGuitarPro(it.name) }.forEach { saf.delete(it.uri) }
        true
    }

    private fun isGuitarPro(name: String) = Naming.extension(name) in Naming.GUITAR_PRO_EXTENSIONS

    fun displayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun readLimited(input: java.io.InputStream, max: Int = MAX_BYTES, tooBig: String = "Fichier trop volumineux pour une tablature Guitar Pro."): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > max) throw GpFormatException(tooBig)
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_BYTES = 25 * 1024 * 1024
        const val PDF_MAX_BYTES = 40 * 1024 * 1024
    }
}
