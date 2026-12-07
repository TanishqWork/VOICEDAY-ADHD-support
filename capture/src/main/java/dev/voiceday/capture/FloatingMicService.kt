package dev.voiceday.capture

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.display.DisplayManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageButton
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.voiceday.design.R as DesignResources
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingMicService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val position by lazy { FloatingMic.preferences(this) }
    private var button: ImageButton? = null
    private var alertWindow: FloatingAlertWindow? = null
    private var window: WindowManager? = null
    private lateinit var layout: WindowManager.LayoutParams
    private var screenListenerRegistered = false
    private var screenAwake = false
    private var todayVisible = false
    private var captureVisible = false

    private val checkVisibility = Runnable { updateVisibility() }

    private val screenListener = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenAwake = intent.action != Intent.ACTION_SCREEN_OFF
            updateVisibility()
        }
    }

    private val dim = object : Runnable {
        override fun run() {
            if (captureVisible) handler.postDelayed(this, IDLE_DELAY)
            else button?.animate()?.alpha(IDLE_ALPHA)?.setDuration(500)?.start()
        }
    }

    override fun onBind(intent: Intent): IBinder {
        setScreenVisible(intent.action, true)
        return Binder()
    }

    override fun onRebind(intent: Intent) = setScreenVisible(intent.action, true)

    override fun onUnbind(intent: Intent): Boolean {
        setScreenVisible(intent.action, false)
        return true
    }

    private fun setScreenVisible(screen: String?, visible: Boolean) {
        when (screen) {
            FloatingMic.TODAY -> todayVisible = visible
            FloatingMic.CAPTURE -> captureVisible = visible
        }
        updateVisibility()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == HIDE) {
            FloatingMic.disable(this)
            return START_NOT_STICKY
        }
        if (!FloatingMic.isEnabled(this)) {
            stopOverlay()
            return START_NOT_STICKY
        }
        if (button == null) {
            try {
                startIndicator()
                attachButton()
            } catch (error: RuntimeException) {
                Log.w("VoiceDayFloatingMic", "Could not start the floating mic.", error)
                stopOverlay()
                return START_NOT_STICKY
            }
        }
        updateVisibility()
        return START_STICKY
    }

    private fun startIndicator() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Floating mic", NotificationManager.IMPORTANCE_LOW),
        )
        val hide = PendingIntent.getService(
            this, 0, Intent(this, FloatingMicService::class.java).setAction(HIDE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(DesignResources.drawable.ic_notification)
            .setContentTitle("VoiceDay floating mic")
            .setContentText("Tap the mic to capture from another app.")
            .addAction(0, "Hide mic", hide)
            .setOngoing(true)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 71, notification, type)
    }

    private fun attachButton() {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val context = createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val manager = context.getSystemService(WindowManager::class.java)
        val size = (52 * context.resources.displayMetrics.density).roundToInt()
        layout = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            title = "VoiceDay floating mic"
        }
        window = manager
        val image = ImageButton(context).apply {
            setImageResource(DesignResources.drawable.ic_waveform)
            contentDescription = "Open VoiceDay capture"
            alpha = IDLE_ALPHA
            isFocusable = true
            val fill = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(255, 174, 151))
                setStroke(1, Color.rgb(132, 38, 64))
            }
            background = RippleDrawable(ColorStateList.valueOf(0x44842640), fill, null)
            setOnClickListener { openCapture() }
            setOnLongClickListener {
                FloatingMic.disable(this@FloatingMicService)
                true
            }
        }
        positionAtEdge()
        setDragListener(image)
        image.visibility = View.GONE
        manager.addView(image, layout)
        button = image
        alertWindow = FloatingAlertWindow(context, manager)
        FloatingMic.onPresentAlert = { alert ->
            canPresentAlert() && alertWindow?.show(alert, layout) == true
        }
        FloatingMic.onDismissAlert = { key -> alertWindow?.dismiss(key) }
        screenAwake = getSystemService(PowerManager::class.java).isInteractive
        FloatingMic.onSettingsChanged = ::updateVisibility
        FloatingMic.onDisable = ::stopOverlay
        ContextCompat.registerReceiver(
            this, screenListener,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenListenerRegistered = true
    }

    private fun setDragListener(image: ImageButton) {
        val slop = ViewConfiguration.get(image.context).scaledTouchSlop
        var startX = 0f
        var startY = 0f
        var startLeft = 0
        var startTop = 0
        var dragging = false
        var held = false
        val hold = Runnable { held = image.performLongClick() }

        image.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    startLeft = layout.x
                    startTop = layout.y
                    dragging = false
                    held = false
                    handler.removeCallbacks(dim)
                    image.animate().alpha(1f).setDuration(BRIGHTEN_DURATION).start()
                    handler.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (!held && (dragging || abs(dx) >= slop || abs(dy) >= slop)) {
                        dragging = true
                        handler.removeCallbacks(hold)
                        val bounds = safeBounds()
                        layout.x = (startLeft + dx).roundToInt().coerceIn(bounds.left, bounds.right)
                        layout.y = (startTop + dy).roundToInt().coerceIn(bounds.top, bounds.bottom)
                        updatePosition()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(hold)
                    if (dragging) snapToEdge()
                    else if (!held && event.actionMasked == MotionEvent.ACTION_UP) image.performClick()
                    handler.postDelayed(dim, BRIGHTEN_DURATION + IDLE_DELAY)
                }
            }
            true
        }
    }

    private fun snapToEdge() {
        val bounds = safeBounds()
        val right = bounds.right - layout.x < layout.x - bounds.left
        val span = (bounds.bottom - bounds.top).coerceAtLeast(1)
        val relativeY = (layout.y - bounds.top).toFloat() / span
        position.edit().putBoolean("at-right-edge", right).putFloat("vertical-position", relativeY).apply()
        positionAtEdge()
        updatePosition()
    }

    private fun safeBounds(): Rect {
        val metrics = requireNotNull(window).currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        val margin = (6 * resources.displayMetrics.density).roundToInt()
        val left = metrics.bounds.left + insets.left + margin
        val top = metrics.bounds.top + insets.top + margin
        val right = (metrics.bounds.right - insets.right - layout.width - margin).coerceAtLeast(left)
        val bottom = (metrics.bounds.bottom - insets.bottom - layout.height - margin).coerceAtLeast(top)
        return Rect(left, top, right, bottom)
    }

    private fun positionAtEdge() {
        val bounds = safeBounds()
        layout.x = if (position.getBoolean("at-right-edge", true)) bounds.right else bounds.left
        val relativeY = position.getFloat("vertical-position", .60f).coerceIn(0f, 1f)
        layout.y = bounds.top + ((bounds.bottom - bounds.top) * relativeY).roundToInt()
    }

    private fun updatePosition() {
        button?.let { window?.updateViewLayout(it, layout) }
    }

    private fun updateVisibility() {
        handler.removeCallbacks(checkVisibility)
        val overlay = button ?: return
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val ready = screenAwake && getSystemService(PowerManager::class.java).isInteractive && !locked
        overlay.visibility = if (ready && !todayVisible) View.VISIBLE else View.GONE
        if (!ready || captureVisible || !FloatingMic.popupAlertsEnabled(this)) alertWindow?.dismiss()
        // Recheck only while waking or waiting for the user to leave the lock screen.
        if (screenAwake && !ready) handler.postDelayed(checkVisibility, UNLOCK_CHECK_INTERVAL)
    }

    private fun canPresentAlert(): Boolean = screenAwake && !captureVisible &&
        getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        FloatingMic.isEnabled(this)

    private fun openCapture() {
        if (captureVisible || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val host = application as FloatingCaptureHost
        startActivity(Intent(this, host.captureActivity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (button != null) {
            alertWindow?.dismiss()
            positionAtEdge()
            updatePosition()
        }
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    private fun stopOverlay() {
        removeOverlay()
        stopSelf()
    }

    private fun removeOverlay() {
        FloatingMic.onSettingsChanged = null
        FloatingMic.onDisable = null
        FloatingMic.onPresentAlert = null
        FloatingMic.onDismissAlert = null
        alertWindow?.dismiss()
        alertWindow = null
        handler.removeCallbacksAndMessages(null)
        if (screenListenerRegistered) {
            unregisterReceiver(screenListener)
            screenListenerRegistered = false
        }
        button?.let { window?.removeView(it) }
        button = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        private const val CHANNEL = "floating-mic"
        private const val HIDE = "dev.voiceday.capture.HIDE_MIC"
        private const val IDLE_ALPHA = .52f
        private const val BRIGHTEN_DURATION = 3_500L
        private const val IDLE_DELAY = 1_750L
        private const val UNLOCK_CHECK_INTERVAL = 350L
    }
}
