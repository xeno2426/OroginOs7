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

    @Test
    fun photoCardsHaveUniqueIdsAndSurviveOperations() {
        val layout = SlotLayout()
        assertEquals(true, layout.placeWidget("photo", 0))
        assertEquals(true, layout.placeWidget("photo", 2))
        val id1 = layout.widget(0)?.id
        val id2 = layout.widget(2)?.id
        assertEquals(true, id1 != null && SlotLayout.isValidId(id1))
        assertEquals(true, id2 != null && SlotLayout.isValidId(id2))
        assertEquals(true, id1 != id2)

        layout.move(0, 4)
        assertEquals(id1, layout.widget(4)?.id)
        layout.resize(4)
        assertEquals(id1, layout.widget(4)?.id)
        layout.setBounds(4, 8, 3, 2)
        assertEquals(id1, layout.widget(8)?.id)

        val reloaded = SlotLayout(layout.encode())
        assertEquals("#photo#3#2#$id1", reloaded[8])
        assertEquals(id1, reloaded.widget(8)?.id)
        assertEquals(id2, reloaded.widget(2)?.id)
        assertEquals(true, reloaded.hasPhotoId(id1!!))

        val removed = reloaded.remove(8)
        assertEquals(id1, removed?.id)
        assertEquals(false, reloaded.hasPhotoId(id1))
        assertEquals(true, reloaded.hasPhotoId(id2!!))
    }

    @Test
    fun legacyPhotoCardsParseAndMigrate() {
        val legacy = SlotLayout("0 #photo#2#1\n2 #photo#2#2")
        assertEquals(listOf(0, 2), legacy.legacyPhotoSlots())
        assertEquals(null, legacy.widget(0)?.id)
        assertEquals(2, legacy.widget(2)?.h)
        assertEquals("abc123", legacy.assignPhotoId(0, "abc123"))
        assertEquals(listOf(2), legacy.legacyPhotoSlots())
        assertEquals("#photo#2#1#abc123", SlotLayout(legacy.encode())[0])
        assertEquals(null, legacy.assignPhotoId(2, "../bad"))
        assertEquals(listOf(2), legacy.legacyPhotoSlots())
    }
}
