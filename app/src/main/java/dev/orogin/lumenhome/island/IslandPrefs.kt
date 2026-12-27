package dev.orogin.lumenhome.island

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Island enable flag, safe permission probes, and technical-only hide-reason ring buffer. */
object IslandPrefs {
    private const val PREFS_NAME = "lumen_island"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HIDE_REASONS = "hide_reasons"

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

    /** Stores up to 5 recent technical hide reason codes with timestamps (no media titles or notification data). */
    fun addHideReason(context: Context, code: String) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = prefs.getString(KEY_HIDE_REASONS, "").orEmpty()
            val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val updated = IslandMath.recordHideReason(existing, time, code)
            prefs.edit().putString(KEY_HIDE_REASONS, updated).apply()
        }
    }

    fun hideReasons(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_HIDE_REASONS, "").orEmpty()
    }.getOrDefault("")
}
