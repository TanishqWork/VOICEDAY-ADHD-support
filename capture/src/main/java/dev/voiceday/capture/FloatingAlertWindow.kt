package dev.voiceday.capture

import android.app.PendingIntent
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.BundleCompat
import androidx.core.os.bundleOf
import dev.voiceday.design.AlertIllustration
import kotlin.math.roundToInt

data class FloatingAlert(
    val key: String,
    val title: String,
    val time: String,
    val visualCategory: String,
    val primaryLabel: String,
    val primaryAction: PendingIntent,
    val snoozeAction: PendingIntent? = null,
) {
    internal fun toBundle() = bundleOf(
        "key" to key, "title" to title, "time" to time, "category" to visualCategory,
        "primaryLabel" to primaryLabel, "primaryAction" to primaryAction, "snoozeAction" to snoozeAction,
    )

    internal companion object {
        fun fromBundle(data: Bundle) = FloatingAlert(
            requireNotNull(data.getString("key")), requireNotNull(data.getString("title")),
            requireNotNull(data.getString("time")), requireNotNull(data.getString("category")),
            requireNotNull(data.getString("primaryLabel")),
            requireNotNull(BundleCompat.getParcelable(data, "primaryAction", PendingIntent::class.java)),
            BundleCompat.getParcelable(data, "snoozeAction", PendingIntent::class.java),
        )
    }
}

internal class FloatingAlertWindow(
    private val context: Context,
    private val manager: WindowManager,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { dismiss() }
    private var activeView: View? = null
    private var activeKey: String? = null

    fun show(alert: FloatingAlert, anchor: WindowManager.LayoutParams): Boolean {
        dismiss()
        val metrics = manager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        val left = metrics.bounds.left + insets.left + dp(10)
        val right = metrics.bounds.right - insets.right - dp(10)
        val top = metrics.bounds.top + insets.top + dp(8)
        val bottom = metrics.bounds.bottom - insets.bottom - dp(8)
        val width = minOf(dp(340), right - left)
        if (width < dp(210) || bottom - top < dp(270)) return false
        val card = card(alert, width)
        card.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(bottom - top, View.MeasureSpec.AT_MOST),
        )

        val layout = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = if (anchor.x + anchor.width / 2 > metrics.bounds.centerX()) right - width else left
            val below = anchor.y + anchor.height + dp(6)
            y = if (below + card.measuredHeight <= bottom) below
                else (anchor.y - card.measuredHeight - dp(6)).coerceAtLeast(top)
            title = "VoiceDay pop-up alert"
        }
        return try {
            manager.addView(card, layout)
            activeView = card
            activeKey = alert.key
            val accessibleTimeout = context.getSystemService(AccessibilityManager::class.java)
                .getRecommendedTimeoutMillis(
                    15_000, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
                )
            handler.postDelayed(timeout, accessibleTimeout.toLong())
            true
        } catch (_: WindowManager.BadTokenException) {
            false
        } catch (_: WindowManager.InvalidDisplayException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun dismiss(key: String? = null) {
        if (key != null && activeKey != key) return
        handler.removeCallbacks(timeout)
        activeView?.takeIf { it.parent != null }?.let(manager::removeView)
        activeView = null
        activeKey = null
    }

    private fun card(alert: FloatingAlert, width: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(CREAM, 22)
        elevation = dp(9).toFloat()
        setPadding(dp(6), dp(6), dp(6), dp(12))
        accessibilityPaneTitle = alert.title

        addView(FrameLayout(context).apply {
            background = shape(PEACH, 17)
            clipToOutline = true
            addView(ImageView(context).apply {
                setImageResource(AlertIllustration.forKey(alert.visualCategory).drawable)
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(-1, -1))
            addView(button("×", false) { dismiss() }.apply { contentDescription = "Dismiss alert" },
                FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(4)
                    marginEnd = dp(4)
                })
        }, LinearLayout.LayoutParams(-1, (width * .51f).roundToInt()))

        addView(TextView(context).apply {
            text = alert.title
            setTextColor(INK)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(8), dp(10), 0)
        })
        addView(TextView(context).apply {
            text = alert.time
            setTextColor(MUTED)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(3), dp(10), dp(9))
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), 0, dp(6), 0)
            alert.snoozeAction?.let { snooze ->
                addView(button("Snooze", false) { runAction(snooze) }.apply {
                    contentDescription = "Snooze for 10 minutes"
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
            }
            addView(button(alert.primaryLabel, true) { runAction(alert.primaryAction) },
                LinearLayout.LayoutParams(0, dp(48), 1f))
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun runAction(action: PendingIntent) {
        dismiss()
        try {
            action.send()
        } catch (_: PendingIntent.CanceledException) {
            // Its source was removed after the alert was shown.
        }
    }

    private fun button(label: String, primary: Boolean, action: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(if (primary) Color.WHITE else INK)
        minimumHeight = 0
        minimumWidth = 0
        setPadding(dp(4), 0, dp(4), 0)
        stateListAnimator = null
        background = shape(if (primary) BERRY else Color.WHITE, 24)
        setOnClickListener { action() }
    }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    private companion object {
        val CREAM = Color.rgb(255, 250, 245)
        val PEACH = Color.rgb(255, 225, 211)
        val INK = Color.rgb(35, 24, 37)
        val BERRY = Color.rgb(129, 40, 67)
        val MUTED = Color.rgb(100, 81, 106)
    }
}
