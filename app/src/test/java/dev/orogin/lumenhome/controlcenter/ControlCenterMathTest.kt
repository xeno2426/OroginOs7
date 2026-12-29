package dev.orogin.lumenhome.controlcenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCenterMathTest {

    @Test
    fun triggerClearsIslandAndPullStripOnRedmi9iWidth() {
        assertEquals(72, ControlCenterMath.TRIGGER_WIDTH_DP)
        assertEquals(40, ControlCenterMath.TRIGGER_HEIGHT_DP)
        assertTrue(ControlCenterMath.hasTriggerClearance(screenWidthDp = 360))
        assertTrue(ControlCenterMath.hasTriggerClearance(screenWidthDp = 360, triggerWidthDp = 72))
        assertFalse(ControlCenterMath.hasTriggerClearance(screenWidthDp = 360, triggerWidthDp = 90))
    }

    @Test
    fun shouldShowTriggerHonorsAllGuards() {
        assertTrue(ControlCenterMath.shouldShowTrigger(enabled = true, hasOverlay = true, isScreenOn = true, isLandscape = false, isPanelOpen = false))
        assertFalse(ControlCenterMath.shouldShowTrigger(enabled = false, hasOverlay = true, isScreenOn = true, isLandscape = false, isPanelOpen = false))
        assertFalse(ControlCenterMath.shouldShowTrigger(enabled = true, hasOverlay = false, isScreenOn = true, isLandscape = false, isPanelOpen = false))
        assertFalse(ControlCenterMath.shouldShowTrigger(enabled = true, hasOverlay = true, isScreenOn = false, isLandscape = false, isPanelOpen = false))
        assertFalse(ControlCenterMath.shouldShowTrigger(enabled = true, hasOverlay = true, isScreenOn = true, isLandscape = true, isPanelOpen = false))
        assertFalse(ControlCenterMath.shouldShowTrigger(enabled = true, hasOverlay = true, isScreenOn = true, isLandscape = false, isPanelOpen = true))
    }

    @Test
    fun brightnessScalingHandlesStandardAndXiaomiExtendedRanges() {
        assertEquals(255, ControlCenterMath.resolveBrightnessMax(0))
        assertEquals(255, ControlCenterMath.resolveBrightnessMax(-1))
        assertEquals(2047, ControlCenterMath.resolveBrightnessMax(2047))
        assertEquals(4095, ControlCenterMath.resolveBrightnessMax(4095))

        val min255 = ControlCenterMath.minVisibleBrightness(sysMin = 1, sysMax = 255)
        assertEquals(10, min255)
        assertEquals(min255, ControlCenterMath.fractionToBrightness(0f, min255, 255))
        assertEquals(255, ControlCenterMath.fractionToBrightness(1f, min255, 255))
        assertEquals(0f, ControlCenterMath.brightnessToFraction(0, min255, 255), 0.001f)
        assertEquals(1f, ControlCenterMath.brightnessToFraction(500, min255, 255), 0.001f)

        val min4095 = ControlCenterMath.minVisibleBrightness(sysMin = 1, sysMax = 4095)
        assertTrue(min4095 in 150..180)
        assertEquals(min4095, ControlCenterMath.fractionToBrightness(0f, min4095, 4095))
        assertEquals(4095, ControlCenterMath.fractionToBrightness(1f, min4095, 4095))
        assertEquals(0.5f, ControlCenterMath.brightnessToFraction((min4095 + 4095) / 2, min4095, 4095), 0.01f)
    }

    @Test
    fun volumeMappingClampsCleanly() {
        assertEquals(0f, ControlCenterMath.volumeToFraction(5, 0), 0.001f)
        assertEquals(0.5f, ControlCenterMath.volumeToFraction(7, 14), 0.001f)
        assertEquals(1f, ControlCenterMath.volumeToFraction(20, 15), 0.001f)
        assertEquals(0, ControlCenterMath.fractionToVolume(-1f, 15))
        assertEquals(15, ControlCenterMath.fractionToVolume(2f, 15))
    }

    @Test
    fun ringerCycleHonorsDndAccess() {
        assertEquals(ControlCenterMath.RINGER_VIBRATE, ControlCenterMath.nextRingerMode(ControlCenterMath.RINGER_NORMAL, hasDndAccess = true))
        assertEquals(ControlCenterMath.RINGER_SILENT, ControlCenterMath.nextRingerMode(ControlCenterMath.RINGER_VIBRATE, hasDndAccess = true))
        assertEquals(ControlCenterMath.RINGER_NORMAL, ControlCenterMath.nextRingerMode(ControlCenterMath.RINGER_SILENT, hasDndAccess = true))

        assertEquals(ControlCenterMath.RINGER_VIBRATE, ControlCenterMath.nextRingerMode(ControlCenterMath.RINGER_NORMAL, hasDndAccess = false))
        assertEquals(ControlCenterMath.RINGER_NORMAL, ControlCenterMath.nextRingerMode(ControlCenterMath.RINGER_VIBRATE, hasDndAccess = false))
        assertEquals(ControlCenterMath.RINGER_NORMAL, ControlCenterMath.nextRingerMode(ControlCenterMath.RINGER_SILENT, hasDndAccess = false))
    }

    @Test
    fun batteryPercentAndSuperellipseSpanClampSafely() {
        assertEquals(0, ControlCenterMath.batteryPercent(-1, 100))
        assertEquals(0, ControlCenterMath.batteryPercent(50, 0))
        assertEquals(50, ControlCenterMath.batteryPercent(50, 100))
        assertEquals(100, ControlCenterMath.batteryPercent(120, 100))

        assertEquals(0f, ControlCenterMath.superellipseCornerK(28f, 0f, 100f), 0.001f)
        assertEquals(34.72f, ControlCenterMath.superellipseCornerK(28f, 160f, 160f), 0.01f)
        assertEquals(34f, ControlCenterMath.superellipseCornerK(28f, 160f, 68f), 0.01f)
    }

    @Test
    fun resolveMobileDataPrefersTelephonyAndRespectsAirplaneMode() {
        assertFalse(
            ControlCenterMath.resolveMobileDataEnabled(
                airplaneOn = true,
                telephonyEnabled = true,
                globalSetting = true,
                hasCellularNetwork = true
            )
        )
        assertTrue(
            ControlCenterMath.resolveMobileDataEnabled(
                airplaneOn = false,
                telephonyEnabled = true,
                globalSetting = false,
                hasCellularNetwork = false
            )
        )
        assertFalse(
            ControlCenterMath.resolveMobileDataEnabled(
                airplaneOn = false,
                telephonyEnabled = false,
                globalSetting = true,
                hasCellularNetwork = true
            )
        )
        assertTrue(
            ControlCenterMath.resolveMobileDataEnabled(
                airplaneOn = false,
                telephonyEnabled = null,
                globalSetting = true,
                hasCellularNetwork = false
            )
        )
        assertTrue(
            ControlCenterMath.resolveMobileDataEnabled(
                airplaneOn = false,
                telephonyEnabled = null,
                globalSetting = null,
                hasCellularNetwork = true
            )
        )
    }

    @Test
    fun backdropCropAlignsFullScreenAndCompensatesOffset() {
        val full = ControlCenterMath.backdropCrop(
            viewWidth = 720, viewHeight = 1600,
            fullScreenWidth = 720, fullScreenHeight = 1600,
            blurWidth = 180, blurHeight = 400,
            minScale = 4f, screenOffsetX = 0, screenOffsetY = 0
        )
        assertEquals(4f, full.scale, 0.001f)
        assertEquals(0f, full.dx, 0.001f)
        assertEquals(0f, full.dy, 0.001f)

        val shifted = ControlCenterMath.backdropCrop(
            viewWidth = 720, viewHeight = 1540,
            fullScreenWidth = 720, fullScreenHeight = 1600,
            blurWidth = 180, blurHeight = 400,
            minScale = 4f, screenOffsetX = 0, screenOffsetY = 60
        )
        assertEquals(4f, shifted.scale, 0.001f)
        assertEquals(0f, shifted.dx, 0.001f)
        assertEquals(-60f, shifted.dy, 0.001f)
    }

    @Test
    fun panelHeightAndSystemDialogCloseMatchRedmi9i() {
        assertTrue(ControlCenterMath.estimatedMinPanelHeightDp(38) <= 700)
        assertTrue(ControlCenterMath.estimatedMinPanelHeightDp(38) < 800)
        assertTrue(ControlCenterMath.shouldCloseOnSystemDialog("homekey"))
        assertTrue(ControlCenterMath.shouldCloseOnSystemDialog("recentapps"))
        assertTrue(ControlCenterMath.shouldCloseOnSystemDialog("fs_gesture"))
        assertTrue(ControlCenterMath.shouldCloseOnSystemDialog(null))
    }
}
