package dev.voiceday.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import android.widget.Toast
import androidx.core.content.IntentCompat
import dev.voiceday.calendar.CalendarCue
import dev.voiceday.calendar.GoogleCalendars
import dev.voiceday.capture.FloatingAlert
import dev.voiceday.capture.FloatingMic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max

internal class CalendarPopups(private val context: Context) {
    private val calendars = GoogleCalendars(context)
    private val prefs = context.getSharedPreferences("calendar-popups", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val handler = Handler(Looper.getMainLooper())
    private val changes = Mutex()
    private val plan = Runnable { scope.launch { update() } }
    private var observing = false
    private var active: String? = null
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = refresh()
    }

    fun refresh() {
        if (!observing && calendars.hasAccess) {
            try {
                context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
                observing = true
            } catch (_: SecurityException) {
                // Calendar permission can change while registering the listener.
            }
        }
        handler.removeCallbacks(plan)
        handler.postDelayed(plan, 180)
    }

    suspend fun update() = changes.withLock {
        if (!FloatingMic.isEnabled(context) || !FloatingMic.popupAlertsEnabled(context)) {
            active?.let { FloatingMic.dismissAlert(context, it) }
            active = null
            schedule(null)
            return@withLock
        }
        val now = System.currentTimeMillis()
        try {
            val cues = calendars.readPopupCues(now)
            val keys = cues.map { it.key }.toSet()
            val saved = prefs.all
            val editor = prefs.edit()
            saved.keys.filter { it !in keys }.forEach { editor.remove(it) }
            if (active !in keys) {
                active?.let { FloatingMic.dismissAlert(context, it) }
                active = null
            }
            val pending = cues.mapNotNull { cue ->
                val due = (saved[cue.key] as? Long) ?: cue.dueAt
                if (due > now - GRACE) cue to due else null
            }.sortedBy { (_, due) -> due }
            val due = pending.takeWhile { (_, at) -> at <= now }
            due.forEach { (cue, _) -> editor.putLong(cue.key, 0) }
            editor.apply()
            // When reminders coincide, leave the rest in the Google Calendar notification drawer.
            due.lastOrNull()?.first?.let(::show)
            schedule(pending.firstOrNull { (_, at) -> at > now }?.second ?: (now + DAY))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("VoiceDayCalendar", "Could not update Calendar pop-up alerts.", error)
            schedule(now + RETRY)
        }
    }

    private fun show(cue: CalendarCue) {
        val event = cue.event
        val now = System.currentTimeMillis()
        val alert = FloatingAlert(
            cue.key, event.title, calendarTime(event.startsAt, now), event.visualCategory,
            primaryLabel = "Open",
            primaryAction = CalendarPopupReceiver.openAction(context, cue),
            snoozeAction = if (event.endsAt > now + SNOOZE) CalendarPopupReceiver.snoozeAction(context, cue) else null,
        )
        if (FloatingMic.presentAlert(context, alert)) active = cue.key
    }

    internal fun snooze(key: String) {
        prefs.edit().putLong(key, System.currentTimeMillis() + SNOOZE).apply()
        refresh()
    }

    private fun schedule(at: Long?) {
        val alarm = PendingIntent.getBroadcast(
            context, 0, Intent(context, CalendarPopupReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            alarms.cancel(alarm)
            return
        }
        val trigger = max(at, System.currentTimeMillis() + 500)
        if (alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExact(AlarmManager.RTC, trigger, alarm)
                return
            } catch (_: SecurityException) {
                // Access can change while scheduling.
            }
        }
        alarms.set(AlarmManager.RTC, trigger, alarm)
    }

    private fun calendarTime(startsAt: Long, now: Long): String {
        val minutes = (startsAt - now + MINUTE - 1) / MINUTE
        return if (minutes > 0) "In $minutes min" else "Starts now"
    }

    private companion object {
        const val MINUTE = 60_000L
        const val GRACE = 90_000L
        const val SNOOZE = 10 * MINUTE
        const val RETRY = 15 * MINUTE
        const val DAY = 24 * 60 * MINUTE
    }
}

class CalendarPopupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val popups = (context.applicationContext as VoiceDayApplication).calendarPopups
        when (intent.action) {
            OPEN -> {
                val target = IntentCompat.getParcelableExtra(intent, EVENT, Intent::class.java) ?: return
                try {
                    context.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context, "Open Google Calendar to view this event.", Toast.LENGTH_SHORT).show()
                }
                return
            }
            SNOOZE -> {
                intent.data?.lastPathSegment?.let(popups::snooze)
                return
            }
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                popups.update()
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        private const val OPEN = "dev.voiceday.calendar.OPEN_POPUP_EVENT"
        private const val SNOOZE = "dev.voiceday.calendar.SNOOZE_POPUP"
        private const val EVENT = "event_intent"

        fun openAction(context: Context, cue: CalendarCue) = pendingAction(context, cue, OPEN,
            GoogleCalendars.viewMeetingIntent(cue.event))

        fun snoozeAction(context: Context, cue: CalendarCue) = pendingAction(context, cue, SNOOZE)

        private fun pendingAction(context: Context, cue: CalendarCue, action: String, event: Intent? = null): PendingIntent {
            val intent = Intent(context, CalendarPopupReceiver::class.java).setAction(action)
                .setData(Uri.Builder().scheme("voiceday").authority("calendar-popup").appendPath(cue.key).build())
            if (event != null) intent.putExtra(EVENT, event)
            return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
