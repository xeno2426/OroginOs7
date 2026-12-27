package dev.orogin.lumenhome.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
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
import android.util.DisplayMetrics
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

sealed class IconFill {
    object MaskOnly : IconFill()
    data class SolidFill(val color: Int) : IconFill()
    data class ScaleToCover(val scale: Float) : IconFill()
    object Plate : IconFill()
}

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
        val name = "${pkg}_${it.activityInfo.name}_${updated}_${iconPx}_sq2.png"
        used.add(name)
        val file = File(dir, name)
        val icon = BitmapFactory.decodeFile(file.path)
            ?: renderAppIcon(pm, it, iconPx, mask).also { bitmap -> saveIcon(file, bitmap) }
        AppEntry(it.loadLabel(pm).toString(), ComponentName(pkg, it.activityInfo.name), icon)
    }
    dir.listFiles()?.forEach { if (it.name !in used) it.delete() }
    return apps.sortedBy { it.label.lowercase() }
}

private fun renderAppIcon(pm: PackageManager, info: ResolveInfo, size: Int, mask: Bitmap): Bitmap {
    val raw = loadRawIcon(pm, info)
    return runCatching { renderSquircleIcon(raw, size, mask) }
        .getOrElse { renderSquircleIcon(info.loadIcon(pm), size, mask) }
}

private fun loadRawIcon(pm: PackageManager, info: ResolveInfo): Drawable {
    val pkg = info.activityInfo.packageName
    val resId = info.activityInfo.iconResource
    if (resId != 0) {
        val raw = runCatching {
            pm.getResourcesForApplication(pkg)
                .getDrawableForDensity(resId, DisplayMetrics.DENSITY_XXHIGH, null)
        }.getOrNull()
        if (raw != null) return raw
    }
    return info.loadIcon(pm)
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

/** Pure-Kotlin detector for opaque squares, solid-edge circles, multi-color circles, and floating glyphs. */
fun analyzeIconPixels(pixels: IntArray, w: Int, h: Int): IconFill {
    if (w < 8 || h < 8 || pixels.size < w * h) return IconFill.MaskOnly
    fun alphaAt(x: Int, y: Int): Int = (pixels[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)] ushr 24) and 255
    fun cornerOpaque(cx: Int, cy: Int): Boolean =
        alphaAt(cx, cy) >= 200 || alphaAt(cx + if (cx == 0) 1 else -1, cy + if (cy == 0) 1 else -1) >= 200
    val cornersOpaque = cornerOpaque(0, 0) && cornerOpaque(w - 1, 0) &&
        cornerOpaque(0, h - 1) && cornerOpaque(w - 1, h - 1)
    if (cornersOpaque) return IconFill.MaskOnly

    val cx = (w - 1) / 2f
    val cy = (h - 1) / 2f
    val half = min(w, h) / 2f
    val stepIn = maxOf(2, min(w, h) / 26)
    val dirs = arrayOf(
        0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f,
        -0.7071f to -0.7071f, 0.7071f to -0.7071f, -0.7071f to 0.7071f, 0.7071f to 0.7071f
    )
    val radii = FloatArray(dirs.size)
    val samples = ArrayList<Int>(dirs.size)
    val maxDist = if (w == h) half * 1.42f else maxOf(w, h) * 0.75f
    for (i in dirs.indices) {
        val (dx, dy) = dirs[i]
        var hit = -1f
        var hitX = 0
        var hitY = 0
        var dist = maxDist
        while (dist >= half * 0.3f) {
            val px = (cx + dx * dist).roundToInt()
            val py = (cy + dy * dist).roundToInt()
            if (px in 0 until w && py in 0 until h && alphaAt(px, py) >= 220) {
                hit = dist / half
                hitX = px
                hitY = py
                break
            }
            dist -= 1f
        }
        if (hit < 0f) return IconFill.Plate
        radii[i] = hit
        val sx = (hitX - dx * stepIn).roundToInt().coerceIn(0, w - 1)
        val sy = (hitY - dy * stepIn).roundToInt().coerceIn(0, h - 1)
        if (alphaAt(sx, sy) >= 220) samples.add(pixels[sy * w + sx])
    }

    val avgCard = (radii[0] + radii[1] + radii[2] + radii[3]) / 4f
    val minDiag = minOf(radii[4], radii[5], radii[6], radii[7])
    if (avgCard < 0.65f || minDiag < 0.60f) return IconFill.Plate

    if (samples.size >= 6) {
        val dominant = dominantSolidColor(samples, 22)
        if (dominant != null) return IconFill.SolidFill(dominant)
    }

    // At 45 deg, a superellipse (n=4.2) corner sits at ~1.20 * half from center.
    if (minDiag >= 1.19f) return IconFill.MaskOnly
    val scale = (1.21f / minDiag).coerceIn(1.12f, 1.60f)
    return IconFill.ScaleToCover(scale)
}

private fun dominantSolidColor(samples: List<Int>, tolerance: Int): Int? {
    var bestCluster: List<Int> = emptyList()
    for (seed in samples) {
        val sr = (seed shr 16) and 255
        val sg = (seed shr 8) and 255
        val sb = seed and 255
        val matches = samples.filter { c ->
            abs(((c shr 16) and 255) - sr) <= tolerance &&
                abs(((c shr 8) and 255) - sg) <= tolerance &&
                abs((c and 255) - sb) <= tolerance
        }
        if (matches.size > bestCluster.size) bestCluster = matches
    }
    if (bestCluster.size * 4 < samples.size * 3) return null
    var r = 0
    var g = 0
    var b = 0
    for (c in bestCluster) {
        r += (c shr 16) and 255
        g += (c shr 8) and 255
        b += c and 255
    }
    val n = bestCluster.size
    return (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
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
    val srcAtop = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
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
        return out
    }

    val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val rawCanvas = Canvas(raw)
    drawable.setBounds(0, 0, size, size)
    drawable.draw(rawCanvas)
    val pixels = IntArray(size * size)
    raw.getPixels(pixels, 0, size, 0, 0, size, size)
    val fill = analyzeIconPixels(pixels, size, size)
    canvas.drawBitmap(mask, 0f, 0f, null)
    when (fill) {
        is IconFill.MaskOnly -> canvas.drawBitmap(raw, 0f, 0f, srcIn)
        is IconFill.SolidFill -> {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fill.color
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
            canvas.drawBitmap(raw, 0f, 0f, srcAtop)
        }
        is IconFill.ScaleToCover -> {
            canvas.save()
            val half = size / 2f
            canvas.scale(fill.scale, fill.scale, half, half)
            canvas.drawBitmap(raw, 0f, 0f, srcIn)
            canvas.restore()
        }
        is IconFill.Plate -> {
            val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, size.toFloat(),
                    0xFFF8F9FC.toInt(), 0xFFE6E9F0.toInt(),
                    Shader.TileMode.CLAMP
                )
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), plate)
            val box = size * 0.76f
            val iw = drawable.intrinsicWidth.toFloat()
            val ih = drawable.intrinsicHeight.toFloat()
            val drawW = if (iw > 0f && ih > 0f) iw * minOf(box / iw, box / ih) else box
            val drawH = if (iw > 0f && ih > 0f) ih * minOf(box / iw, box / ih) else box
            val left = ((size - drawW) / 2f).roundToInt()
            val top = ((size - drawH) / 2f).roundToInt()
            raw.eraseColor(0)
            drawable.setBounds(left, top, (left + drawW).roundToInt(), (top + drawH).roundToInt())
            drawable.draw(rawCanvas)
            canvas.drawBitmap(raw, 0f, 0f, srcAtop)
        }
    }
    raw.recycle()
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
