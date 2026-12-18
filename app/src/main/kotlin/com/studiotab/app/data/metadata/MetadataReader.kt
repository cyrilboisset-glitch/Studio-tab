package com.studiotab.app.data.metadata

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class TrackInfo(
    val artist: String? = null,
    val title: String? = null,
    val cover: ByteArray? = null,
    val durationMs: Long? = null,
)

/** Lit les tags (ID3, Vorbis, MP4…) de n'importe quel format audio via MediaMetadataRetriever. */
class MetadataReader(private val context: Context) {

    fun read(uri: Uri): TrackInfo {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            TrackInfo(
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()?.takeIf { it.isNotEmpty() },
                title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() },
                cover = mmr.embeddedPicture,
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(),
            )
        } catch (e: Exception) {
            Log.w(TAG, "Tags illisibles pour $uri", e)
            TrackInfo()
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }
    }

    private companion object {
        const val TAG = "Metadata"
    }
}

/** Stocke les pochettes (réduites) dans le stockage privé de l'appli. */
class CoverStore(context: Context) {
    private val dir = File(context.filesDir, "covers").apply { mkdirs() }

    /** Enregistre la pochette et retourne son chemin, ou null si l'image est illisible. */
    fun save(key: String, bytes: ByteArray): String? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= MAX_SIZE) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val file = File(dir, hash(key) + ".jpg")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            file.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun delete(path: String?) {
        if (path != null) File(path).delete()
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(20)

    private companion object {
        const val MAX_SIZE = 600
    }
}
