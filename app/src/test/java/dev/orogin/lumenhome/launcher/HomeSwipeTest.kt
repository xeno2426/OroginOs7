package dev.orogin.lumenhome.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSwipeTest {

    @Test
    fun classifiesVerticalSwipesAndIgnoresSmallOrDiagonalDrags() {
        val threshold = 96f // 48dp at 2.0 density
        assertEquals(HomeSwipe.Direction.NONE, HomeSwipe.classify(dx = 0f, dy = 0f, thresholdPx = threshold))
        assertEquals(HomeSwipe.Direction.NONE, HomeSwipe.classify(dx = 0f, dy = 96f, thresholdPx = threshold))
        assertEquals(HomeSwipe.Direction.NONE, HomeSwipe.classify(dx = 0f, dy = -96f, thresholdPx = threshold))
        assertEquals(HomeSwipe.Direction.NONE, HomeSwipe.classify(dx = 120f, dy = 110f, thresholdPx = threshold))
        assertEquals(HomeSwipe.Direction.NONE, HomeSwipe.classify(dx = -130f, dy = -120f, thresholdPx = threshold))
        assertEquals(HomeSwipe.Direction.NONE, HomeSwipe.classify(dx = 0f, dy = 200f, thresholdPx = 0f))

        assertEquals(HomeSwipe.Direction.DOWN, HomeSwipe.classify(dx = 12f, dy = 100f, thresholdPx = threshold))
        assertEquals(HomeSwipe.Direction.UP, HomeSwipe.classify(dx = -20f, dy = -120f, thresholdPx = threshold))
    }
}
