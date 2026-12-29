package dev.orogin.lumenhome.controlcenter

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import dev.orogin.lumenhome.island.IslandPrefs

/** Control Center enable flag and safe permission probes (independent of Island). */
object ControlCenterPrefs {
    private const val PREFS_NAME = "lumen_control_center"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: Context): Boolean = runCatching {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)
    }.getOrDefault(false)

    /** Writes synchronously with commit() so crash-loop recovery persists immediately. */
    fun setEnabled(context: Context, enabled: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .commit()
        }
    }

    fun hasOverlayPermission(context: Context): Boolean = IslandPrefs.hasOverlayPermission(context)

    fun hasNotificationAccess(context: Context): Boolean = IslandPrefs.hasNotificationAccess(context)

    fun hasWriteSettings(context: Context): Boolean =
        runCatching { Settings.System.canWrite(context) }.getOrDefault(false)

    fun hasDndAccess(context: Context): Boolean = runCatching {
        context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
    }.getOrDefault(false)

    fun hasAccessibilityService(context: Context): Boolean = runCatching {
        val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return@runCatching false
        val expected = ComponentName(context, ControlCenterAccessibilityService::class.java)
        raw.split(':').any { entry ->
            val parsed = ComponentName.unflattenFromString(entry)
            parsed != null && parsed.packageName == expected.packageName &&
                parsed.className == expected.className
        }
    }.getOrDefault(false)
}
