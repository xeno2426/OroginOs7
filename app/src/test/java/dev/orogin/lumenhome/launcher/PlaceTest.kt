package dev.orogin.lumenhome.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceTest {
    @Test
    fun movesInsteadOfDuplicating() {
        val layout = SlotLayout()
        layout.add("a/.M")
        layout.place("a/.M", 7)
        assertNull(layout[0])
        assertEquals("a/.M", layout[7])
    }
}
