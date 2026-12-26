package dev.orogin.lumenhome.core.concurrent

import android.os.Handler
import android.os.Looper
import android.os.Process
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bounded worker executors keeping all disk, icon, blur, and diagnostic sampling
 * work off the main thread.
 */
object AppExecutors {

    val io: ExecutorService = Executors.newFixedThreadPool(2, namedFactory("lumen-io"))
    val icon: ExecutorService = Executors.newFixedThreadPool(2, namedFactory("lumen-icon"))
    val blur: ExecutorService = Executors.newSingleThreadExecutor(namedFactory("lumen-blur"))

    private val mainHandler = Handler(Looper.getMainLooper())

    fun runOnMain(action: Runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    fun postDelayedOnMain(action: Runnable, delayMs: Long) {
        mainHandler.postDelayed(action, delayMs)
    }

    fun removeMainCallbacks(action: Runnable) {
        mainHandler.removeCallbacks(action)
    }

    private fun namedFactory(prefix: String): ThreadFactory {
        val index = AtomicInteger(1)
        return ThreadFactory { runnable ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                runnable.run()
            }, "$prefix-${index.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
    }
}
