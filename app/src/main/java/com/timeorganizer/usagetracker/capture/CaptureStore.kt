package com.timeorganizer.usagetracker.capture

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * A thought waiting for the server. The text is the user's own words: kept only until the server has it, and never
 * logged (*Privacy and logging*).
 */
@Entity(tableName = "pending_capture")
data class PendingCaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val url: String?,
    val createdMs: Long,
    /** The server refused this body (400 / 413 / 422) at its last try; it is still kept and tried again. */
    val refused: Boolean = false
)

@Dao
interface PendingCaptureDao {

    @Insert
    suspend fun insert(capture: PendingCaptureEntity): Long

    /** Oldest first: captures reach the list in the order they were made. */
    @Query("SELECT * FROM pending_capture ORDER BY createdMs, id")
    suspend fun all(): List<PendingCaptureEntity>

    @Query("DELETE FROM pending_capture WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE pending_capture SET refused = :refused WHERE id = :id")
    suspend fun markRefused(id: Long, refused: Boolean)

    @Query("SELECT COUNT(*) FROM pending_capture")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM pending_capture WHERE refused")
    suspend fun refusedCount(): Int

    @Query("DELETE FROM pending_capture")
    suspend fun clear()
}

/**
 * "Where I stopped" on a block (prompt 33), waiting for the server. The text is the user's own words: kept only until the
 * server has it, never logged. A refused one (400, or the block gone) is kept and never sent again.
 */
@Entity(tableName = "pending_stop_note")
data class PendingStopNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plannerTaskId: Long,
    val text: String,
    val createdMs: Long,
    val refused: Boolean = false
)

@Dao
interface PendingStopNoteDao {

    @Insert
    suspend fun insert(note: PendingStopNoteEntity): Long

    /** Oldest first, refused ones left out: a later note for the same block replaces the earlier one on the server. */
    @Query("SELECT * FROM pending_stop_note WHERE NOT refused ORDER BY createdMs, id")
    suspend fun unsent(): List<PendingStopNoteEntity>

    @Query("DELETE FROM pending_stop_note WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE pending_stop_note SET refused = 1 WHERE id = :id")
    suspend fun markRefused(id: Long)

    @Query("DELETE FROM pending_stop_note")
    suspend fun clear()
}

/**
 * Its own database, like `loops.db`: a capture table can't break the sessions' store, and needs no migration of
 * `outbox.db`. Version 2 since prompt 33 (the stop notes' table), schema exported to `app/schemas/`.
 */
@Database(entities = [PendingCaptureEntity::class, PendingStopNoteEntity::class], version = 2, exportSchema = true)
abstract class CaptureDatabase : RoomDatabase() {

    abstract fun captureDao(): PendingCaptureDao

    abstract fun stopNoteDao(): PendingStopNoteDao

    companion object {
        @Volatile
        private var instance: CaptureDatabase? = null

        /** Prompt 33: the stop notes' queue, beside the captures'. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_stop_note` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`plannerTaskId` INTEGER NOT NULL, `text` TEXT NOT NULL, `createdMs` INTEGER NOT NULL, " +
                        "`refused` INTEGER NOT NULL)"
                )
            }
        }

        fun get(context: Context): CaptureDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, CaptureDatabase::class.java, "capture.db")
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
