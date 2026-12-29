package dev.orogin.lumenhome.controlcenter

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.orogin.lumenhome.launcher.MiuiSetupActivity

/**
 * Quick Settings tile ("Lumen Control Center") that opens the Control Center via a
 * transparent no-animation trampoline and startActivityAndCollapse() — no AccessibilityService
 * and no runtime permissions required.
 */
class ControlCenterTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        updateTileState()
        val ready = ControlCenterPrefs.isEnabled(this) && ControlCenterPrefs.hasOverlayPermission(this)
        val target = if (ready) {
            Intent(this, ControlCenterLaunchActivity::class.java)
        } else {
            Intent(this, MiuiSetupActivity::class.java)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivityAndCollapse(target) }
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val ready = ControlCenterPrefs.isEnabled(this) && ControlCenterPrefs.hasOverlayPermission(this)
        tile.state = if (ready) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
