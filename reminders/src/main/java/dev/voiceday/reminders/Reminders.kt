package dev.voiceday.reminders

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ReminderPopupHost {
    suspend fun presentReminder(item: ReminderItem): Boolean
    suspend fun dismissReminder(id: String)
}

enum class ReminderDelivery { Precise, Approximate, NotificationsDisabled }

class Reminders private constructor(context: Context) {
    private val database = Room.databaseBuilder(context, ReminderDatabase::class.java, "reminders.db")
        .addMigrations(ADD_REPEAT_END, ADD_VISUAL_CATEGORY).build()
    private val dao = database.reminders()
    private val alerts = ReminderAlerts(context)
    private val popupHost = context as? ReminderPopupHost
    private val changes = Mutex()

    val items = dao.observeItems()
    val pausedRepeats = dao.observePaused()

    suspend fun add(
        title: String,
        dueAt: Long,
        repeatMinutes: Int? = null,
        calendarRequested: Boolean = false,
        repeatUntil: Long? = null,
        visualCategory: String = "general",
    ): ReminderDelivery = changes.withLock {
        require(title.isNotBlank())
        require(repeatMinutes == null || repeatMinutes > 0)
        require(repeatUntil == null || (repeatMinutes != null && repeatUntil > dueAt))
        val rule = ReminderRule(
            UUID.randomUUID().toString(), title.trim(), dueAt, repeatMinutes, calendarRequested,
            repeatUntil = repeatUntil, visualCategory = visualCategory,
        )
        database.withTransaction {
            dao.insertRule(rule)
            addOccurrence(rule.id, dueAt)
        }
        scheduleNext()
        alerts.delivery()
    }

    suspend fun done(id: String, expectedAlertAt: Long? = null) = changes.withLock {
        val item = pendingItem(id, expectedAlertAt) ?: return@withLock
        val now = System.currentTimeMillis()
        database.withTransaction {
            dao.markDone(id, now)
            advanceRepeat(item, now)
        }
        alerts.dismiss(id)
        popupHost?.dismissReminder(id)
        scheduleNext()
    }

    suspend fun snooze(id: String, expectedAlertAt: Long? = null) = changes.withLock {
        val item = pendingItem(id, expectedAlertAt) ?: return@withLock
        val until = System.currentTimeMillis() + 10 * MINUTE
        if (item.repeatUntil != null && until >= item.repeatUntil) return@withLock
        dao.snooze(id, until)
        alerts.dismiss(id)
        popupHost?.dismissReminder(id)
        scheduleNext()
    }

    suspend fun setPaused(ruleId: String, paused: Boolean) = changes.withLock {
        val rule = dao.rule(ruleId) ?: return@withLock
        if (rule.repeatMinutes == null || rule.paused == paused) return@withLock
        val now = System.currentTimeMillis()
        database.withTransaction {
            dao.setPaused(ruleId, paused)
            if (paused) {
                dao.removeUpcoming(ruleId, now)
            } else {
                val lastCompleted = dao.lastCompletedDueAt(ruleId) ?: now
                nextRepeatAfter(rule, maxOf(now, lastCompleted))?.let { addOccurrence(ruleId, it) }
            }
        }
        scheduleNext()
    }

    suspend fun refreshSchedule() = changes.withLock {
        scheduleNext()
    }

    internal suspend fun deliverDue() = changes.withLock {
        val now = System.currentTimeMillis()
        for (item in dao.dueItems(now)) {
            if (item.repeatUntil == null || now < item.repeatUntil) {
                val shown = popupHost?.presentReminder(item) == true
                alerts.show(item, popupShown = shown)
            }
            database.withTransaction {
                dao.markDelivered(item.id, now)
                advanceRepeat(item, now)
            }
        }
        scheduleNext()
    }

    private suspend fun pendingItem(id: String, expectedAlertAt: Long?): ReminderItem? =
        dao.item(id)?.takeIf { it.doneAt == null && (expectedAlertAt == null || it.alertAt == expectedAlertAt) }

    private suspend fun advanceRepeat(item: ReminderItem, now: Long) {
        if (item.paused || item.repeatMinutes == null) return
        val rule = dao.rule(item.ruleId) ?: return
        nextRepeatAfter(rule, maxOf(item.dueAt, now))?.let { addOccurrence(rule.id, it) }
    }

    private suspend fun addOccurrence(ruleId: String, dueAt: Long) {
        val id = "$ruleId-$dueAt"
        dao.insertOccurrence(ReminderOccurrence(id, ruleId, dueAt, dueAt))
    }

    private suspend fun scheduleNext() {
        alerts.schedule(dao.nextAlarm())
    }

    fun announceLateEvent(id: Long, title: String, starts: String): Boolean =
        alerts.showLateEvent(id, title, starts)

    companion object {
        private const val MINUTE = 60_000L
        @Volatile private var instance: Reminders? = null

        fun get(context: Context): Reminders = instance ?: synchronized(this) {
            instance ?: Reminders(context.applicationContext).also { instance = it }
        }

        internal fun nextRepeatAfter(rule: ReminderRule, time: Long): Long? {
            val interval = requireNotNull(rule.repeatMinutes) * MINUTE
            val next = if (time < rule.firstDueAt) rule.firstDueAt
            else rule.firstDueAt + ((time - rule.firstDueAt) / interval + 1) * interval
            return next.takeIf { rule.repeatUntil == null || it < rule.repeatUntil }
        }
    }
}
