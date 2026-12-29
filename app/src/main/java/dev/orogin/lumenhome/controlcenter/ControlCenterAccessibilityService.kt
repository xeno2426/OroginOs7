package dev.orogin.lumenhome.controlcenter

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.core.ui.Tokens
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * Optional minimal AccessibilityService that places an invisible TYPE_ACCESSIBILITY_OVERLAY
 * strip over the top-right 35% of the status bar so swiping down opens Lumen Control Center.
 * canRetrieveWindowContent=false, subscribes to zero events, removes strip in landscape,
 * screen off, crash-loop recovery, or when Control Center is disabled.
 */
class ControlCenterAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var stripView: View? = null
    private var stripParams: WindowManager.LayoutParams? = null
    private var isScreenOn = true
    private var isLandscape = false
    private var cutoutTopPx = 0
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    removeStripInternal()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenOn = true
                    updateStripInternal()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        windowManager = runCatching { getSystemService(WindowManager::class.java) }.getOrNull()
        isScreenOn = runCatching { getSystemService(PowerManager::class.java)?.isInteractive != false }.getOrDefault(true)
        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        receiverRegistered = runCatching {
            registerReceiver(screenReceiver, filter)
            true
        }.getOrDefault(false)

        updateStripInternal()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape) {
            removeStripInternal()
        } else {
            updateStripInternal()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        removeStripInternal()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
    }

    private fun updateStripInternal() {
        val shouldShow = !inRecovery &&
            ControlCenterPrefs.isEnabled(this) &&
            isScreenOn &&
            !isLandscape
        if (!shouldShow) {
            removeStripInternal()
            return
        }
        val wm = windowManager ?: return
        val stripW = ControlCenterMath.accessibilityStripWidthPx(resources.displayMetrics.widthPixels)
        val stripH = maxOf(InsetsHelper.statusBarHeightFallback(this), cutoutTopPx).coerceAtLeast(Tokens.dpPx(this, 24f))
        val existing = stripView
        val params = stripParams
        if (existing != null && params != null) {
            if (params.width != stripW || params.height != stripH) {
                params.width = stripW
                params.height = stripH
                runCatching { wm.updateViewLayout(existing, params) }
            }
            return
        }
        val pullThreshold = Tokens.dp(this, 16f)
        var downX = 0f
        var downY = 0f
        var triggered = false
        val view = View(this).apply {
            isForceDarkAllowed = false
            setBackgroundColor(Color.TRANSPARENT)
            setOnApplyWindowInsetsListener { _, insets ->
                val top = insets.displayCutout?.safeInsetTop ?: 0
                if (top != cutoutTopPx) {
                    cutoutTopPx = top
                    updateStripInternal()
                }
                insets
            }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        triggered = false
                    }
                    MotionEvent.ACTION_MOVE -> if (!triggered) {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        if (dy > pullThreshold && dy > abs(dx)) {
                            triggered = true
                            ControlCenterService.openFromOverlay(this@ControlCenterAccessibilityService)
                        }
                    }
                    MotionEvent.ACTION_UP -> if (!triggered) performClick()
                }
                true
            }
        }
        val lp = WindowManager.LayoutParams(
            stripW,
            stripH,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            y = 0
        }
        runCatching {
            wm.addView(view, lp)
            stripView = view
            stripParams = lp
        }.onFailure {
            removeStripInternal()
        }
    }

    private fun removeStripInternal() {
        val view = stripView ?: return
        stripView = null
        stripParams = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<ControlCenterAccessibilityService>? = null

        @Volatile
        private var inRecovery = false

        fun syncStrip(recovery: Boolean = false) {
            inRecovery = recovery
            val svc = instanceRef?.get() ?: return
            svc.updateStripInternal()
        }

        fun removeStrip(recovery: Boolean = false) {
            if (recovery) inRecovery = true
            instanceRef?.get()?.removeStripInternal()
        }
    }
}
