package dev.orogin.lumenhome.core.ui

import android.content.Context
import android.util.TypedValue

/**
 * Shared design tokens for Lumen Home (original palette, no third-party assets).
 */
object Tokens {
    const val COLOR_OVERLAY_BG = 0xD90E1524.toInt()
    const val COLOR_OVERLAY_BORDER = 0x4DFFFFFF
    const val COLOR_TEXT_PRIMARY = 0xFFF2F6FF.toInt()
    const val COLOR_TEXT_MUTED = 0xFFA6B4CF.toInt()
    const val COLOR_GOOD = 0xFF4ADE9A.toInt()
    const val COLOR_WARN = 0xFFF7C948.toInt()
    const val COLOR_BAD = 0xFFFF6B7A.toInt()
    const val COLOR_BUDGET_LINE = 0x80FFFFFF.toInt()

    const val FRAME_BUDGET_TENTHS_MS = 166 // 16.6 ms (60 Hz)

    // Vsync intervals sit near 16.7 ms at 60 Hz, so colours allow for jitter.
    const val FRAME_GOOD_MAX_TENTHS_MS = 175
    const val FRAME_WARN_MAX_TENTHS_MS = 250

    fun dp(context: Context, value: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        )

    fun dpPx(context: Context, value: Float): Int = (dp(context, value) + 0.5f).toInt()
}
