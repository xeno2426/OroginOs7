package dev.orogin.lumenhome.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/** Call off the main thread. Icons are cached as PNGs until the app updates. */
fun loadApps(context: Context, iconPx: Int): List<AppEntry> {
    val pm = context.packageManager
    val dir = File(context.cacheDir, "icons").apply { mkdirs() }
    val used = HashSet<String>()
    val mask by lazy { createSquircleMask(iconPx) }
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val apps = pm.queryIntentActivities(query, 0).map {
        val pkg = it.activityInfo.packageName
        val updated = runCatching { pm.getPackageInfo(pkg, 0).lastUpdateTime }.getOrDefault(0L)
        val name = "${pkg}_${it.activityInfo.name}_${updated}_${iconPx}_sq1.png"
        used.add(name)
        val file = File(dir, name)
        val icon = BitmapFactory.decodeFile(file.path)
            ?: renderSquircleIcon(it.loadIcon(pm), iconPx, mask).also { bitmap -> saveIcon(file, bitmap) }
        AppEntry(it.loadLabel(pm).toString(), ComponentName(pkg, it.activityInfo.name), icon)
    }
    dir.listFiles()?.forEach { if (it.name !in used) it.delete() }
    return apps.sortedBy { it.label.lowercase() }
}

fun squirclePath(size: Float, steps: Int = 64): Path {
    val path = Path()
    if (size <= 0f) return path
    val half = size / 2f
    val exp = 2.0 / 4.2
    for (i in 0 until steps) {
        val t = 2.0 * PI * i / steps
        val c = cos(t)
        val s = sin(t)
        val x = (half + half * sign(c) * abs(c).pow(exp)).toFloat()
        val y = (half + half * sign(s) * abs(s).pow(exp)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

private fun createSquircleMask(size: Int): Bitmap {
    val mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    Canvas(mask).drawPath(squirclePath(size.toFloat()), paint)
    return mask
}

private fun renderSquircleIcon(drawable: Drawable, size: Int, mask: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val srcIn = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    }
    if (drawable is AdaptiveIconDrawable) {
        val layer = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val layerCanvas = Canvas(layer)
        val inset = (size * 0.25f).roundToInt()
        val bg = drawable.background
        if (bg != null) {
            bg.setBounds(-inset, -inset, size + inset, size + inset)
            bg.draw(layerCanvas)
        } else {
            layerCanvas.drawColor(0xFFF4F6FA.toInt())
        }
        drawable.foreground?.let { fg ->
            fg.setBounds(-inset, -inset, size + inset, size + inset)
            fg.draw(layerCanvas)
        }
        canvas.drawBitmap(mask, 0f, 0f, null)
        canvas.drawBitmap(layer, 0f, 0f, srcIn)
        layer.recycle()
    } else {
        val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, size.toFloat(),
                0xFFF8F9FC.toInt(), 0xFFE6E9F0.toInt(),
                Shader.TileMode.CLAMP
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(mask, 0f, 0f, null)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), plate)
        val box = size * 0.74f
        val iw = drawable.intrinsicWidth.toFloat()
        val ih = drawable.intrinsicHeight.toFloat()
        val drawW: Float
        val drawH: Float
        if (iw > 0f && ih > 0f) {
            val scale = minOf(box / iw, box / ih)
            drawW = iw * scale
            drawH = ih * scale
        } else {
            drawW = box
            drawH = box
        }
        val left = ((size - drawW) / 2f).roundToInt()
        val top = ((size - drawH) / 2f).roundToInt()
        drawable.setBounds(left, top, (left + drawW).roundToInt(), (top + drawH).roundToInt())
        drawable.draw(canvas)
    }
    return out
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
