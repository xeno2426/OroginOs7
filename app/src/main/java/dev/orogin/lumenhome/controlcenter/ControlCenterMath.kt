package dev.orogin.lumenhome.controlcenter

import kotlin.math.roundToInt

/** Pure-Kotlin math for Control Center trigger clearance, sliders, brightness range, and ringer cycling. */
object ControlCenterMath {
    const val TRIGGER_WIDTH_DP = 72
    const val TRIGGER_HEIGHT_DP = 24
    const val DEFAULT_BRIGHTNESS_MAX = 255

    // AudioManager ringer mode constants kept as ints for pure-Kotlin unit testing.
    const val RINGER_SILENT = 0
    const val RINGER_VIBRATE = 1
    const val RINGER_NORMAL = 2

    fun hasTriggerClearance(
        screenWidthDp: Int,
        triggerWidthDp: Int = TRIGGER_WIDTH_DP,
        islandMaxWidthDp: Int = 196,
        pullStripWidthDp: Int = 120
    ): Boolean {
        val rightEdgeOfIsland = (screenWidthDp + islandMaxWidthDp) / 2f
        val rightEdgeOfPull = (screenWidthDp + pullStripWidthDp) / 2f
        val triggerLeft = screenWidthDp - triggerWidthDp
        return triggerLeft >= rightEdgeOfIsland && triggerLeft >= rightEdgeOfPull
    }

    fun shouldShowTrigger(
        enabled: Boolean,
        hasOverlay: Boolean,
        isScreenOn: Boolean,
        isLandscape: Boolean,
        isPanelOpen: Boolean
    ): Boolean = enabled && hasOverlay && isScreenOn && !isLandscape && !isPanelOpen

    fun resolveBrightnessMax(configMax: Int): Int =
        if (configMax > 0) configMax else DEFAULT_BRIGHTNESS_MAX

    /** Keeps a visible floor even on Xiaomi devices with larger brightness ranges (e.g. 2047/4095). */
    fun minVisibleBrightness(sysMin: Int, sysMax: Int): Int {
        val safeMax = resolveBrightnessMax(sysMax)
        val safeFloor = maxOf(10, (safeMax * 0.04f).roundToInt())
        val base = if (sysMin > 0) maxOf(sysMin, safeFloor) else safeFloor
        return base.coerceIn(1, maxOf(1, safeMax - 1))
    }

    fun brightnessToFraction(value: Int, minVisible: Int, maxValue: Int): Float {
        val safeMax = resolveBrightnessMax(maxValue)
        val safeMin = minVisible.coerceIn(0, maxOf(0, safeMax - 1))
        val span = (safeMax - safeMin).coerceAtLeast(1)
        return ((value.coerceIn(safeMin, safeMax) - safeMin).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    fun fractionToBrightness(fraction: Float, minVisible: Int, maxValue: Int): Int {
        val safeMax = resolveBrightnessMax(maxValue)
        val safeMin = minVisible.coerceIn(0, maxOf(0, safeMax - 1))
        val clamped = fraction.coerceIn(0f, 1f)
        return (safeMin + (safeMax - safeMin) * clamped).roundToInt().coerceIn(safeMin, safeMax)
    }

    fun volumeToFraction(volume: Int, maxVolume: Int): Float {
        if (maxVolume <= 0) return 0f
        return (volume.coerceIn(0, maxVolume).toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f)
    }

    fun fractionToVolume(fraction: Float, maxVolume: Int): Int {
        if (maxVolume <= 0) return 0
        return (fraction.coerceIn(0f, 1f) * maxVolume).roundToInt().coerceIn(0, maxVolume)
    }

    fun nextRingerMode(current: Int, hasDndAccess: Boolean): Int = if (hasDndAccess) {
        when (current) {
            RINGER_NORMAL -> RINGER_VIBRATE
            RINGER_VIBRATE -> RINGER_SILENT
            else -> RINGER_NORMAL
        }
    } else {
        when (current) {
            RINGER_NORMAL -> RINGER_VIBRATE
            else -> RINGER_NORMAL
        }
    }

    fun batteryPercent(level: Int, scale: Int): Int {
        if (scale <= 0 || level < 0) return 0
        return ((level * 100f) / scale.toFloat()).roundToInt().coerceIn(0, 100)
    }

    fun superellipseCornerK(radius: Float, width: Float, height: Float): Float {
        if (radius <= 0f || width <= 0f || height <= 0f) return 0f
        return minOf(radius * 1.24f, minOf(width, height) / 2f)
    }

    /** Resolves live mobile data state, preferring TelephonyManager.isDataEnabled for default data SIM. */
    fun resolveMobileDataEnabled(
        airplaneOn: Boolean,
        telephonyEnabled: Boolean?,
        globalSetting: Boolean?,
        hasCellularNetwork: Boolean
    ): Boolean {
        if (airplaneOn) return false
        if (telephonyEnabled != null) return telephonyEnabled
        if (globalSetting != null) return globalSetting
        return hasCellularNetwork
    }

    data class BackdropCrop(val scale: Float, val dx: Float, val dy: Float)

    /** Computes full-screen aligned blur crop even if the overlay window is vertically offset by the OS. */
    fun backdropCrop(
        viewWidth: Int,
        viewHeight: Int,
        fullScreenWidth: Int,
        fullScreenHeight: Int,
        blurWidth: Int,
        blurHeight: Int,
        minScale: Float,
        screenOffsetX: Int,
        screenOffsetY: Int
    ): BackdropCrop {
        val fw = maxOf(fullScreenWidth, viewWidth).coerceAtLeast(1).toFloat()
        val fh = maxOf(fullScreenHeight, viewHeight).coerceAtLeast(1).toFloat()
        val bw = blurWidth.coerceAtLeast(1).toFloat()
        val bh = blurHeight.coerceAtLeast(1).toFloat()
        val scale = maxOf(minScale, maxOf(fw / bw, fh / bh))
        val dx = (fw - bw * scale) / 2f - screenOffsetX
        val dy = (fh - bh * scale) / 2f - screenOffsetY
        return BackdropCrop(scale = scale, dx = dx, dy = dy)
    }

    /** Returns conservative minimum panel height in dp (must stay well below 800dp on 720x1600). */
    fun estimatedMinPanelHeightDp(topSafeInsetDp: Int = 38): Int =
        topSafeInsetDp + 36 + 10 + 148 + 10 + 184 + 12 + 75 + 10 + 75 + 8 + 14 + 14

    fun shouldCloseOnSystemDialog(reason: String?): Boolean = when (reason?.lowercase()) {
        null, "", "homekey", "recentapps", "fs_gesture", "gesture", "globalactions", "assist", "lock", "dream", "shade" -> true
        else -> true
    }
}
