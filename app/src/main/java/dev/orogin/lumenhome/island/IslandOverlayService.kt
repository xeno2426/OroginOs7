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
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import dev.orogin.lumenhome.R
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.core.ui.Tokens
import dev.orogin.lumenhome.launcher.MiuiSetupActivity
import kotlin.math.abs

/**
 * Foreground overlay service hosting the Liquid Glass Island capsule 6dp below the status bar
 * (compact pill <-> expanded media card) and an invisible 120dp x 24dp swipe-down strip when hidden.
 * Removes all overlay windows whenever hidden (landscape, screen off, no media, paused >10m, or permission loss).
 */
class IslandOverlayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var pillView: IslandPillView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var pullHandleView: View? = null
    private var pullHandleParams: WindowManager.LayoutParams? = null
    private var mediaTracker: MediaTracker? = null

    private var currentState: MediaState? = null
    private var currentArt: MediaArt? = null
    private var lastTrackKey: String? = null
    private var dismissedKey: String? = null
    private var pillPausedAtMs: Long? = null
    private var pauseSinceMs: Long? = null
    private var lastMediaReason: String = "media_null"
    private var isScreenOn = true
    private var isLandscape = false
    private var isExpanded = false
    private var cutoutTopPx = 0
    private var receiverRegistered = false
    private var wasPillShown = false

    private val pauseExpire = Runnable { refreshOverlay("pause_timeout") }
    private val pullExpire = Runnable { refreshOverlay("pull_pause_10m") }
    private val progressTick = object : Runnable {
        override fun run() {
            if (!isExpanded || !isScreenOn || isLandscape || currentState?.isPlaying != true) return
            pillView?.updateProgress(SystemClock.elapsedRealtime())
            handler.postDelayed(this, PROGRESS_TICK_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    isExpanded = false
                    stopProgressTick()
                    handler.removeCallbacks(pauseExpire)
                    handler.removeCallbacks(pullExpire)
                    pillView?.cancelAnimations()
                    refreshOverlay("screen_off")
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    rescheduleTimersOnWake(resetPillTimer = false)
                    refreshOverlay(null)
                }
                Intent.ACTION_USER_PRESENT -> {
                    isScreenOn = true
                    rescheduleTimersOnWake(resetPillTimer = true)
                    refreshOverlay(null)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { startForeground(NOTIF_ID, buildNotification()) }
            .onFailure {
                IslandPrefs.addHideReason(this, "start_fg_err:${it.javaClass.simpleName}")
                stopSelf()
                return
            }
        val missing = missingRequirement()
        if (missing != null) {
            IslandPrefs.addHideReason(this, missing)
            stopSelf()
            return
        }
        windowManager = runCatching { getSystemService(WindowManager::class.java) }.getOrNull()
        isScreenOn = runCatching { getSystemService(PowerManager::class.java)?.isInteractive != false }.getOrDefault(true)
        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        IslandBackdrop.setListener {
            handler.post { pillView?.invalidate() }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        receiverRegistered = runCatching {
            registerReceiver(screenReceiver, filter)
            true
        }.getOrDefault(false)

        mediaTracker = MediaTracker(
            this,
            onChanged = { state -> onMediaChanged(state) },
            onReason = { reason ->
                lastMediaReason = reason
                if (currentState == null || wasPillShown) IslandPrefs.addHideReason(this, reason)
            },
            onArtChanged = { art ->
                currentArt = art
                pillView?.bindArt(art)
            }
        )
        mediaTracker?.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val missing = missingRequirement()
        if (missing != null) {
            IslandPrefs.addHideReason(this, missing)
            removeAllWindows()
            stopSelf()
            return START_NOT_STICKY
        }
        mediaTracker?.refreshSessions()
        refreshOverlay(null)
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape) {
            isExpanded = false
            stopProgressTick()
            pillView?.cancelAnimations()
        }
        updateWindowPositions()
        refreshOverlay(if (isLandscape) "landscape" else null)
    }

    private fun onMediaChanged(next: MediaState?) {
        val prev = currentState
        currentState = next
        val now = SystemClock.elapsedRealtime()
        if (next == null) {
            lastTrackKey = null
            dismissedKey = null
            pillPausedAtMs = null
            pauseSinceMs = null
            isExpanded = false
            currentArt = null
            stopProgressTick()
            cancelTimers()
            pillView?.cancelAnimations()
        } else {
            if (next.trackKey != lastTrackKey) {
                lastTrackKey = next.trackKey
                dismissedKey = null
                pillPausedAtMs = null
                pauseSinceMs = null
                cancelTimers()
                currentArt = mediaTracker?.currentArtFor(next.trackKey)
            }
            if (next.isPlaying) {
                pillPausedAtMs = null
                pauseSinceMs = null
                cancelTimers()
                syncProgressTick()
            } else {
                stopProgressTick()
                if (prev?.isPlaying == true || pauseSinceMs == null) {
                    pauseSinceMs = now
                    schedulePullExpiryTimer(IslandMath.PULL_HANDLE_PAUSE_EXPIRY_MS)
                    if (!isExpanded) {
                        schedulePillPauseTimer(now)
                    } else {
                        pillPausedAtMs = null
                        handler.removeCallbacks(pauseExpire)
                    }
                }
            }
        }
        refreshOverlay(if (next == null) lastMediaReason else null)
    }

    private fun rescheduleTimersOnWake(resetPillTimer: Boolean) {
        val media = currentState ?: return
        if (media.isPlaying) {
            syncProgressTick()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val pausedSince = pauseSinceMs ?: now.also { pauseSinceMs = it }
        if (IslandMath.isPauseExpired(false, pausedSince, now, IslandMath.PULL_HANDLE_PAUSE_EXPIRY_MS)) {
            handler.removeCallbacks(pauseExpire)
            handler.removeCallbacks(pullExpire)
            return
        }
        val remainingPull = (IslandMath.PULL_HANDLE_PAUSE_EXPIRY_MS - (now - pausedSince)).coerceAtLeast(1L)
        schedulePullExpiryTimer(remainingPull)
        if (resetPillTimer && media.trackKey != dismissedKey && !isExpanded) {
            schedulePillPauseTimer(now)
        }
    }

    private fun schedulePillPauseTimer(nowMs: Long) {
        pillPausedAtMs = nowMs
        handler.removeCallbacks(pauseExpire)
        handler.postDelayed(pauseExpire, IslandMath.PAUSE_AUTO_HIDE_MS)
    }

    private fun schedulePullExpiryTimer(delayMs: Long) {
        handler.removeCallbacks(pullExpire)
        handler.postDelayed(pullExpire, delayMs)
    }

    private fun cancelTimers() {
        handler.removeCallbacks(pauseExpire)
        handler.removeCallbacks(pullExpire)
    }

    private fun syncProgressTick() {
        stopProgressTick()
        if (isExpanded && isScreenOn && !isLandscape && currentState?.isPlaying == true) {
            pillView?.updateProgress(SystemClock.elapsedRealtime())
            handler.postDelayed(progressTick, PROGRESS_TICK_MS)
        }
    }

    private fun stopProgressTick() {
        handler.removeCallbacks(progressTick)
    }

    private fun refreshOverlay(explicitReason: String?) {
        val enabled = IslandPrefs.isEnabled(this)
        val hasOverlay = IslandPrefs.hasOverlayPermission(this)
        val hasNotif = IslandPrefs.hasNotificationAccess(this)
        if (!enabled || !hasOverlay || !hasNotif) {
            val reason = when {
                !enabled -> "disabled"
                !hasOverlay -> "perm_overlay"
                else -> "perm_notif"
            }
            IslandPrefs.addHideReason(this, reason)
            isExpanded = false
            stopProgressTick()
            removeAllWindows()
            wasPillShown = false
            stopSelf()
            return
        }
        val media = currentState
        val now = SystemClock.elapsedRealtime()
        val showPill = IslandMath.shouldShowPill(
            enabled = enabled,
            hasOverlay = hasOverlay,
            hasNotificationAccess = hasNotif,
            isScreenOn = isScreenOn,
            isLandscape = isLandscape,
            currentKey = media?.trackKey,
            dismissedKey = dismissedKey,
            isPlaying = media?.isPlaying == true,
            pausedAtMs = if (isExpanded) null else pillPausedAtMs,
            nowMs = now
        )
        if (showPill && media != null) {
            removePullHandle()
            showOrUpdatePill(media)
            wasPillShown = true
            return
        }

        isExpanded = false
        stopProgressTick()
        val hideReason = explicitReason ?: computeHideReason(media, now)
        if (wasPillShown || (explicitReason != null && explicitReason != "pull_pause_10m")) {
            IslandPrefs.addHideReason(this, hideReason)
        } else if (explicitReason == "pull_pause_10m") {
            IslandPrefs.addHideReason(this, explicitReason)
        }
        removePillWindow()
        wasPillShown = false

        val showHandle = IslandMath.shouldShowPullHandle(
            enabled = enabled,
            hasOverlay = hasOverlay,
            hasNotificationAccess = hasNotif,
            isScreenOn = isScreenOn,
            isLandscape = isLandscape,
            hasMedia = media != null,
            isPillShown = false,
            isPlaying = media?.isPlaying == true,
            pauseSinceMs = pauseSinceMs,
            nowMs = now
        )
        if (showHandle) {
            showOrUpdatePullHandle()
        } else {
            removePullHandle()
        }
    }

    private fun computeHideReason(media: MediaState?, now: Long): String = when {
        !isScreenOn -> "screen_off"
        isLandscape -> "landscape"
        media == null -> lastMediaReason
        media.trackKey == dismissedKey -> "user_dismiss"
        IslandMath.isPauseExpired(media.isPlaying, pauseSinceMs, now, IslandMath.PULL_HANDLE_PAUSE_EXPIRY_MS) -> "pull_pause_10m"
        IslandMath.isPauseExpired(media.isPlaying, pillPausedAtMs, now) -> "pause_timeout"
        else -> "hidden"
    }

    private fun expandedWidthPx(): Int {
        val screenW = resources.displayMetrics.widthPixels
        return IslandMath.expandedWidthPx(screenW, Tokens.dpPx(this, 12f), Tokens.dpPx(this, 360f))
    }

    private fun showOrUpdatePill(media: MediaState) {
        val wm = windowManager ?: return
        val existing = pillView
        if (existing != null) {
            runCatching {
                existing.bind(media)
                existing.bindArt(currentArt?.takeIf { it.trackKey == media.trackKey })
            }
            updateWindowPositions()
            return
        }
        val pill = IslandPillView(
            context = this,
            expandedWidthPx = expandedWidthPx(),
            onOpen = { currentState?.let(::openMediaApp) },
            onDismiss = {
                currentState?.let {
                    isExpanded = false
                    stopProgressTick()
                    dismissedKey = it.trackKey
                    handler.removeCallbacks(pauseExpire)
                    refreshOverlay("user_dismiss")
                }
            },
            onExpandRequest = { expandPill() },
            onCollapseRequest = { collapsePill() },
            onCollapsedSettled = {
                if (!isExpanded) applyCompactWindowLayout()
            },
            onPrev = { mediaTracker?.skipToPrevious() },
            onPlayPause = { mediaTracker?.togglePlayPause() },
            onNext = { mediaTracker?.skipToNext() },
            onCutoutTop = { top ->
                if (top != cutoutTopPx) {
                    cutoutTopPx = top
                    updateWindowPositions()
                }
            }
        )
        pill.bind(media)
        pill.bindArt(currentArt?.takeIf { it.trackKey == media.trackKey })
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            pill.compactHeightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            COMPACT_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = computePillY()
        }
        runCatching {
            wm.addView(pill, params)
            pillView = pill
            layoutParams = params
        }.onFailure {
            IslandPrefs.addHideReason(this, "add_view_err:${it.javaClass.simpleName}")
            removeAllWindows()
            stopSelf()
        }
    }

    private fun expandPill() {
        val wm = windowManager ?: return
        val pill = pillView ?: return
        val params = layoutParams ?: return
        if (currentState == null || !isScreenOn || isLandscape) return
        isExpanded = true
        // Hold off the 30s pause auto-hide while the user is viewing the expanded card.
        pillPausedAtMs = null
        handler.removeCallbacks(pauseExpire)
        val screenW = resources.displayMetrics.widthPixels
        params.width = minOf(screenW, expandedWidthPx() + Tokens.dpPx(this, 12f))
        params.height = pill.expandedHeightPx + Tokens.dpPx(this, 8f)
        params.flags = EXPANDED_FLAGS
        params.y = computePillY()
        runCatching { wm.updateViewLayout(pill, params) }
            .onFailure {
                IslandPrefs.addHideReason(this, "expand_err:${it.javaClass.simpleName}")
                isExpanded = false
                return
            }
        pill.setExpanded(true)
        syncProgressTick()
    }

    private fun collapsePill() {
        val pill = pillView ?: return
        if (!isExpanded) return
        isExpanded = false
        stopProgressTick()
        val media = currentState
        if (media != null && !media.isPlaying) {
            schedulePillPauseTimer(SystemClock.elapsedRealtime())
        }
        pill.setExpanded(false)
    }

    private fun applyCompactWindowLayout() {
        val wm = windowManager ?: return
        val pill = pillView ?: return
        val params = layoutParams ?: return
        params.width = WindowManager.LayoutParams.WRAP_CONTENT
        params.height = pill.compactHeightPx
        params.flags = COMPACT_FLAGS
        params.y = computePillY()
        runCatching { wm.updateViewLayout(pill, params) }
    }

    private fun showOrUpdatePullHandle() {
        val wm = windowManager ?: return
        if (pullHandleView != null) {
            updateWindowPositions()
            return
        }
        val pullThreshold = Tokens.dp(this, 16f)
        var downX = 0f
        var downY = 0f
        var triggered = false
        val handle = View(this).apply {
            isForceDarkAllowed = false
            setBackgroundColor(Color.TRANSPARENT)
            setOnApplyWindowInsetsListener { _, insets ->
                val top = insets.displayCutout?.safeInsetTop ?: 0
                if (top != cutoutTopPx) {
                    cutoutTopPx = top
                    updateWindowPositions()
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
                            restorePillFromHandle()
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!triggered) performClick()
                    }
                }
                true
            }
        }
        val params = WindowManager.LayoutParams(
            Tokens.dpPx(this, 120f),
            Tokens.dpPx(this, 24f),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            COMPACT_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = computeHandleY()
        }
        runCatching {
            wm.addView(handle, params)
            pullHandleView = handle
            pullHandleParams = params
        }.onFailure {
            IslandPrefs.addHideReason(this, "handle_err:${it.javaClass.simpleName}")
            removePullHandle()
        }
    }

    private fun restorePillFromHandle() {
        val media = currentState ?: return
        dismissedKey = null
        val now = SystemClock.elapsedRealtime()
        if (!media.isPlaying) {
            schedulePillPauseTimer(now)
        }
        refreshOverlay(null)
    }

    private fun updateWindowPositions() {
        val wm = windowManager ?: return
        val pill = pillView
        val pParams = layoutParams
        if (pill != null && pParams != null) {
            val nextY = computePillY()
            if (pParams.y != nextY) {
                pParams.y = nextY
                runCatching { wm.updateViewLayout(pill, pParams) }
            }
        }
        val handle = pullHandleView
        val hParams = pullHandleParams
        if (handle != null && hParams != null) {
            val nextY = computeHandleY()
            if (hParams.y != nextY) {
                hParams.y = nextY
                runCatching { wm.updateViewLayout(handle, hParams) }
            }
        }
    }

    private fun computePillY(): Int {
        val statusBar = InsetsHelper.statusBarHeightFallback(this)
        return IslandMath.overlayMarginTop(statusBar, cutoutTopPx, Tokens.dpPx(this, 6f))
    }

    private fun computeHandleY(): Int {
        val statusBar = InsetsHelper.statusBarHeightFallback(this)
        return IslandMath.overlayMarginTop(statusBar, cutoutTopPx, 0)
    }

    private fun removePillWindow() {
        val view = pillView ?: return
        view.cancelAnimations()
        pillView = null
        layoutParams = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun removePullHandle() {
        val view = pullHandleView ?: return
        pullHandleView = null
        pullHandleParams = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun removeAllWindows() {
        removePillWindow()
        removePullHandle()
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

    private fun missingRequirement(): String? = when {
        !IslandPrefs.isEnabled(this) -> "disabled"
        !IslandPrefs.hasOverlayPermission(this) -> "perm_overlay"
        !IslandPrefs.hasNotificationAccess(this) -> "perm_notif"
        else -> null
    }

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
        if (wasPillShown) IslandPrefs.addHideReason(this, "service_destroy")
        IslandBackdrop.setListener(null)
        isExpanded = false
        stopProgressTick()
        cancelTimers()
        runCatching { mediaTracker?.stop() }
        mediaTracker = null
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        removeAllWindows()
        wasPillShown = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "lumen_island"
        private const val NOTIF_ID = 4101
        private const val PROGRESS_TICK_MS = 1_000L
        private const val COMPACT_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        private const val EXPANDED_FLAGS =
            COMPACT_FLAGS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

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
