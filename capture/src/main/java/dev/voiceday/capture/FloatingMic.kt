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

    fun setCaptureVisible(visible: Boolean) {
        captureVisible = visible
    }

    fun setMainScreenVisible(visible: Boolean) {
        mainScreenVisible = visible
        onVisibilityChange?.invoke()
    }

    fun isEnabled(context: Context): Boolean =
        Settings.canDrawOverlays(context) && preferences(context).getBoolean(ENABLED, false)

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
    private const val TAG = "VoiceDayFloatingMic"
}
