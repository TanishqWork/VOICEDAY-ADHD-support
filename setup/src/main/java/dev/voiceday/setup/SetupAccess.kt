package dev.voiceday.setup

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

enum class SetupAccess(val title: String, val purpose: String) {
    FloatingMic("Floating mic", "Capture over other apps."),
    Microphone("Microphone", "Capture by speaking."),
    Notifications("Notifications", "See reminders on your lock screen."),
    ExactReminders("Precise reminders", "Get reminders closer to the scheduled time."),
    Calendar("Google Calendar", "Sync meetings and scheduled reminders."),
}

data class SetupStatus(
    val overlayAllowed: Boolean,
    val floatingMicEnabled: Boolean,
    val microphoneAllowed: Boolean,
    val notificationsAllowed: Boolean,
    val preciseRemindersAllowed: Boolean,
)

fun readSetupStatus(context: Context, floatingMicEnabled: Boolean): SetupStatus = SetupStatus(
    overlayAllowed = Settings.canDrawOverlays(context),
    floatingMicEnabled = floatingMicEnabled && Settings.canDrawOverlays(context),
    microphoneAllowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED,
    notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled(),
    preciseRemindersAllowed = context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
)

fun settingsIntent(context: Context, access: SetupAccess): Intent {
    val packageUri = Uri.fromParts("package", context.packageName, null)
    return when (access) {
        SetupAccess.FloatingMic -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
        SetupAccess.ExactReminders -> Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
        SetupAccess.Notifications -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    }
}

fun runtimePermission(access: SetupAccess): String? = when (access) {
    SetupAccess.Microphone -> Manifest.permission.RECORD_AUDIO
    SetupAccess.Notifications -> if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
    else -> null
}
