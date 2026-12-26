package dev.orogin.lumenhome.core.ui

import android.content.Context
import android.view.View

/**
 * Applies API 29 WindowInsets including displayCutout safe insets so content
 * never sits under the Redmi 9i waterdrop notch or system navigation bars.
 */
object InsetsHelper {

    data class SafeInsets(val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun applyCutoutPadding(
        target: View,
        extraLeft: Int = 0,
        extraTop: Int = 0,
        extraRight: Int = 0,
        extraBottom: Int = 0
    ) {
        target.setOnApplyWindowInsetsListener { view, insets ->
            val cutout = insets.displayCutout
            val top = maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0)
            val bottom = maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
            val left = maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0)
            val right = maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0)
            view.setPadding(
                left + extraLeft,
                top + extraTop,
                right + extraRight,
                bottom + extraBottom
            )
            insets
        }
        if (target.isAttachedToWindow) {
            target.requestApplyInsets()
        }
    }

    fun statusBarHeightFallback(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}
