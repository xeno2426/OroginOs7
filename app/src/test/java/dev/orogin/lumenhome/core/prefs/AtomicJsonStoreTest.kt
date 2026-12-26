package dev.orogin.lumenhome.core.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AtomicJsonStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeOverwriteAndReadRoundTrip() {
        val target = File(tempFolder.root, "nested/state.json")
        assertNull(AtomicJsonStore.readUtf8(target))

        AtomicJsonStore.writeUtf8(target, """{"v":1}""")
        assertEquals("""{"v":1}""", AtomicJsonStore.readUtf8(target))
        assertFalse(File(target.parentFile, "state.json.tmp").exists())

        AtomicJsonStore.writeUtf8(target, """{"v":2,"name":"Lumen"}""")
        assertEquals("""{"v":2,"name":"Lumen"}""", AtomicJsonStore.readUtf8(target))
        assertFalse(File(target.parentFile, "state.json.tmp").exists())
    }
}
