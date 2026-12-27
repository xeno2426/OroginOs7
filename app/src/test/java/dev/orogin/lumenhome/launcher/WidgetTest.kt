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

    @Test
    fun setBoundsPreventsOverlapAndPreservesFormat() {
        val layout = SlotLayout()
        layout.addWidget("clock")
        layout.add("a/.M")
        layout.setBounds(0, 0, 3, 1)
        assertEquals(2, layout.widget(0)?.w)
        layout.setBounds(0, 4, 3, 2)
        assertEquals(null, layout[0])
        assertEquals("#clock#3#2", SlotLayout(layout.encode())[4])
    }

    @Test
    fun placeWidgetChecksBoundsAndPersists() {
        val layout = SlotLayout()
        layout.add("a/.M") // slot 0
        assertEquals(false, layout.placeWidget("battery", 0)) // overlaps slot 0
        assertEquals(false, layout.placeWidget("battery", 3)) // overflows right edge
        assertEquals(false, layout.placeWidget("battery", SlotLayout.GRID)) // dock rejected
        assertEquals(true, layout.placeWidget("battery", 2))
        assertEquals("#battery#2#1", SlotLayout(layout.encode())[2])
    }
}
