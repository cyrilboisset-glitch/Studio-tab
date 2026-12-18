package com.studiotab.app.data.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.IOException

/** Un dossier accessible via le Storage Access Framework (arbre choisi par l'utilisateur + id du document). */
data class SafFolder(val tree: Uri, val docId: String) {
    val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
    val childrenUri: Uri get() = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
}

/** Ce qui identifie la version d'un fichier (utilisé pour savoir si une préparation est encore valable). */
interface StemVersion {
    val size: Long
    val modified: Long
}

data class SafEntry(
    val docId: String,
    val name: String,
    val mime: String,
    override val size: Long,
    override val modified: Long,
    val tree: Uri,
) : StemVersion {
    val isDir: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
    val asFolder: SafFolder get() = SafFolder(tree, docId)
}

/**
 * Accès aux fichiers via DocumentsContract directement (beaucoup plus rapide que DocumentFile,
 * qui fait une requête par fichier). Les erreurs sont propagées : un listing qui échoue ne doit
 * jamais être confondu avec un dossier vide.
 */
class Saf(private val resolver: ContentResolver) {

    private val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
    )

    @Throws(IOException::class)
    fun list(folder: SafFolder): List<SafEntry> {
        val out = ArrayList<SafEntry>()
        val cursor = try {
            resolver.query(folder.childrenUri, projection, null, null, null)
        } catch (e: Exception) {
            throw IOException("Lecture du dossier impossible : ${e.message}", e)
        } ?: throw IOException("Lecture du dossier impossible (fournisseur indisponible)")
        cursor.use { c ->
            while (c.moveToNext()) {
                out += SafEntry(
                    docId = c.getString(0),
                    name = c.getString(1) ?: "",
                    mime = c.getString(2) ?: "",
                    size = if (c.isNull(3)) -1L else c.getLong(3),
                    modified = if (c.isNull(4)) 0L else c.getLong(4),
                    tree = folder.tree,
                )
            }
        }
        return out
    }

    @Throws(IOException::class)
    fun findChild(folder: SafFolder, name: String): SafEntry? =
        list(folder).firstOrNull { it.name == name }

    /** Retourne le sous-dossier [name], en le créant s'il n'existe pas. */
    @Throws(IOException::class)
    fun ensureDir(folder: SafFolder, name: String): SafFolder {
        findChild(folder, name)?.let { if (it.isDir) return it.asFolder }
        val created = DocumentsContract.createDocument(
            resolver, folder.uri, DocumentsContract.Document.MIME_TYPE_DIR, name,
        ) ?: throw IOException("Impossible de créer le dossier « $name »")
        return SafFolder(folder.tree, DocumentsContract.getDocumentId(created))
    }

    @Throws(IOException::class)
    fun createFile(folder: SafFolder, name: String, mime: String): Uri =
        DocumentsContract.createDocument(resolver, folder.uri, mime, name)
            ?: throw IOException("Impossible de créer le fichier « $name »")

    fun delete(uri: Uri): Boolean = try {
        DocumentsContract.deleteDocument(resolver, uri)
    } catch (e: Exception) {
        false
    }

    /** Renomme et retourne l'URI du document renommé (ou null en cas d'échec). */
    fun rename(uri: Uri, newName: String): Uri? = try {
        DocumentsContract.renameDocument(resolver, uri, newName)
    } catch (e: Exception) {
        null
    }

    fun displayName(folder: SafFolder): String? = try {
        resolver.query(
            folder.uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
    }
}
