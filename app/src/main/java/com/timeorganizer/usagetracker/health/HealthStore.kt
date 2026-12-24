package com.timeorganizer.usagetracker.health

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * A dose tapped here, waiting for the server. Ids and a time, never a name. [writeId] and [atMs] are made at the tap and sent
 * unchanged on every try. [another] is "log another" on purpose (`slotId: null`); otherwise the server picks the slot.
 */
@Entity(tableName = "pending_dose")
data class PendingDoseEntity(
    @PrimaryKey val writeId: String,
    val medicationId: Long,
    val another: Boolean,
    val atMs: Long,
    val source: String
)

/** An energy check-in tapped here, waiting for the server; [writeId] and [atMs] as a dose's. */
@Entity(tableName = "pending_check_in")
data class PendingCheckInEntity(
    @PrimaryKey val writeId: String,
    val energy: Int,
    val mood: Int?,
    val atMs: Long,
    val source: String
)

@Dao
interface HealthQueueDao {

    @Insert
    suspend fun insert(dose: PendingDoseEntity)

    @Insert
    suspend fun insert(checkIn: PendingCheckInEntity)

    /** Oldest first: a second tap must reach the server after the first one, or it is the one that gets the slot. */
    @Query("SELECT * FROM pending_dose ORDER BY atMs, rowid")
    suspend fun doses(): List<PendingDoseEntity>

    @Query("SELECT * FROM pending_check_in ORDER BY atMs, rowid")
    suspend fun checkIns(): List<PendingCheckInEntity>

    @Query("DELETE FROM pending_dose WHERE writeId = :writeId")
    suspend fun deleteDose(writeId: String)

    @Query("DELETE FROM pending_check_in WHERE writeId = :writeId")
    suspend fun deleteCheckIn(writeId: String)

    @Query("DELETE FROM pending_dose")
    suspend fun clearDoses()

    @Query("DELETE FROM pending_check_in")
    suspend fun clearCheckIns()
}

/** Its own database, like `capture.db`: the queue can't break the sessions' store. Schema exported to `app/schemas/`. */
@Database(entities = [PendingDoseEntity::class, PendingCheckInEntity::class], version = 1, exportSchema = true)
abstract class HealthDatabase : RoomDatabase() {

    abstract fun queueDao(): HealthQueueDao

    companion object {
        @Volatile
        private var instance: HealthDatabase? = null

        fun get(context: Context): HealthDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, HealthDatabase::class.java, "health.db")
                    .build()
                    .also { instance = it }
            }
    }
}
