package dev.voiceday.calendar

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import android.provider.Settings
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class GoogleCalendar(val id: Long, val name: String, val account: String)

data class CalendarMeeting(
    val id: Long,
    val title: String,
    val startsAt: Long,
    val endsAt: Long,
    val allDay: Boolean,
    val location: String?,
    val recurring: Boolean = false,
    val managedAlerts: Boolean = false,
    val visualCategory: String = "meeting",
)

data class CalendarCue(val event: CalendarMeeting, val dueAt: Long) {
    val key: String get() = "calendar:${event.id}:${event.startsAt}:$dueAt"
}

data class SavedCalendarEvent(
    val id: Long,
    val calendar: GoogleCalendar,
    val alertMinutes: List<Int>,
)

data class CalendarUpdate(val meeting: CalendarMeeting, val newStart: Long?)
data class AppliedCalendarUpdate(val update: CalendarUpdate, val alertMinutes: List<Int>?)

data class CalendarSelection(
    val hasAccess: Boolean = false,
    val calendars: List<GoogleCalendar> = emptyList(),
    val selected: GoogleCalendar? = null,
    val meetings: List<CalendarMeeting> = emptyList(),
    val unavailable: Boolean = false,
)

class GoogleCalendars(context: Context) {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver
    private val preferences = this.context.getSharedPreferences("google-calendar", Context.MODE_PRIVATE)

    val hasAccess: Boolean
        get() = PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    suspend fun readSelection(): CalendarSelection = readSelection { calendar ->
        meetings(calendar, LocalDate.now(), days = 7)
    }

    suspend fun readForEdits(days: Set<LocalDate>, searchUpcoming: Boolean): CalendarSelection = readSelection { calendar ->
        val upcoming = if (searchUpcoming) meetings(calendar, LocalDate.now(), days = 90) else emptyList()
        (upcoming + days.flatMap { day -> meetings(calendar, day, days = 1) })
            .distinctBy { it.id to it.startsAt }
    }

    private suspend fun readSelection(loadMeetings: (GoogleCalendar) -> List<CalendarMeeting>): CalendarSelection =
        withContext(Dispatchers.IO) {
            if (!hasAccess) return@withContext CalendarSelection()
            try {
                val calendars = available()
                val selected = selected(calendars)
                CalendarSelection(
                    hasAccess = true,
                    calendars = calendars,
                    selected = selected,
                    meetings = selected?.let(loadMeetings).orEmpty(),
                )
            } catch (_: SecurityException) {
                CalendarSelection(hasAccess = hasAccess, unavailable = true)
            } catch (_: IllegalArgumentException) {
                CalendarSelection(hasAccess = true, unavailable = true)
            }
        }

    suspend fun readPopupCues(now: Long): List<CalendarCue> = withContext(Dispatchers.IO) {
        if (!hasAccess) return@withContext emptyList()
        val calendar = selected(available()) ?: return@withContext emptyList()
        val upcoming = meetings(calendar, LocalDate.now().minusDays(1), days = 9)
            .filter { !it.allDay && it.endsAt > now }
        val offsets = alertOffsets(upcoming.map { it.id }.distinct())
        upcoming.flatMap { event ->
            offsets[event.id].orEmpty().map { minutes -> CalendarCue(event, event.startsAt - minutes * MINUTE) }
        }.distinctBy { it.key }.sortedBy { it.dueAt }
    }

    private fun alertOffsets(eventIds: List<Long>): Map<Long, List<Int>> {
        val offsets = mutableMapOf<Long, MutableList<Int>>()
        for (ids in eventIds.chunked(250)) {
            val placeholders = ids.joinToString(",") { "?" }
            resolver.query(
                Reminders.CONTENT_URI,
                arrayOf(Reminders.EVENT_ID, Reminders.MINUTES, Reminders.METHOD),
                "${Reminders.EVENT_ID} IN ($placeholders)",
                ids.map(Long::toString).toTypedArray(),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val method = cursor.getInt(2)
                    if (method == Reminders.METHOD_ALERT || method == Reminders.METHOD_DEFAULT) {
                        val minutes = cursor.getInt(1)
                        offsets.getOrPut(cursor.getLong(0)) { mutableListOf() }.add(
                            if (minutes == Reminders.MINUTES_DEFAULT) 10 else minutes.coerceAtLeast(0),
                        )
                    }
                }
            }
        }
        return offsets
    }

    suspend fun select(id: Long): Boolean = withContext(Dispatchers.IO) {
        val option = if (hasAccess) available().firstOrNull { it.id == id } else null
        if (option == null) return@withContext false
        preferences.edit().putLong(KEY_ID, option.id).putString(KEY_ACCOUNT, option.account).apply()
        true
    }

    fun clearSelection() {
        preferences.edit().remove(KEY_ID).remove(KEY_ACCOUNT).apply()
    }

    suspend fun addMeeting(title: String, startsAt: Long, endsAt: Long, visualCategory: String): SavedCalendarEvent? =
        addEvent(title, startsAt, endsAt, reminder = false, visualCategory = visualCategory)

    suspend fun addDatedReminder(title: String, startsAt: Long): GoogleCalendar? =
        addEvent(title, startsAt, startsAt + MINUTE, reminder = true)?.calendar

    suspend fun addDailyEntry(
        title: String, startsAt: Long, reminder: Boolean, visualCategory: String,
    ): SavedCalendarEvent? = addEvent(
        title, startsAt, startsAt + (if (reminder) 1 else 30) * MINUTE, reminder,
        daily = true, visualCategory = visualCategory,
    )

    private suspend fun addEvent(
        title: String,
        startsAt: Long,
        endsAt: Long,
        reminder: Boolean,
        daily: Boolean = false,
        visualCategory: String? = null,
    ): SavedCalendarEvent? = withContext(Dispatchers.IO) {
        if (!hasAccess) return@withContext null
        val calendar = selected(available()) ?: return@withContext null
        val offsets = when {
            daily && reminder -> listOf(0)
            reminder -> emptyList()
            daily -> ADVANCE_ALERTS
            else -> futureAdvanceAlerts(startsAt, System.currentTimeMillis())
        }
        val data = ContentValues().apply {
            put(Events.CALENDAR_ID, calendar.id)
            put(Events.TITLE, title)
            put(Events.DTSTART, startsAt)
            if (daily) {
                put(Events.DURATION, "PT${(endsAt - startsAt) / MINUTE}M")
                put(Events.RRULE, "FREQ=DAILY")
            } else put(Events.DTEND, endsAt)
            put(Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
            put(Events.HAS_ALARM, if (offsets.isEmpty()) 0 else 1)
            if (reminder) put(Events.AVAILABILITY, Events.AVAILABILITY_FREE)
            put(Events.CUSTOM_APP_PACKAGE, context.packageName)
            val marker = when {
                daily && reminder -> DAILY_REMINDER
                daily -> DAILY_MEETING
                reminder -> REMINDER_LINK
                else -> MANAGED_MEETING
            }
            put(Events.CUSTOM_APP_URI, if (visualCategory == null) marker else
                Uri.parse(marker).buildUpon().appendQueryParameter("art", visualCategory).toString())
        }
        val writes = arrayListOf(ContentProviderOperation.newInsert(Events.CONTENT_URI).withValues(data).build())
        offsets.forEach { minutes ->
            writes.add(addAlert(minutes).withValueBackReference(Reminders.EVENT_ID, 0).build())
        }
        val uri = resolver.applyBatch(CalendarContract.AUTHORITY, writes).firstOrNull()?.uri
            ?: return@withContext null
        SavedCalendarEvent(ContentUris.parseId(uri), calendar, offsets)
    }

    suspend fun applyUpdates(calendar: GoogleCalendar, updates: List<CalendarUpdate>): List<AppliedCalendarUpdate> =
        withContext(Dispatchers.IO) {
            check(hasAccess && selected(available()) == calendar) { "Choose the calendar again." }
            val now = System.currentTimeMillis()
            require(updates.isNotEmpty() && updates.map { it.meeting.id }.distinct().size == updates.size)
            val writes = arrayListOf<ContentProviderOperation>()
            val outcomes = updates.map { update ->
                val event = update.meeting
                require(!event.allDay && !event.recurring)
                val args = arrayOf(
                    event.id.toString(), calendar.id.toString(), event.title,
                    event.startsAt.toString(), event.endsAt.toString(),
                )
                val start = update.newStart
                if (start == null) {
                    writes.add(
                        ContentProviderOperation.newDelete(Events.CONTENT_URI)
                            .withSelection(UNCHANGED_EVENT, args).withExpectedCount(1).build(),
                    )
                    AppliedCalendarUpdate(update, null)
                } else {
                    require(start > now && event.endsAt > event.startsAt)
                    val writer = ContentProviderOperation.newUpdate(Events.CONTENT_URI)
                        .withSelection(UNCHANGED_EVENT, args).withExpectedCount(1)
                        .withValue(Events.DTSTART, start)
                        .withValue(Events.DTEND, start + event.endsAt - event.startsAt)
                    val offsets = if (event.managedAlerts) futureAdvanceAlerts(start, now) else null
                    if (offsets != null) writer.withValue(Events.HAS_ALARM, if (offsets.isEmpty()) 0 else 1)
                    writes.add(writer.build())
                    if (offsets != null) {
                        writes.add(
                            ContentProviderOperation.newDelete(Reminders.CONTENT_URI)
                                .withSelection("${Reminders.EVENT_ID} = ?", arrayOf(event.id.toString())).build(),
                        )
                        offsets.forEach { minutes ->
                            writes.add(addAlert(minutes).withValue(Reminders.EVENT_ID, event.id).build())
                        }
                    }
                    AppliedCalendarUpdate(update, offsets)
                }
            }
            resolver.applyBatch(CalendarContract.AUTHORITY, writes)
            outcomes
        }

    private fun addAlert(minutes: Int) = ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
        .withValue(Reminders.MINUTES, minutes)
        .withValue(Reminders.METHOD, Reminders.METHOD_ALERT)

    private fun selected(options: List<GoogleCalendar>): GoogleCalendar? {
        val id = preferences.getLong(KEY_ID, -1)
        val account = preferences.getString(KEY_ACCOUNT, null)
        return options.firstOrNull { it.id == id && it.account == account }
    }

    private fun available(): List<GoogleCalendar> {
        val projection = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME)
        return resolver.query(
            Calendars.CONTENT_URI,
            projection,
            "${Calendars.ACCOUNT_TYPE} = ? AND ${Calendars.SYNC_EVENTS} = 1 AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
            arrayOf(GOOGLE_ACCOUNT, Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            Calendars.CALENDAR_DISPLAY_NAME,
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val account = cursor.getString(2) ?: continue
                    add(GoogleCalendar(cursor.getLong(0), cursor.getString(1) ?: account, account))
                }
            }
        }.orEmpty()
    }

    private fun meetings(calendar: GoogleCalendar, day: LocalDate, days: Long): List<CalendarMeeting> {
        val zone = ZoneId.systemDefault()
        val uri = Instances.CONTENT_URI.buildUpon().apply {
            ContentUris.appendId(this, day.atStartOfDay(zone).toInstant().toEpochMilli())
            ContentUris.appendId(this, day.plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli())
        }.build()
        val columns = arrayOf(
            Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END,
            Instances.ALL_DAY, Instances.EVENT_LOCATION, Events.CUSTOM_APP_URI,
            Events.RRULE, Events.RDATE, Events.ORIGINAL_ID, Events.ORIGINAL_SYNC_ID,
        )
        return resolver.query(
            uri,
            columns,
            "${Instances.CALENDAR_ID} = ? AND (${Events.DELETED} IS NULL OR ${Events.DELETED} = 0)",
            arrayOf(calendar.id.toString()),
            Instances.BEGIN,
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val customUri = cursor.getString(6)
                    val marker = customUri?.substringBefore('?')
                    if (marker == REMINDER_LINK) continue
                    val art = when (marker) {
                        MANAGED_MEETING, DAILY_MEETING, DAILY_REMINDER ->
                            customUri?.let { Uri.parse(it).getQueryParameter("art") }
                        else -> null
                    }
                    add(
                        CalendarMeeting(
                            id = cursor.getLong(0),
                            title = cursor.getString(1).orEmpty().ifBlank { "Calendar event" },
                            startsAt = cursor.getLong(2),
                            endsAt = cursor.getLong(3),
                            allDay = cursor.getInt(4) == 1,
                            location = cursor.getString(5),
                            recurring = (7..10).any { !cursor.getString(it).isNullOrEmpty() },
                            managedAlerts = marker == MANAGED_MEETING,
                            visualCategory = art ?: if (marker == DAILY_REMINDER) "general" else "meeting",
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        private const val GOOGLE_ACCOUNT = "com.google"
        private const val REMINDER_LINK = "voiceday://linked-reminder"
        private const val MANAGED_MEETING = "voiceday://meeting"
        private const val DAILY_REMINDER = "voiceday://daily-reminder"
        private const val DAILY_MEETING = "voiceday://daily-meeting"
        private const val KEY_ID = "selected-id"
        private const val KEY_ACCOUNT = "selected-account"
        private const val UNCHANGED_EVENT =
            "${Events._ID} = ? AND ${Events.CALENDAR_ID} = ? AND ${Events.TITLE} = ? AND " +
                "${Events.DTSTART} = ? AND ${Events.DTEND} = ? AND ${Events.ALL_DAY} = 0 AND " +
                "COALESCE(${Events.DELETED}, 0) = 0 AND COALESCE(${Events.RRULE}, '') = '' AND " +
                "COALESCE(${Events.RDATE}, '') = '' AND ${Events.ORIGINAL_ID} IS NULL AND " +
                "COALESCE(${Events.ORIGINAL_SYNC_ID}, '') = ''"

        fun addGoogleAccountIntent() = Intent(Settings.ACTION_ADD_ACCOUNT)
            .putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf(GOOGLE_ACCOUNT))

        fun viewMeetingIntent(meeting: CalendarMeeting) = Intent(
            Intent.ACTION_VIEW,
            ContentUris.withAppendedId(Events.CONTENT_URI, meeting.id),
        ).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, meeting.startsAt)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, meeting.endsAt)
    }
}

private const val MINUTE = 60_000L
private val ADVANCE_ALERTS = listOf(30, 10)

internal fun futureAdvanceAlerts(startsAt: Long, now: Long): List<Int> =
    ADVANCE_ALERTS.filter { startsAt - it * MINUTE > now }
