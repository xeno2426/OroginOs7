package dev.orogin.lumenhome.island

/** Pure-Kotlin positioning, playback state, hide-reason history, and visibility rules for the Island. */
object IslandMath {
    const val PAUSE_AUTO_HIDE_MS = 30_000L
    const val PULL_HANDLE_PAUSE_EXPIRY_MS = 600_000L
    const val MAX_HIDE_REASONS = 5

    // PlaybackState constants kept as ints so this class stays pure Kotlin for unit tests.
    private const val STATE_PAUSED = 2
    private const val STATE_PLAYING = 3
    private const val STATE_FAST_FORWARDING = 4
    private const val STATE_REWINDING = 5
    private const val STATE_BUFFERING = 6
    private const val STATE_CONNECTING = 8
    private const val STATE_SKIPPING_TO_PREVIOUS = 9
    private const val STATE_SKIPPING_TO_NEXT = 10
    private const val STATE_SKIPPING_TO_QUEUE_ITEM = 11

    fun isPlayingPlaybackState(state: Int?): Boolean = when (state) {
        STATE_PLAYING,
        STATE_BUFFERING,
        STATE_CONNECTING,
        STATE_FAST_FORWARDING,
        STATE_REWINDING,
        STATE_SKIPPING_TO_PREVIOUS,
        STATE_SKIPPING_TO_NEXT,
        STATE_SKIPPING_TO_QUEUE_ITEM -> true
        else -> false
    }

    fun isActivePlaybackState(state: Int?): Boolean =
        isPlayingPlaybackState(state) || state == STATE_PAUSED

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

    fun shouldShowPullHandle(
        enabled: Boolean,
        hasOverlay: Boolean,
        hasNotificationAccess: Boolean,
        isScreenOn: Boolean,
        isLandscape: Boolean,
        hasMedia: Boolean,
        isPillShown: Boolean,
        isPlaying: Boolean,
        pauseSinceMs: Long?,
        nowMs: Long
    ): Boolean {
        if (!enabled || !hasOverlay || !hasNotificationAccess) return false
        if (!isScreenOn || isLandscape) return false
        if (!hasMedia || isPillShown) return false
        return !isPauseExpired(isPlaying, pauseSinceMs, nowMs, PULL_HANDLE_PAUSE_EXPIRY_MS)
    }

    /** Keeps up to [max] technical hide reasons newest-first, collapsing consecutive identical codes. */
    fun recordHideReason(
        existing: String,
        time: String,
        code: String,
        max: Int = MAX_HIDE_REASONS
    ): String {
        val clean = code.replace('\n', ' ').trim().ifEmpty { return existing }
        val lines = existing.lineSequence().filter { it.isNotBlank() }.toMutableList()
        val entry = "$time $clean"
        if (lines.isNotEmpty() && lines[0].substringAfter(' ', "") == clean) {
            lines[0] = entry
        } else {
            lines.add(0, entry)
        }
        return lines.take(max).joinToString("\n")
    }
}
