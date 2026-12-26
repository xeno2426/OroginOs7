package dev.orogin.lumenhome.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlotLayoutTest {
    @Test
    fun addMoveSaveRemove() {
        val layout = SlotLayout()
        layout.add("a/.Main")
        layout.add("b/.Main")
        layout.move(0, 20)
        val copy = SlotLayout(layout.encode())
        assertEquals("a/.Main", copy[20])
        assertEquals("b/.Main", copy[1])
        copy.removePackage("a")
        assertNull(copy[20])
    }
}
