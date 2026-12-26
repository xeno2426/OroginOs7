package dev.orogin.lumenhome.core.miui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiuiDetectorTest {

    @Test
    fun detectsMiui12WithIncremental() {
        val info = MiuiDetector.buildInfo("V12", "V12.0.18.0.QCDINXM", "Xiaomi")
        assertTrue(info.isMiui)
        assertEquals("MIUI 12 (V12.0.18.0.QCDINXM)", info.displayLabel)
    }

    @Test
    fun detectsMiui125() {
        val info = MiuiDetector.buildInfo("V125", "", "Redmi")
        assertTrue(info.isMiui)
        assertEquals("MIUI 12.5", info.displayLabel)
    }

    @Test
    fun handlesNonMiuiGracefully() {
        val info = MiuiDetector.buildInfo("", "", "Google")
        assertFalse(info.isMiui)
        assertEquals("Non-MIUI", info.displayLabel)
    }
}
