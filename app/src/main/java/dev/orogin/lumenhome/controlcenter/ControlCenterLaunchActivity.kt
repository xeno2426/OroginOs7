package dev.orogin.lumenhome.controlcenter

import android.app.Activity
import android.os.Bundle
import dev.orogin.lumenhome.launcher.MiuiSetupActivity
import android.content.Intent

/**
 * Transparent, no-animation trampoline activity used by the Quick Settings tile with
 * startActivityAndCollapse() so MIUI reliably collapses its shade without broadcasting
 * ACTION_CLOSE_SYSTEM_DIALOGS (and without pulling Lumen Home's task to the foreground).
 */
class ControlCenterLaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        if (ControlCenterPrefs.isEnabled(this) && ControlCenterPrefs.hasOverlayPermission(this)) {
            ControlCenterService.openPanel(applicationContext, delayMs = SHADE_COLLAPSE_DELAY_MS)
        } else {
            runCatching {
                startActivity(Intent(this, MiuiSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        finish()
        overridePendingTransition(0, 0)
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val SHADE_COLLAPSE_DELAY_MS = 120L
    }
}
