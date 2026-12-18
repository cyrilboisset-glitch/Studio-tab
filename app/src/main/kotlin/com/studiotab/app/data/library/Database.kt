package com.studiotab.app.data.library

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Cache de la bibliothèque. Le système de fichiers fait foi : si la base est perdue,
 * elle est reconstruite en relisant « 1 Sources ».
 */
@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val baseName: String,
    val artist: String,
    val title: String,
    val sourceUri: String,
    val sourceName: String,
    val sourceModified: Long,
    val sourceSize: Long,
    val coverPath: String?,
    val hasStems: Boolean,
    val hasTabs: Boolean,
)

@Dao
interface SongDao {
    @Query("SELECT * FROM songs ORDER BY artist COLLATE NOCASE, title COLLATE NOCASE")
    fun observeAll(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs")
    suspend fun all(): List<SongEntity>

    @Query("SELECT * FROM songs WHERE baseName = :baseName")
    suspend fun get(baseName: String): SongEntity?

    @Upsert
    suspend fun upsertAll(songs: List<SongEntity>)

    @Query("DELETE FROM songs WHERE baseName IN (:names)")
    suspend fun deleteAll(names: List<String>)

    @Query("DELETE FROM songs")
    suspend fun clear()
}

/** Fichiers du dossier de récupération déjà traités : on ne les repropose pas. */
@Entity(tableName = "inbox_files")
data class InboxEntity(
    @PrimaryKey val mediaId: Long,
    val status: Int,
) {
    companion object {
        const val NOTIFIED = 0
        const val IMPORTED = 1
        const val IGNORED = 2
    }
}

@Dao
interface InboxDao {
    @Query("SELECT * FROM inbox_files")
    suspend fun all(): List<InboxEntity>

    @Upsert
    suspend fun upsert(entity: InboxEntity)

    @Upsert
    suspend fun upsertAll(entities: List<InboxEntity>)
}

@Database(entities = [SongEntity::class, InboxEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun inboxDao(): InboxDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "studiotab.db")
                // Simple cache : on peut le jeter sans perte.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
