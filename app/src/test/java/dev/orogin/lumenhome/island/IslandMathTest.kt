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
        // Unlock resets pausedAtMs to nowMs so paused pill reappears.
        assertTrue(show(playing = false, pausedAtMs = 50_000L, nowMs = 50_000L))
    }
}
