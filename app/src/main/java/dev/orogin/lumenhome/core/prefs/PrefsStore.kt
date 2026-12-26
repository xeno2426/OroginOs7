package dev.orogin.lumenhome.core.prefs

import android.content.Context
import android.content.SharedPreferences

/**
 * Lightweight SharedPreferences wrapper.
 * Crash-loop guard uses its own file and synchronous commit() so state survives
 * an immediate process termination inside UncaughtExceptionHandler.
 */
class PrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val crashPrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(CRASH_PREFS_NAME, Context.MODE_PRIVATE)

    var perfOverlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_PERF_OVERLAY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_PERF_OVERLAY, value).apply()
        }

    fun readCrashTimestampsCsv(): String =
        crashPrefs.getString(KEY_CRASH_TIMESTAMPS, "").orEmpty()

    /** Synchronous write intended strictly for crash capture and manual reset. */
    fun writeCrashTimestampsCsvSync(csv: String): Boolean =
        crashPrefs.edit().putString(KEY_CRASH_TIMESTAMPS, csv).commit()

    private companion object {
        const val PREFS_NAME = "lumen_prefs"
        const val CRASH_PREFS_NAME = "lumen_crash_guard"
        const val KEY_PERF_OVERLAY = "perf_overlay_enabled"
        const val KEY_CRASH_TIMESTAMPS = "crash_timestamps_csv"
    }
}
