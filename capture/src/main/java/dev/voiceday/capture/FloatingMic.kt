package dev.voiceday.capture

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf

interface FloatingCaptureHost {
    val captureActivity: Class<out Activity>
}

object FloatingMic {
    internal var onSettingsChanged: (() -> Unit)? = null
    internal var onDisable: (() -> Unit)? = null
    internal var onPresentAlert: ((FloatingAlert) -> Boolean)? = null
    internal var onDismissAlert: ((String) -> Unit)? = null

    fun isOverlayProcess(context: Context): Boolean =
        Application.getProcessName() == "${context.packageName}:floating_mic"

    fun bindToday(activity: Activity) = bindScreen(activity, TODAY)

    fun bindCapture(activity: Activity) = bindScreen(activity, CAPTURE)

    fun isEnabled(context: Context): Boolean =
        Settings.canDrawOverlays(context) && request(context, SETTINGS)?.getBoolean(ENABLED) == true

    fun popupAlertsEnabled(context: Context): Boolean =
        request(context, SETTINGS)?.getBoolean(POPUP_ALERTS) ?: true

    fun setPopupAlertsEnabled(context: Context, enabled: Boolean) {
        request(context, "setPopupAlerts", bundleOf(POPUP_ALERTS to enabled))
    }

    fun presentAlert(context: Context, alert: FloatingAlert): Boolean =
        request(context, "presentAlert", alert.toBundle())?.getBoolean(SHOWN) == true

    fun dismissAlert(context: Context, key: String) {
        request(context, "dismissAlert", bundleOf(KEY to key))
    }

    fun enable(context: Context): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val wasEnabled = request(context, "enable")?.getBoolean(ENABLED) ?: return false
        if (startService(context)) return true
        if (!wasEnabled) disable(context)
        return false
    }

    fun restore(context: Context) {
        if (isEnabled(context)) startService(context)
    }

    fun disable(context: Context) {
        request(context, "disable")
    }

    private fun bindScreen(activity: Activity, action: String): AutoCloseable? {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        val intent = Intent(activity, FloatingMicService::class.java).setAction(action)
        if (!activity.bindService(intent, connection, Context.BIND_AUTO_CREATE or Context.BIND_WAIVE_PRIORITY)) {
            activity.unbindService(connection)
            return null
        }
        return AutoCloseable { activity.unbindService(connection) }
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

    private fun request(context: Context, method: String, data: Bundle = Bundle.EMPTY): Bundle? {
        if (isOverlayProcess(context)) return handleRequest(context, method, data)
        val uri = Uri.parse("content://${context.packageName}.floating-mic")
        return try {
            context.contentResolver.acquireUnstableContentProviderClient(uri)?.use { it.call(method, null, data) }
        } catch (error: RemoteException) {
            Log.w(TAG, "Floating mic process disconnected.", error)
            null
        }
    }

    // Only the overlay process reads or writes these preferences.
    internal fun preferences(context: Context) = context.getSharedPreferences("floating-mic", Context.MODE_PRIVATE)

    internal fun handleRequest(context: Context, method: String, data: Bundle): Bundle {
        val settings = preferences(context)
        return when (method) {
            SETTINGS -> bundleOf(ENABLED to settings.getBoolean(ENABLED, false),
                POPUP_ALERTS to settings.getBoolean(POPUP_ALERTS, true))
            "enable" -> {
                val wasEnabled = settings.getBoolean(ENABLED, false)
                settings.edit().putBoolean(ENABLED, true).apply()
                bundleOf(ENABLED to wasEnabled)
            }
            "disable" -> {
                settings.edit().putBoolean(ENABLED, false).apply()
                onDisable?.invoke() ?: context.stopService(Intent(context, FloatingMicService::class.java))
                Bundle.EMPTY
            }
            "setPopupAlerts" -> {
                settings.edit().putBoolean(POPUP_ALERTS, data.getBoolean(POPUP_ALERTS)).apply()
                onSettingsChanged?.invoke()
                Bundle.EMPTY
            }
            "presentAlert" -> bundleOf(SHOWN to (settings.getBoolean(POPUP_ALERTS, true) &&
                onPresentAlert?.invoke(FloatingAlert.fromBundle(data)) == true))
            "dismissAlert" -> {
                data.getString(KEY)?.let { onDismissAlert?.invoke(it) }
                Bundle.EMPTY
            }
            else -> throw IllegalArgumentException("Unknown floating mic request: $method")
        }
    }

    internal const val TODAY = "dev.voiceday.capture.TODAY_VISIBLE"
    internal const val CAPTURE = "dev.voiceday.capture.CAPTURE_VISIBLE"
    private const val SETTINGS = "settings"
    private const val ENABLED = "enabled"
    private const val POPUP_ALERTS = "popup-alerts"
    private const val SHOWN = "shown"
    private const val KEY = "key"
    private const val TAG = "VoiceDayFloatingMic"
}
