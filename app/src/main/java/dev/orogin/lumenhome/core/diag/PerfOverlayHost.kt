package dev.orogin.lumenhome.core.diag

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import dev.orogin.lumenhome.LumenApp

/**
 * Attaches [PerfOverlayView] directly to an Activity's decor content container
 * without requiring SYSTEM_ALERT_WINDOW during Phase 0.
 */
class PerfOverlayHost(private val activity: Activity) {

    private var overlayView: PerfOverlayView? = null
    private val prefsStore = (activity.application as LumenApp).prefsStore

    fun syncWithPreference(resumed: Boolean) {
        val enabled = prefsStore.perfOverlayEnabled
        if (enabled) {
            val view = ensureAttached()
            view.visibility = View.VISIBLE
            view.setHostActive(resumed)
        } else {
            overlayView?.let { view ->
                view.setHostActive(false)
                view.visibility = View.GONE
            }
        }
    }

    fun onPause() {
        overlayView?.setHostActive(false)
    }

    private fun ensureAttached(): PerfOverlayView {
        overlayView?.let { return it }
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val created = PerfOverlayView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            visibility = View.GONE
        }
        root.addView(created)
        overlayView = created
        return created
    }
}
