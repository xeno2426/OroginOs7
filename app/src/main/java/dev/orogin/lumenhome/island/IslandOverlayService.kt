package dev.orogin.lumenhome.island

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
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import dev.orogin.lumenhome.R
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.core.ui.Tokens
import dev.orogin.lumenhome.launcher.MiuiSetupActivity

/**
 * Foreground overlay service hosting the compact media pill below the status bar.
 * Removes the overlay window whenever hidden (landscape, screen off, paused >30s, dismissed, or permission loss).
 */
class IslandOverlayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var pillView: IslandPillView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var mediaTracker: MediaTracker? = null

    private var currentState: MediaState? = null
    private var lastTrackKey: String? = null
    private var dismissedKey: String? = null
    private var pausedAtMs: Long? = null
    private var isScreenOn = true
    private var isLandscape = false
    private var cutoutTopPx = 0
    private var receiverRegistered = false

    private val pauseExpire = Runnable { refreshOverlay() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    handler.removeCallbacks(pauseExpire)
                    refreshOverlay()
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    refreshOverlay()
                }
                Intent.ACTION_USER_PRESENT -> {
                    isScreenOn = true
                    val media = currentState
                    if (media != null && !media.isPlaying && media.trackKey != dismissedKey) {
                        schedulePauseTimer(SystemClock.elapsedRealtime())
                    }
                    refreshOverlay()
                }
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
        if (!canRun()) {
            stopSelf()
            return
        }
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

        mediaTracker = MediaTracker(this) { state -> onMediaChanged(state) }
        mediaTracker?.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!canRun()) {
            removePillWindow()
            stopSelf()
            return START_NOT_STICKY
        }
        mediaTracker?.refreshSessions()
        refreshOverlay()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        updateWindowPosition()
        refreshOverlay()
    }

    private fun onMediaChanged(next: MediaState?) {
        val prev = currentState
        currentState = next
        val now = SystemClock.elapsedRealtime()
        if (next == null) {
            lastTrackKey = null
            dismissedKey = null
            pausedAtMs = null
            handler.removeCallbacks(pauseExpire)
        } else {
            if (next.trackKey != lastTrackKey) {
                lastTrackKey = next.trackKey
                dismissedKey = null
                pausedAtMs = null
                handler.removeCallbacks(pauseExpire)
            }
            if (next.isPlaying) {
                pausedAtMs = null
                handler.removeCallbacks(pauseExpire)
            } else if (prev?.isPlaying == true || pausedAtMs == null) {
                schedulePauseTimer(now)
            }
        }
        refreshOverlay()
    }

    private fun schedulePauseTimer(nowMs: Long) {
        pausedAtMs = nowMs
        handler.removeCallbacks(pauseExpire)
        handler.postDelayed(pauseExpire, IslandMath.PAUSE_AUTO_HIDE_MS)
    }

    private fun refreshOverlay() {
        val enabled = IslandPrefs.isEnabled(this)
        val hasOverlay = IslandPrefs.hasOverlayPermission(this)
        val hasNotif = IslandPrefs.hasNotificationAccess(this)
        if (!enabled || !hasOverlay || !hasNotif) {
            removePillWindow()
            stopSelf()
            return
        }
        val media = currentState
        val show = IslandMath.shouldShowPill(
            enabled = enabled,
            hasOverlay = hasOverlay,
            hasNotificationAccess = hasNotif,
            isScreenOn = isScreenOn,
            isLandscape = isLandscape,
            currentKey = media?.trackKey,
            dismissedKey = dismissedKey,
            isPlaying = media?.isPlaying == true,
            pausedAtMs = pausedAtMs,
            nowMs = SystemClock.elapsedRealtime()
        )
        if (!show || media == null) {
            removePillWindow()
            return
        }
        showOrUpdatePill(media)
    }

    private fun showOrUpdatePill(media: MediaState) {
        val wm = windowManager ?: return
        val existing = pillView
        if (existing != null) {
            runCatching { existing.bind(media) }
            updateWindowPosition()
            return
        }
        val pill = IslandPillView(
            this,
            onOpen = { currentState?.let(::openMediaApp) },
            onDismiss = {
                currentState?.let {
                    dismissedKey = it.trackKey
                    handler.removeCallbacks(pauseExpire)
                    removePillWindow()
                }
            },
            onCutoutTop = { top ->
                if (top != cutoutTopPx) {
                    cutoutTopPx = top
                    updateWindowPosition()
                }
            }
        )
        pill.bind(media)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            Tokens.dpPx(this, 34f),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = computeOverlayY()
        }
        runCatching {
            wm.addView(pill, params)
            pillView = pill
            layoutParams = params
        }.onFailure {
            removePillWindow()
            stopSelf()
        }
    }

    private fun updateWindowPosition() {
        val pill = pillView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val nextY = computeOverlayY()
        if (params.y != nextY) {
            params.y = nextY
            runCatching { wm.updateViewLayout(pill, params) }
        }
    }

    private fun computeOverlayY(): Int {
        val statusBar = InsetsHelper.statusBarHeightFallback(this)
        val gap = Tokens.dpPx(this, 8f)
        return IslandMath.overlayMarginTop(statusBar, cutoutTopPx, gap)
    }

    private fun removePillWindow() {
        val view = pillView ?: return
        pillView = null
        layoutParams = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun openMediaApp(media: MediaState) {
        val sent = runCatching {
            media.sessionActivity?.send()
            media.sessionActivity != null
        }.getOrDefault(false)
        if (!sent) {
            runCatching {
                packageManager.getLaunchIntentForPackage(media.packageName)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?.let { startActivity(it) }
            }
        }
    }

    private fun canRun(): Boolean =
        IslandPrefs.isEnabled(this) &&
            IslandPrefs.hasOverlayPermission(this) &&
            IslandPrefs.hasNotificationAccess(this)

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Island", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            }
        )
        val openSetup = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MiuiSetupActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Island active")
            .setContentText("Tap to manage permissions")
            .setContentIntent(openSetup)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(pauseExpire)
        runCatching { mediaTracker?.stop() }
        mediaTracker = null
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        removePillWindow()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "lumen_island"
        private const val NOTIF_ID = 4101

        fun syncState(context: Context) {
            runCatching {
                val app = context.applicationContext
                if (IslandPrefs.isEnabled(app) &&
                    IslandPrefs.hasOverlayPermission(app) &&
                    IslandPrefs.hasNotificationAccess(app)
                ) {
                    app.startForegroundService(Intent(app, IslandOverlayService::class.java))
                } else {
                    stop(app)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(Intent(context.applicationContext, IslandOverlayService::class.java))
            }
        }
    }
}
