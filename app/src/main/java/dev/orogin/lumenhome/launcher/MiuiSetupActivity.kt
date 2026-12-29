package dev.orogin.lumenhome.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.orogin.lumenhome.R
import dev.orogin.lumenhome.controlcenter.ControlCenterAccessibilityService
import dev.orogin.lumenhome.controlcenter.ControlCenterPrefs
import dev.orogin.lumenhome.controlcenter.ControlCenterService
import dev.orogin.lumenhome.island.IslandOverlayService
import dev.orogin.lumenhome.island.IslandPrefs

class MiuiSetupActivity : Activity() {
    private var islandStatus: TextView? = null
    private var islandToggle: Button? = null
    private var ccStatus: TextView? = null
    private var ccToggle: Button? = null
    private var accessibilityStatus: TextView? = null
    private var overlayStatus: TextView? = null
    private var notifStatus: TextView? = null
    private var writeSettingsStatus: TextView? = null
    private var dndStatus: TextView? = null
    private var hideReasonsText: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun note(message: String): TextView = TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, pad, 0, pad / 2)
            page.addView(this)
        }
        fun action(label: String, vararg intents: Intent): Button = Button(this).apply {
            text = label
            setOnClickListener { openFirst(intents) }
            page.addView(this)
        }
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        note("Autostart: turn it on for Lumen Home. The app can't read this setting, so check it yourself.")
        action("Open Autostart", Intent().setComponent(ComponentName(
            "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")), details)
        note("Battery saver: choose No restrictions.")
        action("Open battery saver", Intent().setComponent(ComponentName(
            "com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
            .putExtra("package_name", packageName)
            .putExtra("package_label", getString(R.string.app_name)), details)
        note("Gesture navigation works with Lumen Home on the tested Redmi 9i.")

        islandStatus = note("")
        islandToggle = Button(this).apply {
            setOnClickListener {
                val enable = !IslandPrefs.isEnabled(this@MiuiSetupActivity)
                IslandPrefs.setEnabled(this@MiuiSetupActivity, enable)
                IslandOverlayService.syncState(this@MiuiSetupActivity)
                if (enable && (!IslandPrefs.hasOverlayPermission(this@MiuiSetupActivity) ||
                        !IslandPrefs.hasNotificationAccess(this@MiuiSetupActivity))
                ) {
                    Toast.makeText(this@MiuiSetupActivity, "Grant overlay and notification access below", Toast.LENGTH_SHORT).show()
                }
                refreshRows()
            }
            page.addView(this)
        }

        ccStatus = note("")
        ccToggle = Button(this).apply {
            setOnClickListener {
                val enable = !ControlCenterPrefs.isEnabled(this@MiuiSetupActivity)
                ControlCenterPrefs.setEnabled(this@MiuiSetupActivity, enable)
                ControlCenterService.syncState(this@MiuiSetupActivity)
                ControlCenterAccessibilityService.syncStrip(recovery = false)
                if (enable && !ControlCenterPrefs.hasOverlayPermission(this@MiuiSetupActivity)) {
                    Toast.makeText(this@MiuiSetupActivity, "Grant Display over other apps below", Toast.LENGTH_SHORT).show()
                }
                refreshRows()
            }
            page.addView(this)
        }

        accessibilityStatus = note("")
        action(
            "Open Accessibility settings",
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            details
        )

        overlayStatus = note("")
        action(
            "Open overlay setting",
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            details
        )

        note("Display pop-up windows while running in the background: MIUI can't be probed reliably, so check it manually. Required for Control Center shortcuts opened from inside other apps.")
        action(
            "Open background pop-up setting",
            Intent("miui.intent.action.APP_PERM_EDITOR").setComponent(ComponentName(
                "com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity"))
                .putExtra("extra_pkgname", packageName),
            details
        )

        notifStatus = note("")
        action(
            "Open notification access",
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            details
        )

        writeSettingsStatus = note("")
        action(
            "Open Modify system settings",
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")),
            details
        )

        dndStatus = note("")
        action(
            "Open Do Not Disturb access",
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
            details
        )

        note("Bluetooth, Wi-Fi toggle/state, and network state permissions are granted at install time (no extra toggle needed). No location or camera permissions are requested.")

        hideReasonsText = note("")

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(page)
        })
        refreshRows()
    }

    override fun onResume() {
        super.onResume()
        refreshRows()
        IslandOverlayService.syncState(this)
        ControlCenterService.syncState(this)
        ControlCenterAccessibilityService.syncStrip(recovery = false)
    }

    private fun refreshRows() {
        val islandEnabled = IslandPrefs.isEnabled(this)
        val ccEnabled = ControlCenterPrefs.isEnabled(this)
        val hasOverlay = IslandPrefs.hasOverlayPermission(this)
        val hasNotif = IslandPrefs.hasNotificationAccess(this)
        val hasWrite = ControlCenterPrefs.hasWriteSettings(this)
        val hasDnd = ControlCenterPrefs.hasDndAccess(this)

        islandStatus?.text = when {
            !islandEnabled -> "Island (media pill & card): Off"
            hasOverlay && hasNotif -> "Island (media pill & card): On"
            else -> "Island: On (waiting for overlay & notification access below)"
        }
        islandToggle?.text = if (islandEnabled) "Disable Island" else "Enable Island"

        ccStatus?.text = when {
            !ccEnabled -> "Control Center (top-right swipe down): Off"
            hasOverlay -> "Control Center (top-right swipe down): On (works without Island)"
            else -> "Control Center: On (waiting for overlay access below)"
        }
        ccToggle?.text = if (ccEnabled) "Disable Control Center" else "Enable Control Center"

        val accDiag = ControlCenterAccessibilityService.diagnostics(this)
        accessibilityStatus?.text = "Status-bar swipe override (optional Accessibility): " +
            (if (accDiag.enabled) "Enabled" else "Not enabled") +
            ". Adds an invisible strip over the top-right 35% of the status bar, draws Control Center over the status bar when connected, and enables Screenshot and Lock screen actions. Cannot read screen content and subscribes to no events. The strip below the status bar stays active too until you confirm this works. MIUI may turn this off without Autostart + No restrictions.\n" +
            "Diagnostics:\n" +
            "- Enabled: ${accDiag.enabled}\n" +
            "- Connected: ${accDiag.connected}\n" +
            "- Top strip attached: ${accDiag.stripAttached} (${accDiag.stripBounds})\n" +
            "- Last strip touch: ${accDiag.lastTouch}\n" +
            "- Last addView error: ${accDiag.lastAddViewError}"

        overlayStatus?.text = "Display over other apps (Island + Control Center): " +
            if (hasOverlay) "Granted" else "Not granted"
        notifStatus?.text = "Notification access (Island + Control Center media card): " +
            (if (hasNotif) "Granted" else "Not granted") +
            ". Used only for media sessions; no notification content is read, stored, or logged."
        writeSettingsStatus?.text = "Modify system settings (Brightness & Auto-rotate): " +
            if (hasWrite) "Granted" else "Not granted"
        dndStatus?.text = "Do Not Disturb access (DND & Silent ringer): " +
            if (hasDnd) "Granted" else "Not granted"

        val reasons = IslandPrefs.hideReasons(this).ifBlank { "none yet" }
        hideReasonsText?.text = "Last Island hide reasons (max 5):\n$reasons"
    }

    private fun openFirst(intents: Array<out Intent>) {
        for (intent in intents) if (runCatching { startActivity(intent) }.isSuccess) return
        Toast.makeText(this, "Can't open this setting", Toast.LENGTH_SHORT).show()
    }
}
