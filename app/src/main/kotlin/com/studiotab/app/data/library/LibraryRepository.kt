package com.studiotab.app.data.library

import android.content.Context
import android.util.Log
import android.webkit.MimeTypeMap
import com.studiotab.app.data.importing.ImportCandidate
import com.studiotab.app.data.metadata.CoverStore
import com.studiotab.app.data.metadata.MetadataReader
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.SafEntry
import com.studiotab.app.data.storage.SafFolder
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.AlreadyExistsException
import com.studiotab.app.domain.ConflictMode
import com.studiotab.app.domain.Naming
import com.studiotab.app.domain.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Bibliothèque : scan de « 1 Sources », import de fichiers, renommage.
 * Toutes les opérations qui touchent aux dossiers passent par le même verrou.
 */
class LibraryRepository(
    private val context: Context,
    private val storage: StorageRepository,
    private val saf: Saf,
    private val dao: SongDao,
    private val metadata: MetadataReader,
    private val covers: CoverStore,
    private val settings: SettingsRepository,
) {
    private val mutex = Mutex()

    fun observeSongs(): Flow<List<Song>> = dao.observeAll().map { list ->
        list.map {
            Song(
                baseName = it.baseName,
                artist = it.artist,
                title = it.title,
                sourceName = it.sourceName,
                coverPath = it.coverPath,
                hasStems = it.hasStems,
                hasTabs = it.hasTabs,
            )
        }
    }

    /** Vide le cache (changement de dossier racine). */
    suspend fun reset() = withContext(Dispatchers.IO) {
        mutex.withLock {
            dao.all().forEach { covers.delete(it.coverPath) }
            dao.clear()
        }
    }

    /**
     * Relit « 1 Sources » et met à jour le cache.
     * @return les chansons apparues depuis le dernier scan (vide pour le tout premier scan d'un dossier).
     */
    suspend fun scan(): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                scanLocked()
            } catch (e: Exception) {
                // Échec de lecture : on ne touche surtout pas au cache.
                Log.w(TAG, "Scan interrompu", e)
                emptyList()
            }
        }
    }

    private suspend fun scanLocked(): List<String> {
        val layout = storage.layout() ?: return emptyList()
        val sources = saf.list(layout.sources).filter { !it.isDir && Naming.isAudio(it.name, it.mime) }
        val stemDirs = saf.list(layout.stems).filter { it.isDir }.associateBy { it.name }
        val tabDirs = saf.list(layout.tabs).filter { it.isDir }.associateBy { it.name }
        val existing = dao.all().associateBy { it.baseName }

        val keep = HashSet<String>()
        val seenLower = HashSet<String>()
        val toUpsert = ArrayList<SongEntity>()
        val added = ArrayList<String>()

        for (src in sources) {
            val base = Naming.stem(src.name)
            if (!seenLower.add(base.lowercase())) continue // deux fichiers de même nom (mp3 + flac)
            keep += base
            val prev = existing[base]
            val hasStems = stemDirs[base]?.let { stemsComplete(it) } ?: false
            val hasTabs = tabDirs[base]?.let { tabsPresent(it) } ?: false
            val unchanged = prev != null &&
                prev.sourceName == src.name &&
                prev.sourceModified == src.modified &&
                prev.sourceSize == src.size
            val entity = if (unchanged) {
                prev.copy(sourceUri = src.uri.toString(), hasStems = hasStems, hasTabs = hasTabs)
            } else {
                buildEntity(src, base, prev, hasStems, hasTabs)
            }
            if (entity != prev) toUpsert += entity
            if (prev == null) added += base
        }

        val gone = existing.keys.filter { it !in keep }
        if (gone.isNotEmpty()) {
            gone.forEach { covers.delete(existing[it]?.coverPath) }
            dao.deleteAll(gone)
        }
        if (toUpsert.isNotEmpty()) dao.upsertAll(toUpsert)

        val first = !settings.current().initialScanDone
        if (first) settings.setInitialScanDone()
        return if (first) emptyList() else added
    }

    private fun buildEntity(src: SafEntry, base: String, prev: SongEntity?, hasStems: Boolean, hasTabs: Boolean): SongEntity {
        val info = metadata.read(src.uri)
        val names = Naming.resolve(base, info.artist, info.title, tagsFirst = false)
        var coverPath = prev?.coverPath
        if (info.cover != null) {
            coverPath = covers.save(base, info.cover) ?: coverPath
        }
        return SongEntity(
            baseName = base,
            artist = names.artist,
            title = names.title,
            sourceUri = src.uri.toString(),
            sourceName = src.name,
            sourceModified = src.modified,
            sourceSize = src.size,
            coverPath = coverPath,
            hasStems = hasStems,
            hasTabs = hasTabs,
        )
    }

    private fun stemsComplete(dir: SafEntry): Boolean {
        val present = try {
            saf.list(dir.asFolder).map { Naming.stem(it.name).lowercase() }.toSet()
        } catch (e: Exception) {
            return false
        }
        return Naming.STEM_NAMES.all { it in present }
    }

    private fun tabsPresent(dir: SafEntry): Boolean = try {
        saf.list(dir.asFolder).any { Naming.extension(it.name) in Naming.TAB_EXTENSIONS }
    } catch (e: Exception) {
        false
    }

    /** Copie le fichier dans « 1 Sources » sous le nom « Artiste - Titre.ext ». Retourne le nom de base. */
    suspend fun import(candidate: ImportCandidate, artist: String, title: String, mode: ConflictMode): String =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val layout = storage.layout() ?: error("Le dossier « Backing Tracks » n'est pas accessible.")
                var base = Naming.baseName(artist, title)
                val existing = saf.list(layout.sources).filter { !it.isDir && Naming.isAudio(it.name, it.mime) }
                val clashes = existing.filter { Naming.stem(it.name).equals(base, ignoreCase = true) }
                if (clashes.isNotEmpty()) {
                    when (mode) {
                        ConflictMode.SKIP -> throw AlreadyExistsException(base)
                        ConflictMode.REPLACE -> clashes.forEach { saf.delete(it.uri) }
                        ConflictMode.KEEP_BOTH ->
                            base = Naming.uniqueBase(base, existing.map { Naming.stem(it.name).lowercase() }.toSet())
                    }
                }
                val ext = candidate.ext.ifEmpty { "mp3" }
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                val dest = saf.createFile(layout.sources, "$base.$ext", mime)
                try {
                    val input = context.contentResolver.openInputStream(candidate.uri)
                        ?: error("Fichier source illisible.")
                    val output = context.contentResolver.openOutputStream(dest, "wt")
                        ?: error("Fichier de destination inaccessible.")
                    input.use { i -> output.use { o -> i.copyTo(o, 256 * 1024) } }
                } catch (e: Exception) {
                    saf.delete(dest)
                    throw e
                }
                base
            }
        }

    /** Renomme la source, ses dossiers de pistes/tablatures et ses backing tracks. Retourne le nouveau nom de base. */
    suspend fun rename(oldBase: String, artist: String, title: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val layout = storage.layout() ?: error("Le dossier « Backing Tracks » n'est pas accessible.")
            val newBase = Naming.baseName(artist, title)
            if (newBase == oldBase) return@withLock oldBase
            val sources = saf.list(layout.sources).filter { !it.isDir && Naming.isAudio(it.name, it.mime) }
            val src = sources.firstOrNull { Naming.stem(it.name) == oldBase } ?: error("Fichier source introuvable.")
            if (!newBase.equals(oldBase, ignoreCase = true) &&
                sources.any { Naming.stem(it.name).equals(newBase, ignoreCase = true) }
            ) throw AlreadyExistsException(newBase)

            val ext = Naming.extension(src.name)
            saf.rename(src.uri, if (ext.isEmpty()) newBase else "$newBase.$ext")
                ?: error("Android a refusé de renommer ce fichier.")
            renameChild(layout.stems, oldBase, newBase)
            renameChild(layout.tabs, oldBase, newBase)
            // « Ancien - sans basse.mp3 » → « Nouveau - sans basse.mp3 »
            saf.list(layout.backing).filter { it.name.startsWith("$oldBase - ") }.forEach {
                saf.rename(it.uri, newBase + it.name.removePrefix(oldBase))
            }
            newBase
        }
    }

    private fun renameChild(parent: SafFolder, old: String, new: String) {
        saf.findChild(parent, old)?.let { saf.rename(it.uri, new) }
    }

    private companion object {
        const val TAG = "Library"
    }
}
