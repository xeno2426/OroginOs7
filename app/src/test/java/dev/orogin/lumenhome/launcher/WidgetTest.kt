package dev.orogin.lumenhome.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetTest {
    @Test
    fun cardsReserveTheirCells() {
        val layout = SlotLayout()
        layout.addWidget("clock")
        layout.add("a/.M")
        layout.resize(0)
        layout.move(2, 5)
        assertEquals(2, layout.widget(0)?.h)
        assertEquals("a/.M", layout[2])
    }
}
