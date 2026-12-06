package dev.voiceday.reminders

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

internal class ReminderAlerts(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = NotificationManagerCompat.from(context)

    fun delivery(): ReminderDelivery = when {
        !notifications.areNotificationsEnabled() -> ReminderDelivery.NotificationsDisabled
        context.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE ->
            ReminderDelivery.NotificationsDisabled
        alarms.canScheduleExactAlarms() -> ReminderDelivery.Precise
        else -> ReminderDelivery.Approximate
    }

    fun schedule(dueAt: Long?) {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ALARM)
        val alarm = PendingIntent.getBroadcast(context, 0, intent, PENDING_FLAGS)
        if (dueAt == null) {
            alarms.cancel(alarm)
            return
        }
        val trigger = maxOf(dueAt, System.currentTimeMillis() + 500)
        if (alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, alarm)
                return
            } catch (_: SecurityException) {
                // Access can change while an alarm is being scheduled.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, alarm)
    }

    @SuppressLint("MissingPermission")
    fun show(item: ReminderItem, popupShown: Boolean) {
        if (delivery() == ReminderDelivery.NotificationsDisabled) return
        ensureChannel()
        val channel = if (popupShown) ensurePopupChannel() else CHANNEL
        val publicNotification = notification("A reminder is due", item, channel).build()
        val reminder = notification(item.title, item, channel)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .build()
        try {
            notifications.notify(item.id, NOTIFICATION_ID, reminder)
        } catch (_: SecurityException) {
            // The occurrence remains pending if notification access was revoked.
        }
    }

    @SuppressLint("MissingPermission")
    fun showLateEvent(id: Long, title: String, starts: String): Boolean {
        if (delivery() == ReminderDelivery.NotificationsDisabled) return false
        ensureChannel()
        val alert = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder_notification)
            .setContentTitle(title)
            .setContentText("Starts $starts")
            .setContentIntent(openApp())
            .setCategory(Notification.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        return try {
            notifications.notify("calendar-$id", NOTIFICATION_ID, alert)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun dismiss(id: String) = notifications.cancel(id, NOTIFICATION_ID)

    private fun openApp() = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.let { PendingIntent.getActivity(context, 0, it, PENDING_FLAGS) }

    private fun ensureChannel() {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val channel = NotificationChannel(CHANNEL, "VoiceDay reminders", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(DaybreakSound.uri(context), attributes)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun ensurePopupChannel(): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        val original = manager.getNotificationChannel(CHANNEL)
        val channel = NotificationChannel(POPUP_CHANNEL, "VoiceDay pop-up reminders", NotificationManager.IMPORTANCE_DEFAULT)
        channel.setSound(original.sound, original.audioAttributes)
        channel.enableVibration(original.shouldVibrate())
        manager.createNotificationChannel(channel)
        return POPUP_CHANNEL
    }

    private fun notification(title: String, item: ReminderItem, channel: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_reminder_notification)
            .setContentTitle(title)
            .setContentText("VoiceDay reminder")
            .setContentIntent(openApp())
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setWhen(item.alertAt)
            .addAction(0, "Done", action(item, ReminderReceiver.DONE))
            .apply {
                if (item.repeatUntil == null || System.currentTimeMillis() + 600_000L < item.repeatUntil) {
                    addAction(0, "Snooze 10m", action(item, ReminderReceiver.SNOOZE))
                }
            }

    private fun action(item: ReminderItem, action: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(action)
            .setData(Uri.Builder().scheme("voiceday").authority("reminder").appendPath(item.id).build())
            .putExtra(ReminderReceiver.ALERT_AT, item.alertAt)
        return PendingIntent.getBroadcast(context, 0, intent, PENDING_FLAGS)
    }

    private companion object {
        const val CHANNEL = "daybreak_reminders"
        const val POPUP_CHANNEL = "daybreak_popup_reminders"
        const val NOTIFICATION_ID = 1
        const val PENDING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
