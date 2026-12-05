package dev.voiceday.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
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
        preferences(context).edit().putBoolean(ENABLED, true).apply()
        return try {
            ContextCompat.startForegroundService(context, Intent(context, FloatingMicService::class.java))
            true
        } catch (_: IllegalStateException) {
            disable(context)
            false
        } catch (_: SecurityException) {
            disable(context)
            false
        }
    }

    fun disable(context: Context) {
        preferences(context).edit().putBoolean(ENABLED, false).apply()
        context.stopService(Intent(context, FloatingMicService::class.java))
    }

    internal fun preferences(context: Context) = context.getSharedPreferences("floating-mic", Context.MODE_PRIVATE)

    private const val ENABLED = "enabled"
}
