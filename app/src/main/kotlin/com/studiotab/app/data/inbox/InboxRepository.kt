package com.studiotab.app.data.inbox

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.studiotab.app.data.Permissions
import com.studiotab.app.data.library.InboxDao
import com.studiotab.app.data.library.InboxEntity
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.domain.Naming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InboxItem(
    val mediaId: Long,
    val uri: Uri,
    val displayName: String,
    /** Chemin relatif MediaStore, ex. « Download/ ». */
    val folder: String,
    /** Date d'ajout, en secondes. */
    val dateAdded: Long,
    val size: Long,
    val durationMs: Long,
    val artist: String?,
    val title: String?,
    val notified: Boolean,
)

data class FolderChoice(val path: String, val count: Int, val selected: Boolean)

/**
 * « Dossier de récupération » : repère les nouveaux fichiers audio (tous formats) via MediaStore.
 * MediaStore évite la limite d'Android qui interdit de choisir « Téléchargements » avec le sélecteur de dossier.
 */
class InboxRepository(
    private val context: Context,
    private val settings: SettingsRepository,
    private val dao: InboxDao,
) {
    private val collection: Uri get() = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private class Row(
        val id: Long, val name: String, val folder: String, val added: Long,
        val size: Long, val duration: Long, val artist: String?, val title: String?, val mime: String?,
    )

    private fun queryAll(): List<Row> {
        if (!Permissions.hasAudio(context)) return emptyList()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.MIME_TYPE,
        )
        val out = ArrayList<Row>()
        try {
            context.contentResolver.query(
                collection, projection, "${MediaStore.Audio.Media.SIZE} > 0", null, "${MediaStore.Audio.Media.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(8)
                    if (!Naming.isAudio(name, mime)) continue
                    val folder = c.getString(2) ?: ""
                    // On ne se repropose pas ses propres dossiers.
                    if (folder.contains("${Naming.ROOT_NAME}/", ignoreCase = true)) continue
                    out += Row(
                        id = c.getLong(0),
                        name = name,
                        folder = folder,
                        added = c.getLong(3),
                        size = c.getLong(4),
                        duration = if (c.isNull(5)) 0L else c.getLong(5),
                        artist = c.getString(6)?.takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING },
                        title = c.getString(7)?.takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING },
                        mime = mime,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Lecture de MediaStore impossible", e)
        }
        return out
    }

    /** Dossiers contenant de l'audio, les plus récemment alimentés en premier. */
    suspend fun availableFolders(): List<FolderChoice> = withContext(Dispatchers.IO) {
        val selected = settings.current().inboxFolders
        val grouped = queryAll().groupBy { it.folder }.filterKeys { it.isNotEmpty() }
        val fromDevice = grouped.entries
            .sortedByDescending { e -> e.value.maxOf { it.added } }
            .take(80)
            .map { FolderChoice(it.key, it.value.size, it.key in selected) }
        val missing = selected.filter { s -> fromDevice.none { it.path == s } }.map { FolderChoice(it, 0, true) }
        missing + fromDevice
    }

    /** Fichiers à proposer : dans un dossier surveillé, récents, pas déjà importés ni ignorés. */
    suspend fun pending(): List<InboxItem> = withContext(Dispatchers.IO) {
        val s = settings.current()
        if (s.inboxFolders.isEmpty()) return@withContext emptyList()
        val handled = dao.all().associate { it.mediaId to it.status }
        queryAll()
            .filter { row ->
                s.inboxFolders.any { row.folder.startsWith(it) } &&
                    (s.includeOld || row.added >= s.inboxSince) &&
                    (row.duration == 0L || row.duration >= MIN_DURATION_MS) &&
                    handled[row.id].let { it == null || it == InboxEntity.NOTIFIED }
            }
            .map {
                InboxItem(
                    mediaId = it.id,
                    uri = ContentUris.withAppendedId(collection, it.id),
                    displayName = it.name,
                    folder = it.folder,
                    dateAdded = it.added,
                    size = it.size,
                    durationMs = it.duration,
                    artist = it.artist,
                    title = it.title,
                    notified = handled[it.id] == InboxEntity.NOTIFIED,
                )
            }
    }

    suspend fun markImported(id: Long) = dao.upsert(InboxEntity(id, InboxEntity.IMPORTED))
    suspend fun markIgnored(id: Long) = dao.upsert(InboxEntity(id, InboxEntity.IGNORED))
    suspend fun markNotified(ids: List<Long>) = dao.upsertAll(ids.map { InboxEntity(it, InboxEntity.NOTIFIED) })

    private companion object {
        const val TAG = "Inbox"

        /** Ignore les messages vocaux et sonneries. */
        const val MIN_DURATION_MS = 30_000L
    }
}
