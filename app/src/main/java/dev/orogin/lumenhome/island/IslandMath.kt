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

    const val DEFAULT_GLOW_COLOR = 0xFF4D9BFF.toInt()

    fun lerp(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction

    fun expandedWidthPx(screenWidthPx: Int, horizontalMarginPx: Int, maxWidthPx: Int): Int {
        val available = (screenWidthPx - 2 * maxOf(0, horizontalMarginPx)).coerceAtLeast(1)
        return minOf(available, maxOf(1, maxWidthPx))
    }

    fun formatTimeMs(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
        } else {
            "$minutes:${seconds.toString().padStart(2, '0')}"
        }
    }

    fun computeProgressPositionMs(
        positionMs: Long,
        updateTimeMs: Long,
        speed: Float,
        isPlaying: Boolean,
        durationMs: Long,
        nowMs: Long
    ): Long {
        val base = positionMs.coerceAtLeast(0L)
        val computed = if (isPlaying && updateTimeMs > 0L && nowMs > updateTimeMs) {
            val effectiveSpeed = if (speed > 0f) speed else 1f
            base + ((nowMs - updateTimeMs) * effectiveSpeed).toLong()
        } else {
            base
        }
        return if (durationMs > 0L) computed.coerceIn(0L, durationMs) else computed.coerceAtLeast(0L)
    }

    fun progressFraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /** Picks a saturated average accent from ARGB pixels for the soft card glow. */
    fun pickGlowColor(pixels: IntArray, fallback: Int = DEFAULT_GLOW_COLOR): Int {
        var satR = 0L
        var satG = 0L
        var satB = 0L
        var satWeight = 0L

        var allR = 0L
        var allG = 0L
        var allB = 0L
        var allCount = 0L

        for (c in pixels) {
            val a = (c ushr 24) and 0xFF
            if (a < 128) continue
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val maxC = maxOf(r, maxOf(g, b))
            val minC = minOf(r, minOf(g, b))
            val sat = maxC - minC

            if (maxC >= 40 && maxC <= 240) {
                allR += r
                allG += g
                allB += b
                allCount++
                if (sat >= 28) {
                    val w = sat.toLong()
                    satR += r * w
                    satG += g * w
                    satB += b * w
                    satWeight += w
                }
            }
        }

        val r: Int
        val g: Int
        val b: Int
        when {
            satWeight > 0L -> {
                r = (satR / satWeight).toInt().coerceIn(0, 255)
                g = (satG / satWeight).toInt().coerceIn(0, 255)
                b = (satB / satWeight).toInt().coerceIn(0, 255)
            }
            allCount > 0L -> {
                r = (allR / allCount).toInt().coerceIn(0, 255)
                g = (allG / allCount).toInt().coerceIn(0, 255)
                b = (allB / allCount).toInt().coerceIn(0, 255)
            }
            else -> return fallback
        }
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
