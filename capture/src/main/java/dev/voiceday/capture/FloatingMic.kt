package dev.voiceday.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat

interface FloatingCaptureHost {
    val captureActivity: Class<out Activity>
}

object FloatingMic {
    internal var captureVisible = false
        private set
    internal var mainScreenVisible = false
        private set
    internal var onVisibilityChange: (() -> Unit)? = null
    internal var onPresentAlert: ((FloatingAlert) -> Boolean)? = null
    internal var onDismissAlert: ((String) -> Unit)? = null

    fun setCaptureVisible(visible: Boolean) {
        captureVisible = visible
        onVisibilityChange?.invoke()
    }

    fun setMainScreenVisible(visible: Boolean) {
        mainScreenVisible = visible
        onVisibilityChange?.invoke()
    }

    fun isEnabled(context: Context): Boolean =
        Settings.canDrawOverlays(context) && preferences(context).getBoolean(ENABLED, false)

    fun popupAlertsEnabled(context: Context): Boolean = preferences(context).getBoolean(POPUP_ALERTS, true)

    fun setPopupAlertsEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(POPUP_ALERTS, enabled).apply()
        onVisibilityChange?.invoke()
    }

    fun presentAlert(context: Context, alert: FloatingAlert): Boolean =
        popupAlertsEnabled(context) && onPresentAlert?.invoke(alert) == true

    fun dismissAlert(key: String) { onDismissAlert?.invoke(key) }

    fun enable(context: Context): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val settings = preferences(context)
        val wasEnabled = settings.getBoolean(ENABLED, false)
        settings.edit().putBoolean(ENABLED, true).apply()
        val started = startService(context)
        if (!started && !wasEnabled) settings.edit().putBoolean(ENABLED, false).apply()
        return started
    }

    fun restore(context: Context) {
        if (isEnabled(context)) startService(context)
    }

    private fun startService(context: Context): Boolean = try {
        ContextCompat.startForegroundService(context, Intent(context, FloatingMicService::class.java))
        true
    } catch (error: IllegalStateException) {
        Log.w(TAG, "Android deferred starting the floating mic.", error)
        false
    } catch (error: SecurityException) {
        Log.w(TAG, "Android denied access to start the floating mic.", error)
        false
    }

    fun disable(context: Context) {
        preferences(context).edit().putBoolean(ENABLED, false).apply()
        context.stopService(Intent(context, FloatingMicService::class.java))
    }

    internal fun preferences(context: Context) = context.getSharedPreferences("floating-mic", Context.MODE_PRIVATE)

    private const val ENABLED = "enabled"
    private const val POPUP_ALERTS = "popup-alerts"
    private const val TAG = "VoiceDayFloatingMic"
}
