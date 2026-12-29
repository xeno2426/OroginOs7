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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class AccessibilityDiagnostics(
    val enabled: Boolean,
    val connected: Boolean,
    val stripAttached: Boolean,
    val stripBounds: String,
    val lastTouch: String,
    val lastAddViewError: String
)

/**
 * Optional minimal AccessibilityService:
 * - Adds an invisible TYPE_ACCESSIBILITY_OVERLAY strip over the top-right 35% of the status bar (SHORT_EDGES)
 * - Hosts the full-screen Control Center panel over the status bar when connected
 * - Exposes Screenshot and Lock screen global actions (performGlobalAction)
 * canRetrieveWindowContent=false, subscribes to zero events, removes strip/panel in landscape,
 * screen off, crash-loop recovery, or when Control Center is disabled.
 */
class ControlCenterAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var stripView: View? = null
    private var stripParams: WindowManager.LayoutParams? = null
    private var hostedPanelView: View? = null
    private var isScreenOn = true
    private var isLandscape = false
    private var cutoutTopPx = 0
    private var receiverRegistered = false
    private val loc = IntArray(2)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    removeHostedPanelInternal(notify = true)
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
        isConnectedFlag = true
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
            removeHostedPanelInternal(notify = true)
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
        isConnectedFlag = false
        removeHostedPanelInternal(notify = true)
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
            !isLandscape &&
            hostedPanelView == null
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
            if (params.width != stripW || params.height != stripH ||
                params.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            ) {
                params.width = stripW
                params.height = stripH
                params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                runCatching { wm.updateViewLayout(existing, params) }
                    .onSuccess { recordStripBounds(existing) }
                    .onFailure { lastAddViewError = "update: ${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
            } else {
                recordStripBounds(existing)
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
            setOnApplyWindowInsetsListener { v, insets ->
                val top = insets.displayCutout?.safeInsetTop ?: 0
                if (top != cutoutTopPx) {
                    cutoutTopPx = top
                    updateStripInternal()
                }
                v.post { recordStripBounds(v) }
                insets
            }
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                recordStripBounds(v)
            }
            setOnTouchListener { _, event ->
                recordTouch(event.actionMasked)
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
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        runCatching {
            wm.addView(view, lp)
            stripView = view
            stripParams = lp
            stripAttachedFlag = true
            view.post { recordStripBounds(view) }
        }.onFailure {
            lastAddViewError = "${it.javaClass.simpleName}: ${it.message.orEmpty()}"
            removeStripInternal()
        }
    }

    private fun recordStripBounds(view: View) {
        if (stripView !== view) return
        runCatching {
            view.getLocationOnScreen(loc)
            stripBoundsText = ControlCenterMath.formatStripBounds(loc[0], loc[1], view.width, view.height)
        }
    }

    private fun recordTouch(actionMasked: Int) {
        val label = when (actionMasked) {
            MotionEvent.ACTION_DOWN -> "DOWN"
            MotionEvent.ACTION_MOVE -> "MOVE"
            MotionEvent.ACTION_UP -> "UP"
            MotionEvent.ACTION_CANCEL -> "CANCEL"
            else -> "$actionMasked"
        }
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        lastTouchText = "$time $label"
    }

    private fun removeStripInternal() {
        val view = stripView ?: run {
            stripAttachedFlag = false
            return
        }
        stripView = null
        stripParams = null
        stripAttachedFlag = false
        stripBoundsText = "not attached"
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun addPanelInternal(view: View, dimAmount: Float): WindowManager? {
        if (inRecovery || !isScreenOn || isLandscape) return null
        val wm = windowManager ?: return null
        removeStripInternal()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.dimAmount = dimAmount
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return runCatching {
            wm.addView(view, lp)
            hostedPanelView = view
            wm
        }.onFailure {
            lastAddViewError = "panel: ${it.javaClass.simpleName}: ${it.message.orEmpty()}"
            updateStripInternal()
        }.getOrNull()
    }

    private fun removeHostedPanelInternal(notify: Boolean) {
        val view = hostedPanelView ?: return
        hostedPanelView = null
        runCatching { windowManager?.removeViewImmediate(view) }
        if (notify) onPanelLost?.invoke()
        updateStripInternal()
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<ControlCenterAccessibilityService>? = null

        @Volatile
        private var inRecovery = false

        @Volatile
        private var isConnectedFlag = false

        @Volatile
        private var stripAttachedFlag = false

        @Volatile
        private var stripBoundsText = "not attached"

        @Volatile
        private var lastTouchText = "none"

        @Volatile
        private var lastAddViewError = "none"

        @Volatile
        private var onPanelLost: (() -> Unit)? = null

        fun isConnected(): Boolean = isConnectedFlag && instanceRef?.get() != null

        fun setPanelLostListener(listener: (() -> Unit)?) {
            onPanelLost = listener
        }

        fun addPanelView(view: View, dimAmount: Float): WindowManager? =
            instanceRef?.get()?.addPanelInternal(view, dimAmount)

        fun removePanelView(view: View) {
            val svc = instanceRef?.get() ?: return
            if (svc.hostedPanelView === view) {
                svc.removeHostedPanelInternal(notify = false)
            }
        }

        fun performScreenshot(): Boolean {
            val svc = instanceRef?.get() ?: return false
            return runCatching { svc.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }.getOrDefault(false)
        }

        fun performLockScreen(): Boolean {
            val svc = instanceRef?.get() ?: return false
            return runCatching { svc.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }.getOrDefault(false)
        }

        fun syncStrip(recovery: Boolean = false) {
            inRecovery = recovery
            val svc = instanceRef?.get() ?: return
            svc.updateStripInternal()
        }

        fun removeStrip(recovery: Boolean = false) {
            if (recovery) inRecovery = true
            instanceRef?.get()?.let {
                it.removeHostedPanelInternal(notify = true)
                it.removeStripInternal()
            }
        }

        fun diagnostics(context: Context): AccessibilityDiagnostics = AccessibilityDiagnostics(
            enabled = ControlCenterPrefs.hasAccessibilityService(context),
            connected = isConnected(),
            stripAttached = stripAttachedFlag,
            stripBounds = stripBoundsText,
            lastTouch = lastTouchText,
            lastAddViewError = lastAddViewError
        )
    }
}
