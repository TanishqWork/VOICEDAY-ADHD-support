package dev.voiceday.reminders

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "reminder_rule")
data class ReminderRule(
    @PrimaryKey val id: String,
    val title: String,
    val firstDueAt: Long,
    val repeatMinutes: Int?,
    val calendarRequested: Boolean,
    val paused: Boolean = false,
    val repeatUntil: Long? = null,
    @ColumnInfo(defaultValue = "'general'") val visualCategory: String = "general",
)

@Entity(
    tableName = "reminder_occurrence",
    foreignKeys = [
        ForeignKey(
            entity = ReminderRule::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["ruleId", "dueAt"], unique = true)],
)
internal data class ReminderOccurrence(
    @PrimaryKey val id: String,
    val ruleId: String,
    val dueAt: Long,
    val alertAt: Long,
    val deliveredAt: Long? = null,
    val doneAt: Long? = null,
)

data class ReminderItem(
    val id: String,
    val ruleId: String,
    val title: String,
    val dueAt: Long,
    val alertAt: Long,
    val doneAt: Long?,
    val repeatMinutes: Int?,
    val calendarRequested: Boolean,
    val paused: Boolean,
    val repeatUntil: Long? = null,
    val visualCategory: String = "general",
)

private const val ITEMS =
    "SELECT o.id, o.ruleId, r.title, o.dueAt, o.alertAt, o.doneAt, " +
        "r.repeatMinutes, r.calendarRequested, r.paused, r.repeatUntil, r.visualCategory " +
        "FROM reminder_occurrence o JOIN reminder_rule r ON o.ruleId = r.id"

@Dao
internal interface ReminderDao {
    @Insert
    suspend fun insertRule(rule: ReminderRule)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOccurrence(occurrence: ReminderOccurrence)

    @Query("$ITEMS ORDER BY o.alertAt")
    fun observeItems(): Flow<List<ReminderItem>>

    @Query("SELECT * FROM reminder_rule WHERE paused = 1 ORDER BY title")
    fun observePaused(): Flow<List<ReminderRule>>

    @Query("SELECT * FROM reminder_rule WHERE id = :id")
    suspend fun rule(id: String): ReminderRule?

    @Query("$ITEMS WHERE o.id = :id")
    suspend fun item(id: String): ReminderItem?

    @Query("$ITEMS WHERE o.doneAt IS NULL AND o.deliveredAt IS NULL AND o.alertAt <= :now ORDER BY o.alertAt")
    suspend fun dueItems(now: Long): List<ReminderItem>

    @Query("SELECT MIN(alertAt) FROM reminder_occurrence WHERE doneAt IS NULL AND deliveredAt IS NULL")
    suspend fun nextAlarm(): Long?

    @Query("SELECT MAX(dueAt) FROM reminder_occurrence WHERE ruleId = :ruleId AND doneAt IS NOT NULL")
    suspend fun lastCompletedDueAt(ruleId: String): Long?

    @Query("UPDATE reminder_occurrence SET deliveredAt = :now WHERE id = :id")
    suspend fun markDelivered(id: String, now: Long)

    @Query("UPDATE reminder_occurrence SET doneAt = :now WHERE id = :id AND doneAt IS NULL")
    suspend fun markDone(id: String, now: Long)

    @Query("UPDATE reminder_occurrence SET alertAt = :until, deliveredAt = NULL WHERE id = :id AND doneAt IS NULL")
    suspend fun snooze(id: String, until: Long)

    @Query("UPDATE reminder_rule SET paused = :paused WHERE id = :id")
    suspend fun setPaused(id: String, paused: Boolean)

    @Query(
        "DELETE FROM reminder_occurrence WHERE ruleId = :ruleId AND dueAt > :now " +
            "AND deliveredAt IS NULL AND doneAt IS NULL",
    )
    suspend fun removeUpcoming(ruleId: String, now: Long)
}

internal val ADD_REPEAT_END = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE reminder_rule ADD COLUMN repeatUntil INTEGER")
    }
}

internal val ADD_VISUAL_CATEGORY = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE reminder_rule ADD COLUMN visualCategory TEXT NOT NULL DEFAULT 'general'")
    }
}

@Database(entities = [ReminderRule::class, ReminderOccurrence::class], version = 3)
internal abstract class ReminderDatabase : RoomDatabase() {
    abstract fun reminders(): ReminderDao
}
