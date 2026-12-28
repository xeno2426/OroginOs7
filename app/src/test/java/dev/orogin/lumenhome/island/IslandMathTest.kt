package dev.orogin.lumenhome.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandMathTest {

    @Test
    fun pillTopOffsetRespectsCutoutAndStatusBar() {
        assertEquals(64, IslandMath.pillTopOffset(statusBarHeight = 48, cutoutTop = 0, gapPx = 16))
        assertEquals(80, IslandMath.pillTopOffset(statusBarHeight = 48, cutoutTop = 64, gapPx = 16))
        assertEquals(16, IslandMath.pillTopOffset(statusBarHeight = -5, cutoutTop = 0, gapPx = 16))
    }

    @Test
    fun overlayMarginTopAvoidsDoubleStatusBarOffset() {
        assertEquals(16, IslandMath.overlayMarginTop(statusBarHeight = 48, cutoutTop = 48, gapPx = 16))
        assertEquals(16, IslandMath.overlayMarginTop(statusBarHeight = 48, cutoutTop = 0, gapPx = 16))
        assertEquals(32, IslandMath.overlayMarginTop(statusBarHeight = 48, cutoutTop = 64, gapPx = 16))
    }

    @Test
    fun playbackStateClassificationHandlesTransientStates() {
        assertTrue(IslandMath.isPlayingPlaybackState(3)) // PLAYING
        assertTrue(IslandMath.isPlayingPlaybackState(6)) // BUFFERING
        assertTrue(IslandMath.isPlayingPlaybackState(8)) // CONNECTING
        assertTrue(IslandMath.isPlayingPlaybackState(10)) // SKIPPING_TO_NEXT
        assertFalse(IslandMath.isPlayingPlaybackState(2)) // PAUSED
        assertTrue(IslandMath.isActivePlaybackState(2)) // PAUSED
        assertFalse(IslandMath.isActivePlaybackState(1)) // STOPPED
        assertFalse(IslandMath.isActivePlaybackState(0)) // NONE
        assertFalse(IslandMath.isActivePlaybackState(null))
    }

    @Test
    fun pauseExpiresAfterThirtySeconds() {
        assertFalse(IslandMath.isPauseExpired(isPlaying = true, pausedAtMs = 0L, nowMs = 99_000L))
        assertFalse(IslandMath.isPauseExpired(isPlaying = false, pausedAtMs = null, nowMs = 99_000L))
        assertFalse(IslandMath.isPauseExpired(isPlaying = false, pausedAtMs = 1_000L, nowMs = 30_999L))
        assertTrue(IslandMath.isPauseExpired(isPlaying = false, pausedAtMs = 1_000L, nowMs = 31_000L))
    }

    @Test
    fun shouldShowPillHonorsAllGuards() {
        fun show(
            enabled: Boolean = true,
            hasOverlay: Boolean = true,
            hasNotif: Boolean = true,
            screenOn: Boolean = true,
            landscape: Boolean = false,
            currentKey: String? = "app|song",
            dismissedKey: String? = null,
            playing: Boolean = true,
            pausedAtMs: Long? = null,
            nowMs: Long = 1_000L
        ) = IslandMath.shouldShowPill(
            enabled, hasOverlay, hasNotif, screenOn, landscape,
            currentKey, dismissedKey, playing, pausedAtMs, nowMs
        )

        assertTrue(show())
        assertFalse(show(enabled = false))
        assertFalse(show(hasOverlay = false))
        assertFalse(show(hasNotif = false))
        assertFalse(show(screenOn = false))
        assertFalse(show(landscape = true))
        assertFalse(show(currentKey = null))
        assertFalse(show(dismissedKey = "app|song"))
        assertTrue(show(currentKey = "app|next", dismissedKey = "app|song"))
        assertTrue(show(playing = false, pausedAtMs = 1_000L, nowMs = 20_000L))
        assertFalse(show(playing = false, pausedAtMs = 1_000L, nowMs = 31_000L))
        assertTrue(show(playing = false, pausedAtMs = 50_000L, nowMs = 50_000L))
    }

    @Test
    fun shouldShowPullHandleHonorsTenMinutePauseLimit() {
        fun showHandle(
            enabled: Boolean = true,
            hasOverlay: Boolean = true,
            hasNotif: Boolean = true,
            screenOn: Boolean = true,
            landscape: Boolean = false,
            hasMedia: Boolean = true,
            isPillShown: Boolean = false,
            playing: Boolean = false,
            pauseSinceMs: Long? = 1_000L,
            nowMs: Long = 60_000L
        ) = IslandMath.shouldShowPullHandle(
            enabled, hasOverlay, hasNotif, screenOn, landscape,
            hasMedia, isPillShown, playing, pauseSinceMs, nowMs
        )

        assertTrue(showHandle())
        assertTrue(showHandle(playing = true, pauseSinceMs = null)) // dismissed while playing
        assertFalse(showHandle(isPillShown = true))
        assertFalse(showHandle(hasMedia = false))
        assertFalse(showHandle(landscape = true))
        assertFalse(showHandle(screenOn = false))
        assertFalse(showHandle(enabled = false))
        assertFalse(showHandle(hasOverlay = false))
        assertFalse(showHandle(hasNotif = false))
        assertTrue(showHandle(pauseSinceMs = 1_000L, nowMs = 600_999L))
        assertFalse(showHandle(pauseSinceMs = 1_000L, nowMs = 601_000L))
    }

    @Test
    fun recordHideReasonKeepsLastFiveAndCollapsesConsecutive() {
        var log = ""
        log = IslandMath.recordHideReason(log, "10:00:01", "r1")
        log = IslandMath.recordHideReason(log, "10:00:02", "r1")
        assertEquals("10:00:02 r1", log)
        log = IslandMath.recordHideReason(log, "10:00:03", "r2")
        log = IslandMath.recordHideReason(log, "10:00:04", "r3")
        log = IslandMath.recordHideReason(log, "10:00:05", "r4")
        log = IslandMath.recordHideReason(log, "10:00:06", "r5")
        log = IslandMath.recordHideReason(log, "10:00:07", "r6")
        assertEquals(
            "10:00:07 r6\n10:00:06 r5\n10:00:05 r4\n10:00:04 r3\n10:00:03 r2",
            log
        )
    }

    @Test
    fun formatTimeMsHandlesNegativeMinutesAndHours() {
        assertEquals("0:00", IslandMath.formatTimeMs(-5_000L))
        assertEquals("0:07", IslandMath.formatTimeMs(7_400L))
        assertEquals("3:05", IslandMath.formatTimeMs(185_000L))
        assertEquals("1:02:03", IslandMath.formatTimeMs(3_723_000L))
    }

    @Test
    fun computeProgressPositionInterpolatesAndClamps() {
        assertEquals(
            15_000L,
            IslandMath.computeProgressPositionMs(
                positionMs = 10_000L,
                updateTimeMs = 1_000L,
                speed = 1f,
                isPlaying = true,
                durationMs = 60_000L,
                nowMs = 6_000L
            )
        )
        assertEquals(
            10_000L,
            IslandMath.computeProgressPositionMs(
                positionMs = 10_000L,
                updateTimeMs = 1_000L,
                speed = 1f,
                isPlaying = false,
                durationMs = 60_000L,
                nowMs = 20_000L
            )
        )
        assertEquals(
            60_000L,
            IslandMath.computeProgressPositionMs(
                positionMs = 55_000L,
                updateTimeMs = 1_000L,
                speed = 2f,
                isPlaying = true,
                durationMs = 60_000L,
                nowMs = 10_000L
            )
        )
        assertEquals(0.25f, IslandMath.progressFraction(15_000L, 60_000L), 0.001f)
        assertEquals(0f, IslandMath.progressFraction(15_000L, 0L), 0.001f)
    }

    @Test
    fun expandedWidthAndLerpRespectBounds() {
        assertEquals(672, IslandMath.expandedWidthPx(screenWidthPx = 720, horizontalMarginPx = 24, maxWidthPx = 720))
        assertEquals(720, IslandMath.expandedWidthPx(screenWidthPx = 1080, horizontalMarginPx = 24, maxWidthPx = 720))
        assertEquals(50f, IslandMath.lerp(0f, 100f, 0.5f), 0.001f)
        assertEquals(103f, IslandMath.lerp(0f, 100f, 1.03f), 0.001f)
    }

    @Test
    fun pickGlowColorPrefersSaturatedAndFallsBackSafely() {
        assertEquals(IslandMath.DEFAULT_GLOW_COLOR, IslandMath.pickGlowColor(intArrayOf()))
        assertEquals(
            IslandMath.DEFAULT_GLOW_COLOR,
            IslandMath.pickGlowColor(intArrayOf(0x00FF0000, 0xFF000000.toInt(), 0xFFFFFFFF.toInt()))
        )
        val pixels = intArrayOf(
            0xFF808080.toInt(),
            0xFF808080.toInt(),
            0xFFDC3C3C.toInt(),
            0xFFDC3C3C.toInt()
        )
        assertEquals(0xFFDC3C3C.toInt(), IslandMath.pickGlowColor(pixels))
    }
}
