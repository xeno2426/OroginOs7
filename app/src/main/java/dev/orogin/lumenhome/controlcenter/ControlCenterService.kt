package dev.orogin.lumenhome.controlcenter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import dev.orogin.lumenhome.R
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.core.ui.Tokens
import dev.orogin.lumenhome.island.IslandBackdrop
import dev.orogin.lumenhome.island.IslandMath
import dev.orogin.lumenhome.island.MediaArt
import dev.orogin.lumenhome.island.MediaState
import dev.orogin.lumenhome.island.MediaTracker
import dev.orogin.lumenhome.launcher.MiuiSetupActivity
import kotlin.math.abs

/**
 * Independent foreground overlay service for the Control Center.
 * Hosts an invisible 72x24dp swipe-down trigger strip at the top-right (portrait only),
 * clearing the centered Island pill and pull strip. Works even when the Island is disabled.
 */
class ControlCenterService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var controls: SystemControls? = null
    private var triggerView: View? = null
    private var triggerParams: WindowManager.LayoutParams? = null
    private var panelView: ControlCenterPanelView? = null
    private var panelWm: WindowManager? = null
    private var panelAddedViaAccessibility = false
    private var mediaTracker: MediaTracker? = null

    private var currentMedia: MediaState? = null
    private var currentArt: MediaArt? = null
    private var isScreenOn = true
    private var isLandscape = false
    private var isPanelOpen = false
    private var cutoutTopPx = 0
    private var receiverRegistered = false
    private var timeTickRegistered = false
    private var pendingShortcutCheck: Runnable? = null
    private var pendingScreenshot: Runnable? = null
    private val closeTimeout = Runnable {
        if (panelView != null && !isPanelOpen) {
            removePanelWindow()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    cancelPendingScreenshot()
                    closePanel(immediate = true)
                    removeTrigger()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenOn = true
                    refreshTrigger()
                }
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> {
                    if (isPanelOpen && ControlCenterMath.shouldCloseOnSystemDialog(intent.getStringExtra("reason"))) {
                        closePanel(immediate = true)
                    }
                }
            }
        }
    }

    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (isPanelOpen) {
                panelView?.updateClock()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { startForeground(NOTIF_ID, buildNotification()) }
            .onFailure {
                stopSelf()
                return
            }
        if (!ControlCenterPrefs.isEnabled(this) || !ControlCenterPrefs.hasOverlayPermission(this)) {
            stopSelf()
            return
        }
        windowManager = runCatching { getSystemService(WindowManager::class.java) }.getOrNull()
        controls = runCatching { SystemControls(this) }.getOrNull()
        isScreenOn = runCatching { getSystemService(PowerManager::class.java)?.isInteractive != false }.getOrDefault(true)
        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        ControlCenterAccessibilityService.setPanelLostListener {
            handler.post {
                if (panelView != null) {
                    handler.removeCallbacks(closeTimeout)
                    isPanelOpen = false
                    controls?.stopTorchUpdates()
                    controls?.stopRadioUpdates()
                    stopTimeTick()
                    stopMedia()
                    panelView?.cancelAnimations()
                    panelView = null
                    panelWm = null
                    panelAddedViaAccessibility = false
                    refreshTrigger()
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            @Suppress("DEPRECATION")
            addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        }
        receiverRegistered = runCatching {
            registerReceiver(screenReceiver, filter)
            true
        }.getOrDefault(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ControlCenterPrefs.isEnabled(this) || !ControlCenterPrefs.hasOverlayPermission(this)) {
            ControlCenterAccessibilityService.syncStrip()
            closePanel(immediate = true)
            removeTrigger()
            stopSelf()
            return START_NOT_STICKY
        }
        ControlCenterAccessibilityService.syncStrip(recovery = false)
        // Existing 72x24dp below-status-bar strip stays active even when Accessibility override is on.
        refreshTrigger()
        if (intent?.action == ACTION_OPEN_PANEL && !isLandscape && isScreenOn) {
            handler.post { openPanel() }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape) {
            closePanel(immediate = true)
            removeTrigger()
        } else {
            refreshTrigger()
        }
    }

    private fun refreshTrigger() {
        val show = ControlCenterMath.shouldShowTrigger(
            enabled = ControlCenterPrefs.isEnabled(this),
            hasOverlay = ControlCenterPrefs.hasOverlayPermission(this),
            isScreenOn = isScreenOn,
            isLandscape = isLandscape,
            isPanelOpen = isPanelOpen
        )
        if (!show) {
            removeTrigger()
            return
        }
        val wm = windowManager ?: return
        val existing = triggerView
        val params = triggerParams
        if (existing != null && params != null) {
            val nextY = computeTriggerY()
            if (params.y != nextY) {
                params.y = nextY
                runCatching { wm.updateViewLayout(existing, params) }
            }
            return
        }
        val pullThreshold = Tokens.dp(this, 18f)
        var downX = 0f
        var downY = 0f
        var triggered = false
        val strip = View(this).apply {
            isForceDarkAllowed = false
            setBackgroundColor(Color.TRANSPARENT)
            setOnApplyWindowInsetsListener { _, insets ->
                val top = insets.displayCutout?.safeInsetTop ?: 0
                if (top != cutoutTopPx) {
                    cutoutTopPx = top
                    refreshTrigger()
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
                            openPanel()
                        }
                    }
                    MotionEvent.ACTION_UP -> if (!triggered) performClick()
                }
                true
            }
        }
        val lp = WindowManager.LayoutParams(
            Tokens.dpPx(this, ControlCenterMath.TRIGGER_WIDTH_DP.toFloat()),
            Tokens.dpPx(this, ControlCenterMath.TRIGGER_HEIGHT_DP.toFloat()),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            y = computeTriggerY()
        }
        runCatching {
            wm.addView(strip, lp)
            triggerView = strip
            triggerParams = lp
        }.onFailure {
            removeTrigger()
        }
    }

    private fun openPanel() {
        if (isPanelOpen || !isScreenOn || isLandscape) return
        if (!ControlCenterPrefs.isEnabled(this) || !ControlCenterPrefs.hasOverlayPermission(this)) return
        val ctrl = controls ?: return
        if (panelView != null) {
            removePanelWindow()
        }
        handler.removeCallbacks(closeTimeout)
        removeTrigger()
        cancelPendingShortcutCheck()

        val panel = ControlCenterPanelView(this, panelCallbacks)
        val accConnected = ControlCenterAccessibilityService.isConnected()
        var chosenWm: WindowManager? = null
        var viaAcc = false
        if (accConnected) {
            chosenWm = ControlCenterAccessibilityService.addPanelView(panel, 0.08f)
            if (chosenWm != null) viaAcc = true
        }
        if (chosenWm == null) {
            val wm = windowManager ?: run {
                refreshTrigger()
                return
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                PixelFormat.TRANSLUCENT
            ).apply {
                dimAmount = 0.08f
            }
            val added = runCatching {
                wm.addView(panel, lp)
                true
            }.getOrDefault(false)
            if (!added) {
                refreshTrigger()
                return
            }
            chosenWm = wm
        }
        panelView = panel
        panelWm = chosenWm
        panelAddedViaAccessibility = viaAcc
        isPanelOpen = true

        panel.setAccessibilityActionsVisible(ControlCenterAccessibilityService.isConnected())
        ctrl.startTorchUpdates { on ->
            handler.post {
                if (isPanelOpen) panelView?.bindControls(ctrl.readState().copy(torchOn = on))
            }
        }
        ctrl.startRadioUpdates {
            handler.post { refreshState() }
        }
        startTimeTick()
        panel.bindControls(ctrl.readState())
        startMediaIfAllowed()
        panel.animateOpen()
    }

    private fun closePanel(immediate: Boolean = false) {
        if (!isPanelOpen && panelView == null) return
        isPanelOpen = false
        controls?.stopTorchUpdates()
        controls?.stopRadioUpdates()
        stopTimeTick()
        stopMedia()
        if (panelView == null) {
            handler.removeCallbacks(closeTimeout)
            return
        }
        if (immediate) {
            removePanelWindow()
        } else {
            val panel = panelView ?: return
            handler.removeCallbacks(closeTimeout)
            handler.postDelayed(closeTimeout, CLOSE_TIMEOUT_MS)
            panel.animateClose()
        }
    }

    private fun removePanelWindow() {
        handler.removeCallbacks(closeTimeout)
        val panel = panelView ?: return
        val viaAcc = panelAddedViaAccessibility
        val wm = panelWm ?: windowManager
        panelView = null
        panelWm = null
        panelAddedViaAccessibility = false
        panel.cancelAnimations()
        if (viaAcc) {
            ControlCenterAccessibilityService.removePanelView(panel)
            if (panel.isAttachedToWindow) {
                runCatching { wm?.removeViewImmediate(panel) }
            }
        } else {
            runCatching { wm?.removeViewImmediate(panel) }
        }
        refreshTrigger()
    }

    private fun startTimeTick() {
        if (timeTickRegistered) return
        timeTickRegistered = runCatching {
            registerReceiver(timeTickReceiver, IntentFilter(Intent.ACTION_TIME_TICK))
            true
        }.getOrDefault(false)
    }

    private fun stopTimeTick() {
        if (!timeTickRegistered) return
        runCatching { unregisterReceiver(timeTickReceiver) }
        timeTickRegistered = false
    }

    private fun cancelPendingScreenshot() {
        pendingScreenshot?.let { handler.removeCallbacks(it) }
        pendingScreenshot = null
    }

    private fun startMediaIfAllowed() {
        stopMedia()
        if (!ControlCenterPrefs.hasNotificationAccess(this)) {
            panelView?.bindMedia(null, null)
            return
        }
        val tracker = MediaTracker(
            this,
            onChanged = { state ->
                currentMedia = state
                if (state == null) currentArt = null
                panelView?.bindMedia(state, currentArt?.takeIf { it.trackKey == state?.trackKey })
            },
            onArtChanged = { art ->
                currentArt = art
                panelView?.bindMedia(currentMedia, art)
            }
        )
        mediaTracker = tracker
        tracker.start()
        currentMedia = tracker.current
        currentArt = tracker.current?.let { tracker.currentArtFor(it.trackKey) }
        panelView?.bindMedia(currentMedia, currentArt)
    }

    private fun stopMedia() {
        runCatching { mediaTracker?.stop() }
        mediaTracker = null
        currentMedia = null
        currentArt = null
    }

    private fun refreshState() {
        val ctrl = controls ?: return
        if (isPanelOpen) panelView?.bindControls(ctrl.readState())
    }

    private fun openShortcut(intents: Array<Intent>, label: String) {
        val wasHome = IslandBackdrop.isHomeForeground
        closePanel(immediate = true)
        var launched = false
        for (intent in intents) {
            val copy = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { startActivity(copy) }.isSuccess) {
                launched = true
                break
            }
        }
        if (!launched) {
            toast("Can't open $label. Allow 'Display pop-up windows while running in background' in MIUI setup.")
            return
        }
        if (wasHome) {
            cancelPendingShortcutCheck()
            val check = Runnable {
                pendingShortcutCheck = null
                if (isScreenOn && !isPanelOpen && IslandBackdrop.isHomeForeground) {
                    toast("If $label didn't open, enable 'Display pop-up windows while running in background' in MIUI setup.")
                }
            }
            pendingShortcutCheck = check
            handler.postDelayed(check, SHORTCUT_CHECK_MS)
        }
    }

    private fun openMediaApp() {
        val media = currentMedia ?: return
        val wasHome = IslandBackdrop.isHomeForeground
        closePanel(immediate = true)
        val sent = runCatching {
            media.sessionActivity?.send()
            media.sessionActivity != null
        }.getOrDefault(false)
        if (!sent) {
            val fallback = packageManager.getLaunchIntentForPackage(media.packageName)
            if (fallback != null) {
                openShortcut(arrayOf(fallback), "media app")
            } else {
                toast("Can't open media app")
            }
        } else if (wasHome) {
            cancelPendingShortcutCheck()
            val check = Runnable {
                pendingShortcutCheck = null
                if (isScreenOn && !isPanelOpen && IslandBackdrop.isHomeForeground) {
                    toast("If media app didn't open, enable 'Display pop-up windows while running in background' in MIUI setup.")
                }
            }
            pendingShortcutCheck = check
            handler.postDelayed(check, SHORTCUT_CHECK_MS)
        }
    }

    private fun cancelPendingShortcutCheck() {
        pendingShortcutCheck?.let { handler.removeCallbacks(it) }
        pendingShortcutCheck = null
    }

    private fun computeTriggerY(): Int {
        val statusBar = InsetsHelper.statusBarHeightFallback(this)
        return IslandMath.overlayMarginTop(statusBar, cutoutTopPx, 0)
    }

    private fun removeTrigger() {
        val view = triggerView ?: return
        triggerView = null
        triggerParams = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun toast(message: String) {
        handler.post {
            runCatching { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
        }
    }

    private val panelCallbacks = object : ControlCenterPanelView.Callbacks {
        override fun onCloseRequested() = closePanel(immediate = false)

        override fun onClosedSettled() {
            removePanelWindow()
        }

        override fun onSettings() = openShortcut(SystemControls.settingsIntents(), "Settings")
        override fun onWifi() {
            val ok = controls?.toggleWifi() == true
            if (!ok) {
                toast("Wi-Fi toggle refused by system; opening panel.")
                openShortcut(SystemControls.wifiIntents(), "Wi-Fi panel")
            } else {
                handler.postDelayed({ refreshState() }, 250L)
            }
        }
        override fun onMobileData() = openShortcut(SystemControls.mobileDataIntents(), "Mobile data panel")
        override fun onHotspot() = openShortcut(SystemControls.hotspotIntents(), "Hotspot settings")
        override fun onAirplane() = openShortcut(SystemControls.airplaneIntents(), "Airplane mode settings")

        override fun onBluetooth() {
            when (controls?.toggleBluetooth() ?: ToggleResult.FAILED) {
                ToggleResult.OK -> {
                    handler.postDelayed({ refreshState() }, 250L)
                    handler.postDelayed({ refreshState() }, 900L)
                }
                ToggleResult.BUSY -> Unit
                ToggleResult.FAILED -> {
                    toast("Bluetooth toggle refused by system; opening settings.")
                    openShortcut(SystemControls.bluetoothIntents(), "Bluetooth settings")
                }
            }
        }

        override fun onRinger() {
            val hasDnd = ControlCenterPrefs.hasDndAccess(this@ControlCenterService)
            val ok = controls?.cycleRingerMode() == true
            if (!ok) {
                toast("Can't change ringer mode. Grant Do Not Disturb access in MIUI setup.")
            } else if (!hasDnd) {
                toast("Silent mode needs Do Not Disturb access in MIUI setup.")
            }
            refreshState()
        }

        override fun onDnd() {
            if (!ControlCenterPrefs.hasDndAccess(this@ControlCenterService)) {
                openShortcut(SystemControls.dndAccessIntents(packageName), "Do Not Disturb access")
                return
            }
            if (controls?.toggleDnd() != true) {
                toast("Can't toggle Do Not Disturb.")
            }
            refreshState()
        }

        override fun onTorch() {
            if (controls?.toggleTorch() != true) {
                toast("Flashlight unavailable or in use by another app.")
            }
            refreshState()
        }

        override fun onAutoRotate() {
            if (!ControlCenterPrefs.hasWriteSettings(this@ControlCenterService)) {
                openShortcut(SystemControls.writeSettingsIntents(packageName), "Modify system settings")
                return
            }
            if (controls?.toggleAutoRotate() != true) {
                toast("Can't toggle auto-rotate.")
            }
            refreshState()
        }

        override fun onLocation() = openShortcut(SystemControls.locationIntents(), "Location settings")
        override fun onDisplay() = openShortcut(SystemControls.displayIntents(), "Display settings")

        override fun onScreenshot() {
            closePanel(immediate = true)
            cancelPendingScreenshot()
            val task = Runnable {
                pendingScreenshot = null
                if (!ControlCenterAccessibilityService.performScreenshot()) {
                    toast("Couldn't take screenshot. Check Accessibility in MIUI setup.")
                }
            }
            pendingScreenshot = task
            handler.postDelayed(task, SCREENSHOT_DELAY_MS)
        }

        override fun onLockScreen() {
            closePanel(immediate = true)
            if (!ControlCenterAccessibilityService.performLockScreen()) {
                toast("Couldn't lock screen. Check Accessibility in MIUI setup.")
            }
        }

        override fun onCamera() = openShortcut(SystemControls.cameraIntents(), "Camera")
        override fun onCalculator() = openShortcut(SystemControls.calculatorIntents(this@ControlCenterService), "Calculator")

        override fun onBrightness(fraction: Float, commit: Boolean) {
            val ctrl = controls ?: return
            if (!ControlCenterPrefs.hasWriteSettings(this@ControlCenterService)) {
                if (commit) {
                    openShortcut(SystemControls.writeSettingsIntents(packageName), "Modify system settings")
                }
                return
            }
            val value = ControlCenterMath.fractionToBrightness(fraction, ctrl.brightnessMin, ctrl.brightnessMax)
            ctrl.setBrightness(value)
        }

        override fun onVolume(fraction: Float, commit: Boolean) {
            val ctrl = controls ?: return
            ctrl.setVolume(ControlCenterMath.fractionToVolume(fraction, ctrl.maxMusicVolume()))
        }

        override fun onVolumePanel() = openShortcut(SystemControls.volumePanelIntents(), "Volume panel")
        override fun onMediaOpen() = openMediaApp()
        override fun onMediaNotifAccess() = openShortcut(SystemControls.notificationAccessIntents(packageName), "Notification access")
        override fun onPrev() { mediaTracker?.skipToPrevious() }
        override fun onPlayPause() { mediaTracker?.togglePlayPause() }
        override fun onNext() { mediaTracker?.skipToNext() }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Control Center", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            }
        )
        val openSetup = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MiuiSetupActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Control Center active")
            .setContentText("Tap to manage permissions")
            .setContentIntent(openSetup)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        cancelPendingShortcutCheck()
        cancelPendingScreenshot()
        handler.removeCallbacks(closeTimeout)
        ControlCenterAccessibilityService.setPanelLostListener(null)
        closePanel(immediate = true)
        stopTimeTick()
        removeTrigger()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "lumen_control_center"
        private const val NOTIF_ID = 4102
        private const val SHORTCUT_CHECK_MS = 900L
        private const val CLOSE_TIMEOUT_MS = 600L
        private const val SCREENSHOT_DELAY_MS = 250L
        const val ACTION_OPEN_PANEL = "dev.orogin.lumenhome.OPEN_CONTROL_CENTER"

        fun openFromOverlay(context: Context) {
            runCatching {
                val app = context.applicationContext
                if (ControlCenterPrefs.isEnabled(app) && ControlCenterPrefs.hasOverlayPermission(app)) {
                    val intent = Intent(app, ControlCenterService::class.java).setAction(ACTION_OPEN_PANEL)
                    app.startForegroundService(intent)
                }
            }
        }

        fun syncState(context: Context) {
            runCatching {
                val app = context.applicationContext
                if (ControlCenterPrefs.isEnabled(app) && ControlCenterPrefs.hasOverlayPermission(app)) {
                    app.startForegroundService(Intent(app, ControlCenterService::class.java))
                } else {
                    stop(app)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                ControlCenterAccessibilityService.syncStrip()
                context.applicationContext.stopService(Intent(context.applicationContext, ControlCenterService::class.java))
            }
        }
    }
}
