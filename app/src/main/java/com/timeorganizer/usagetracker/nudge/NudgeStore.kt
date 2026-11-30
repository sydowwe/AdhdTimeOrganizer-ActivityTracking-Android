package com.timeorganizer.usagetracker.nudge

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update

/**
 * One nudge the phone posted (prompt 29): when, what became of it on screen, and what followed. Kept until the server
 * acknowledged it ([sentAtMs]); sent once [answer] and [settled] are both known ([NudgeRows.ready]).
 *
 * Names: the package in front at the post for drift and the chime, the planner task for the ramp, the heads-up and drift, the
 * budget for a daily limit (decision 29-2). [countedPackages] stays on the phone: the apps the outcome is read over.
 */
@Entity(tableName = "nudge", indices = [Index(value = ["postedMs"])])
data class NudgeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** [NudgeKind]'s name. */
    val kind: String,
    val postedMs: Long,
    /** A post after "5 more minutes" / "In 2 min". */
    val repeat: Boolean = false,
    /** [NudgeAnswer]'s name; `null` while it is on screen. */
    val answer: String? = null,
    val answeredMs: Long? = null,
    /** From when the outcome can be decided ([NudgeOutcome.settlesAtMs]); the ramp's and heads-up's block end. */
    val untilMs: Long,
    /** The outcome is decided — or there is none to decide. */
    val settled: Boolean = false,
    /** [NudgeResult]'s name. */
    val outcome: String? = null,
    val outcomeValue: Int? = null,
    val packageName: String? = null,
    val plannerTaskId: Long? = null,
    val budgetId: Long? = null,
    /** Never sent: the apps a drift, chime or limit outcome is read over, comma-separated. */
    val countedPackages: String? = null,
    /** The ramp's block seen in progress after the post. */
    val startedSeen: Boolean = false,
    val sentAtMs: Long? = null
)

@Dao
interface NudgeDao {

    @Insert
    suspend fun insert(row: NudgeEntity): Long

    @Update
    suspend fun update(row: NudgeEntity)

    /** The latest of [kind], for answering it and for "asked again". */
    @Query("SELECT * FROM nudge WHERE kind = :kind ORDER BY postedMs DESC LIMIT 1")
    suspend fun latest(kind: String): NudgeEntity?

    /** The latest of [kind] still on screen as far as the phone knows. */
    @Query("SELECT * FROM nudge WHERE kind = :kind AND answer IS NULL ORDER BY postedMs DESC LIMIT 1")
    suspend fun open(kind: String): NudgeEntity?

    /** Not yet answered or not yet settled, oldest first. */
    @Query("SELECT * FROM nudge WHERE sentAtMs IS NULL AND (answer IS NULL OR settled = 0) ORDER BY postedMs")
    suspend fun unfinished(): List<NudgeEntity>

    @Query("SELECT * FROM nudge WHERE sentAtMs IS NULL AND answer IS NOT NULL AND settled = 1 ORDER BY postedMs LIMIT :limit")
    suspend fun ready(limit: Int): List<NudgeEntity>

    /** For the diagnostics export. */
    @Query("SELECT COUNT(*) FROM nudge WHERE sentAtMs IS NULL")
    suspend fun unsentCount(): Int

    @Query("UPDATE nudge SET sentAtMs = :sentAtMs WHERE id IN (:ids)")
    suspend fun markSent(ids: List<Long>, sentAtMs: Long)

    @Query("DELETE FROM nudge WHERE (sentAtMs IS NOT NULL AND sentAtMs < :sentBeforeMs) OR postedMs < :postedBeforeMs")
    suspend fun prune(sentBeforeMs: Long, postedBeforeMs: Long)

    @Query("DELETE FROM nudge")
    suspend fun clear()
}

/** Its own database, as the loops': a nudge table can't break the sessions' store. Schema exported to `app/schemas/`. */
@Database(entities = [NudgeEntity::class], version = 1, exportSchema = true)
abstract class NudgeDatabase : RoomDatabase() {

    abstract fun nudgeDao(): NudgeDao

    companion object {
        @Volatile
        private var instance: NudgeDatabase? = null

        fun get(context: Context): NudgeDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, NudgeDatabase::class.java, "nudges.db")
                    .build()
                    .also { instance = it }
            }
    }
}
