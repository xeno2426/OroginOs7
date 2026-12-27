package dev.orogin.lumenhome.island

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/** Island enable flag and permission probes (safe against MIUI quirks). */
object IslandPrefs {
    private const val PREFS_NAME = "lumen_island"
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

    fun hasOverlayPermission(context: Context): Boolean =
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    fun hasNotificationAccess(context: Context): Boolean = runCatching {
        val raw = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?: return@runCatching false
        val expected = ComponentName(context, IslandNotificationListener::class.java)
        raw.split(':').any { entry ->
            val parsed = ComponentName.unflattenFromString(entry)
            parsed != null && parsed.packageName == expected.packageName &&
                parsed.className == expected.className
        }
    }.getOrDefault(false)
}
