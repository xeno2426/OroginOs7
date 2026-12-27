package dev.orogin.lumenhome.island

/** Pure-Kotlin positioning and visibility rules for the compact Island pill. */
object IslandMath {
    const val PAUSE_AUTO_HIDE_MS = 30_000L

    fun pillTopOffset(statusBarHeight: Int, cutoutTop: Int, gapPx: Int): Int =
        maxOf(0, maxOf(statusBarHeight, cutoutTop)) + maxOf(0, gapPx)

    /** Top offset relative to an overlay window positioned below the status bar. */
    fun overlayMarginTop(statusBarHeight: Int, cutoutTop: Int, gapPx: Int): Int =
        maxOf(0, cutoutTop - maxOf(0, statusBarHeight)) + maxOf(0, gapPx)

    fun isPauseExpired(
        isPlaying: Boolean,
        pausedAtMs: Long?,
        nowMs: Long,
        timeoutMs: Long = PAUSE_AUTO_HIDE_MS
    ): Boolean = !isPlaying && pausedAtMs != null && nowMs - pausedAtMs >= timeoutMs

    fun shouldShowPill(
        enabled: Boolean,
        hasOverlay: Boolean,
        hasNotificationAccess: Boolean,
        isScreenOn: Boolean,
        isLandscape: Boolean,
        currentKey: String?,
        dismissedKey: String?,
        isPlaying: Boolean,
        pausedAtMs: Long?,
        nowMs: Long
    ): Boolean {
        if (!enabled || !hasOverlay || !hasNotificationAccess) return false
        if (!isScreenOn || isLandscape) return false
        if (currentKey.isNullOrEmpty() || currentKey == dismissedKey) return false
        return !isPauseExpired(isPlaying, pausedAtMs, nowMs)
    }
}
