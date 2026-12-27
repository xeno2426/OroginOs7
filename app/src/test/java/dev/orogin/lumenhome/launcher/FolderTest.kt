package dev.orogin.lumenhome.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderTest {
    @Test
    fun makeAndEmptyFolder() {
        val layout = SlotLayout()
        layout.add("a/.M")
        layout.add("b/.M")
        layout.move(0, 1)
        assertEquals(listOf("b/.M", "a/.M"), layout.apps(1))
        layout.takeOut(1, "a/.M")
        assertEquals("a/.M", layout[0])
        assertEquals("b/.M", layout[1])
    }
}
