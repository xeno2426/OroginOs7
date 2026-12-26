package dev.orogin.lumenhome.core.diag

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import dev.orogin.lumenhome.BuildConfig
import dev.orogin.lumenhome.core.miui.MiuiDetector
import dev.orogin.lumenhome.core.prefs.AtomicJsonStore
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Stores and retrieves timestamped crash reports under filesDir/crashes/.
 * Only [saveCrashSync] may run synchronously during an uncaught exception.
 */
class CrashLogStore(private val context: Context) {

    data class Entry(
        val file: File,
        val fileName: String,
        val timestampMs: Long
    )

    private val dir: File
        get() = File(context.filesDir, DIR_NAME)

    fun saveCrashSync(thread: Thread, throwable: Throwable, nowMs: Long): File? {
        return try {
            val report = formatReport(thread, throwable, nowMs)
            val stamp = FILE_FMT.format(Instant.ofEpochMilli(nowMs))
            val target = File(dir, "crash_${stamp}_${nowMs % 1000}.txt")
            AtomicJsonStore.writeUtf8(target, report)
            pruneOldFiles()
            target
        } catch (_: Throwable) {
            null
        }
    }

    fun listLogs(): List<Entry> {
        val folder = dir
        if (!folder.isDirectory) return emptyList()
        return folder.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.endsWith(".txt") }
            .map { Entry(file = it, fileName = it.name, timestampMs = it.lastModified()) }
            .sortedByDescending { it.timestampMs }
    }

    fun readLog(file: File): String = AtomicJsonStore.readUtf8(file) ?: "(Unable to read log file)"

    fun clearAll() {
        val folder = dir
        if (!folder.isDirectory) return
        folder.listFiles().orEmpty().forEach { file ->
            if (file.isFile) file.delete()
        }
    }

    fun countLogs(): Int {
        val folder = dir
        if (!folder.isDirectory) return 0
        return folder.listFiles()?.count { it.isFile && it.name.endsWith(".txt") } ?: 0
    }

    private fun pruneOldFiles() {
        val files = dir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.endsWith(".txt") }
            .sortedByDescending { it.lastModified() }
        if (files.size <= MAX_LOGS) return
        for (i in MAX_LOGS until files.size) {
            files[i].delete()
        }
    }

    private fun formatReport(thread: Thread, throwable: Throwable, nowMs: Long): String {
        val sw = StringWriter(1024)
        PrintWriter(sw).use { pw ->
            val miui = MiuiDetector.info()
            pw.println("Lumen Home Crash Report")
            pw.println("=======================")
            pw.println("Time (UTC): ${ISO_FMT.format(Instant.ofEpochMilli(nowMs))}")
            pw.println("App: ${BuildConfig.VERSION_NAME} (versionCode=${BuildConfig.VERSION_CODE}, id=${BuildConfig.APPLICATION_ID})")
            pw.println("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE} / ${Build.BOARD})")
            pw.println("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            pw.println("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            pw.println("Firmware: ${miui.displayLabel}")
            pw.println("Display: ${Build.DISPLAY}")
            pw.println("Thread: ${thread.name} (id=${thread.id})")
            pw.println(memorySummary())
            pw.println()
            pw.println("Stack Trace:")
            throwable.printStackTrace(pw)
        }
        return sw.toString()
    }

    private fun memorySummary(): String {
        val rt = Runtime.getRuntime()
        val javaUsedMb = (rt.totalMemory() - rt.freeMemory()) / MB
        val javaMaxMb = rt.maxMemory() / MB
        val nativeMb = Debug.getNativeHeapAllocatedSize() / MB
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val sysPart = if (am != null) {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val avail = info.availMem / MB
            val total = info.totalMem / MB
            " | sysAvail=${avail}/${total}MB lowMem=${info.lowMemory}"
        } else {
            ""
        }
        return "Memory: java=${javaUsedMb}/${javaMaxMb}MB | native=${nativeMb}MB$sysPart"
    }

    private companion object {
        const val DIR_NAME = "crashes"
        const val MAX_LOGS = 20
        const val MB = 1024L * 1024L
        val ISO_FMT: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT
        val FILE_FMT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US).withZone(ZoneOffset.UTC)
    }
}
