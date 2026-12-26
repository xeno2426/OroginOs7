package dev.orogin.lumenhome.core.diag

import dev.orogin.lumenhome.core.prefs.PrefsStore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installs a global UncaughtExceptionHandler that synchronously persists
 * the crash report and crash-loop timestamp before delegating.
 */
class CrashHandler private constructor(
    private val logStore: CrashLogStore,
    private val prefsStore: PrefsStore,
    private val previous: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {

    private val handling = AtomicBoolean(false)

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        if (handling.compareAndSet(false, true)) {
            val nowMs = System.currentTimeMillis()
            try {
                logStore.saveCrashSync(thread, throwable, nowMs)
                val updatedCsv = CrashLoopGuard.recordCrash(prefsStore.readCrashTimestampsCsv(), nowMs)
                prefsStore.writeCrashTimestampsCsvSync(updatedCsv)
            } catch (_: Throwable) {
                // Never mask the original crash with a secondary handler failure.
            }
        }
        if (previous != null) {
            previous.uncaughtException(thread, throwable)
        } else {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    companion object {
        @Volatile
        private var installed = false

        fun install(prefsStore: PrefsStore, logStore: CrashLogStore) {
            if (installed) return
            synchronized(this) {
                if (installed) return
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler(
                    CrashHandler(logStore, prefsStore, previous)
                )
                installed = true
            }
        }
    }
}
