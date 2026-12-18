package com.studiotab.app.data.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.domain.Naming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Les 4 dossiers de l'arborescence « Backing Tracks ». */
data class Layout(
    val tree: Uri,
    val root: SafFolder,
    val sources: SafFolder,
    val stems: SafFolder,
    val backing: SafFolder,
    val tabs: SafFolder,
)

class StorageRepository(
    private val context: Context,
    private val settings: SettingsRepository,
    private val saf: Saf,
) {
    private val mutex = Mutex()

    /**
     * Résout (et crée si besoin) l'arborescence. Retourne null si aucun dossier n'est choisi,
     * si l'accès persistant a été perdu, ou si le dossier est inaccessible.
     */
    suspend fun layout(): Layout? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val str = settings.current().rootTree ?: return@withLock null
            if (!hasPermission(context, str)) return@withLock null
            try {
                val tree = Uri.parse(str)
                val picked = SafFolder(tree, DocumentsContract.getTreeDocumentId(tree))
                // Si l'utilisateur a directement choisi un dossier « Backing Tracks », on l'utilise tel quel.
                val root = if (saf.displayName(picked) == Naming.ROOT_NAME) picked
                else saf.ensureDir(picked, Naming.ROOT_NAME)
                Layout(
                    tree = tree,
                    root = root,
                    sources = saf.ensureDir(root, Naming.SOURCES),
                    stems = saf.ensureDir(root, Naming.STEMS),
                    backing = saf.ensureDir(root, Naming.BACKING),
                    tabs = saf.ensureDir(root, Naming.TABS),
                )
            } catch (e: Exception) {
                Log.w(TAG, "Arborescence inaccessible", e)
                null
            }
        }
    }

    /** Mémorise le nouveau dossier racine (la permission persistante doit déjà être prise). */
    suspend fun setRoot(uri: Uri) {
        val previous = settings.current().rootTree
        settings.setRoot(uri.toString())
        if (previous != null && previous != uri.toString()) releasePermission(previous)
    }

    private fun releasePermission(uriString: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Libération de permission impossible", e)
        }
    }

    companion object {
        private const val TAG = "Storage"

        fun hasPermission(context: Context, uriString: String?): Boolean {
            if (uriString == null) return false
            val uri = Uri.parse(uriString)
            return context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }
        }

        /** « primary:Documents » → « Stockage interne/Documents/Backing Tracks ». */
        fun prettyPath(uriString: String?): String {
            if (uriString == null) return ""
            return try {
                val id = DocumentsContract.getTreeDocumentId(Uri.parse(uriString))
                val volume = id.substringBefore(':')
                val path = id.substringAfter(':', "").trim('/')
                val volumeLabel = if (volume == "primary") "Stockage interne" else "Stockage externe"
                val parts = buildList {
                    add(volumeLabel)
                    if (path.isNotEmpty()) addAll(path.split('/'))
                    if (path.substringAfterLast('/') != Naming.ROOT_NAME) add(Naming.ROOT_NAME)
                }
                parts.joinToString("/")
            } catch (e: Exception) {
                uriString
            }
        }
    }
}
