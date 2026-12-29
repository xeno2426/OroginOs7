package dev.orogin.lumenhome.launcher

import kotlin.math.abs

/** Pure-Kotlin vertical swipe classifier for Home (empty space, icons, folders, and cards). */
object HomeSwipe {
    enum class Direction { NONE, UP, DOWN }

    fun classify(dx: Float, dy: Float, thresholdPx: Float): Direction {
        if (thresholdPx <= 0f) return Direction.NONE
        val absY = abs(dy)
        if (absY <= thresholdPx || absY <= abs(dx)) return Direction.NONE
        return if (dy < 0f) Direction.UP else Direction.DOWN
    }
}
