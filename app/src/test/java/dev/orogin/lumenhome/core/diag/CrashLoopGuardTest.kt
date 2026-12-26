package dev.orogin.lumenhome.core.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLoopGuardTest {

    @Test
    fun triggersRecoveryAtThresholdInsideWindow() {
        var csv = ""
        csv = CrashLoopGuard.recordCrash(csv, 10_000L)
        assertFalse(CrashLoopGuard.shouldEnterRecovery(csv, 10_000L))
        csv = CrashLoopGuard.recordCrash(csv, 25_000L)
        assertFalse(CrashLoopGuard.shouldEnterRecovery(csv, 25_000L))
        csv = CrashLoopGuard.recordCrash(csv, 40_000L)
        assertTrue(CrashLoopGuard.shouldEnterRecovery(csv, 40_000L))
        assertEquals(3, CrashLoopGuard.recentCount(csv, 40_000L))
    }

    @Test
    fun prunesExpiredAndCorruptEntries() {
        val csv = "bad, 1000, , 50000, 65000"
        val updated = CrashLoopGuard.recordCrash(csv, 70_000L, windowMs = 60_000L)
        assertEquals(3, CrashLoopGuard.recentCount(updated, 70_000L, windowMs = 60_000L))
        assertFalse(updated.contains("1000"))
        assertFalse(updated.contains("bad"))
    }

    @Test
    fun doesNotTriggerAfterWindowExpires() {
        val csv = "1000,2000,3000"
        assertFalse(CrashLoopGuard.shouldEnterRecovery(csv, 65_000L, windowMs = 60_000L))
        assertEquals(0, CrashLoopGuard.recentCount(csv, 65_000L, windowMs = 60_000L))
    }
}
