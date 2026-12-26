package dev.orogin.lumenhome.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {
    @Test
    fun ranksMatches() {
        assertEquals(0, matchRank("Chrome", "chr"))
        assertEquals(1, matchRank("Google Drive", "dri"))
        assertEquals(2, matchRank("Flipkart", "kart"))
        assertEquals(-1, matchRank("Clock", "xyz"))
    }
}
