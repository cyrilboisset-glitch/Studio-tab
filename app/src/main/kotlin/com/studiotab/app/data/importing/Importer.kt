package com.studiotab.app.data.importing

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import com.studiotab.app.data.inbox.InboxItem
import com.studiotab.app.data.metadata.MetadataReader
import com.studiotab.app.domain.Naming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Un fichier prêt à être importé : nom et tags proposés, modifiables par l'utilisateur. */
data class ImportCandidate(
    val key: String = UUID.randomUUID().toString(),
    /** URI lisible tout de suite (copie temporaire pour un partage, URI MediaStore pour le dossier de récupération). */
    val uri: Uri,
    val displayName: String,
    val ext: String,
    val artist: String,
    val title: String,
    /** Copie temporaire à supprimer après usage (partage / sélecteur de fichiers). */
    val tempFile: File? = null,
    /** Identifiant MediaStore si le fichier vient du dossier de récupération. */
    val inboxMediaId: Long? = null,
)

class Importer(
    private val context: Context,
    private val metadata: MetadataReader,
) {
    private val stagingDir = File(context.cacheDir, "incoming").apply { mkdirs() }

    /**
     * Fichier venu du menu Partager ou du sélecteur : l'accès à l'URI est temporaire, on le copie
     * donc tout de suite dans le cache de l'appli pour pouvoir lire les tags et importer plus tard.
     */
    suspend fun stage(uri: Uri): ImportCandidate = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: "audio"
        var ext = Naming.extension(name)
        if (ext.isEmpty()) {
            val mime = context.contentResolver.getType(uri)
            ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "mp3"
        }
        val temp = File(stagingDir, "${UUID.randomUUID()}.$ext")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("Fichier illisible")
            input.use { i -> temp.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
        val tempUri = Uri.fromFile(temp)
        val info = metadata.read(tempUri)
        val names = Naming.resolve(Naming.stem(name), info.artist, info.title, tagsFirst = true)
        ImportCandidate(
            uri = tempUri,
            displayName = name,
            ext = ext,
            artist = names.artist,
            title = names.title,
            tempFile = temp,
        )
    }

    suspend fun fromInbox(item: InboxItem): ImportCandidate = withContext(Dispatchers.IO) {
        val info = metadata.read(item.uri)
        val names = Naming.resolve(
            Naming.stem(item.displayName),
            info.artist ?: item.artist,
            info.title ?: item.title,
            tagsFirst = true,
        )
        ImportCandidate(
            uri = item.uri,
            displayName = item.displayName,
            ext = Naming.extension(item.displayName).ifEmpty { "mp3" },
            artist = names.artist,
            title = names.title,
            inboxMediaId = item.mediaId,
        )
    }

    fun cleanup(candidate: ImportCandidate) {
        candidate.tempFile?.delete()
    }

    /** Supprime les copies temporaires oubliées (appli fermée en plein import). */
    fun purgeStaging() {
        stagingDir.listFiles()?.forEach { it.delete() }
    }

    private fun displayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        Log.w("Importer", "Nom de fichier illisible", e)
        null
    } ?: uri.lastPathSegment?.substringAfterLast('/')
}
