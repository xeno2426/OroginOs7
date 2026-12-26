package dev.orogin.lumenhome.core.diag

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameStatsTest {

    private val frameNs = 16_666_667L

    @Test
    fun steady60HzReports60Fps() {
        val stats = FrameStats()
        for (i in 0..120) stats.onFrame(1_000_000L + i * frameNs)
        assertEquals(60, stats.fps)
        assertEquals(167, stats.avgTenths)
        assertEquals(60, stats.sampleCount)
    }

    @Test
    fun droppedFrameShowsAsMax() {
        val stats = FrameStats()
        var t = 1_000_000L
        for (i in 0..40) {
            stats.onFrame(t)
            t += if (i == 5) frameNs * 2 else frameNs
        }
        assertEquals(333, stats.maxTenths)
    }

    @Test
    fun restartIgnoresThePausedGap() {
        val stats = FrameStats()
        stats.onFrame(1_000_000L)
        stats.onFrame(1_000_000L + frameNs)
        stats.restart()
        stats.onFrame(5_000_000_000L)
        stats.onFrame(5_000_000_000L + frameNs)
        assertEquals(2, stats.sampleCount)
        assertEquals(167, stats.sample(1))
    }
}
