package dev.orogin.lumenhome.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.drawable.toBitmap
import java.io.File

/** Call off the main thread. Icons are cached as PNGs until the app updates. */
fun loadApps(context: Context, iconPx: Int): List<AppEntry> {
    val pm = context.packageManager
    val dir = File(context.cacheDir, "icons").apply { mkdirs() }
    val used = HashSet<String>()
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val apps = pm.queryIntentActivities(query, 0).map {
        val pkg = it.activityInfo.packageName
        val updated = runCatching { pm.getPackageInfo(pkg, 0).lastUpdateTime }.getOrDefault(0L)
        val name = "${pkg}_${it.activityInfo.name}_${updated}_$iconPx.png"
        used.add(name)
        val file = File(dir, name)
        val icon = BitmapFactory.decodeFile(file.path)
            ?: it.loadIcon(pm).toBitmap(iconPx, iconPx).also { bitmap -> saveIcon(file, bitmap) }
        AppEntry(it.loadLabel(pm).toString(), ComponentName(pkg, it.activityInfo.name), icon)
    }
    dir.listFiles()?.forEach { if (it.name !in used) it.delete() }
    return apps.sortedBy { it.label.lowercase() }
}

private fun saveIcon(file: File, bitmap: Bitmap) {
    runCatching {
        val temp = File(file.path + ".${Thread.currentThread().id}.tmp")
        temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        temp.renameTo(file)
    }
}

/** Lower is better; -1 means no match. */
fun matchRank(label: String, query: String): Int {
    val q = query.trim()
    return when {
        label.startsWith(q, ignoreCase = true) -> 0
        label.contains(" $q", ignoreCase = true) -> 1
        label.contains(q, ignoreCase = true) -> 2
        else -> -1
    }
}
