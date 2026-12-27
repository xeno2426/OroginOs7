package dev.orogin.lumenhome.launcher

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import java.io.File
import kotlin.math.roundToInt

object Glass {
    const val SCALE = 4f
    private fun file(context: Context) = File(context.filesDir, "wallpaper.jpg")

    /** Call off the main thread. */
    fun save(context: Context, uri: Uri, width: Int, height: Int) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val full = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val s = maxOf(width / info.size.width.toFloat(), height / info.size.height.toFloat())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize(
                (info.size.width * s).roundToInt().coerceAtLeast(width),
                (info.size.height * s).roundToInt().coerceAtLeast(height))
        }
        val crop = Bitmap.createBitmap(full, (full.width - width) / 2, (full.height - height) / 2, width, height)
        file(context).outputStream().use { crop.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    }

    /** Sharp wallpaper and its quarter-size blur. Call off the main thread. */
    fun load(context: Context, width: Int, height: Int): Pair<Bitmap, Bitmap> {
        val sharp = BitmapFactory.decodeFile(file(context).path) ?: gradient(width, height)
        val small = Bitmap.createScaledBitmap(sharp, width / 4, height / 4, true)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        boxBlur(pixels, small.width, small.height, 6)
        return sharp to Bitmap.createBitmap(pixels, small.width, small.height, Bitmap.Config.ARGB_8888)
    }

    private fun gradient(width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val colors = intArrayOf(0xFF1B2A6B.toInt(), 0xFF7A3E9D.toInt(), 0xFF0E6E78.toInt())
        val paint = Paint()
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors, null, Shader.TileMode.CLAMP)
        Canvas(out).drawPaint(paint)
        return out
    }
}

/** Three box-blur passes, close to a Gaussian. */
fun boxBlur(pixels: IntArray, w: Int, h: Int, radius: Int) {
    val temp = IntArray(pixels.size)
    repeat(3) {
        blurPass(pixels, temp, w, h, radius)
        blurPass(temp, pixels, h, w, radius)
    }
}

/** Blurs the rows of src and writes them transposed into dst. */
private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
    val size = 2 * r + 1
    for (y in 0 until h) {
        val row = y * w
        var red = 0
        var green = 0
        var blue = 0
        for (i in -r..r) {
            val c = src[row + i.coerceIn(0, w - 1)]
            red += c shr 16 and 255
            green += c shr 8 and 255
            blue += c and 255
        }
        for (x in 0 until w) {
            dst[x * h + y] = -0x1000000 or ((red / size) shl 16) or ((green / size) shl 8) or (blue / size)
            val add = src[row + (x + r + 1).coerceAtMost(w - 1)]
            val sub = src[row + (x - r).coerceAtLeast(0)]
            red += (add shr 16 and 255) - (sub shr 16 and 255)
            green += (add shr 8 and 255) - (sub shr 8 and 255)
            blue += (add and 255) - (sub and 255)
        }
    }
}

/** Draws the part of the wallpaper that sits behind [host]. */
class GlassDrawable(
    private val host: View,
    bitmap: Bitmap,
    private val scale: Float,
    private val radius: Float,
    tint: Int,
    private val border: Boolean,
    private val sheenTop: Int = 0x20FFFFFF,
    private val sheenBottom: Int = 0x05FFFFFF,
    rimStart: Int = 0x55FFFFFF,
    rimMid: Int = 0x08FFFFFF,
    rimEnd: Int = 0x25FFFFFF,
    borderWidthDp: Float = 1.2f
) : Drawable() {
    private val location = IntArray(2)
    private val matrix = Matrix()
    private val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).also { it.shader = shader }
    private val overlay = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = tint }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.style = Paint.Style.STROKE
        it.strokeWidth = borderWidthDp * host.resources.displayMetrics.density
    }
    private val rimColors = intArrayOf(rimStart, rimMid, rimEnd)
    private val rimStops = floatArrayOf(0f, 0.5f, 1f)
    private val rect = RectF()
    private val strokeRect = RectF()
    private var strokeRadius = radius

    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        val half = stroke.strokeWidth / 2f
        strokeRect.set(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half)
        strokeRadius = maxOf(0f, radius - half)
        if (border && rect.width() > 0f && rect.height() > 0f) {
            sheen.shader = LinearGradient(
                0f, rect.top, 0f, rect.bottom, sheenTop, sheenBottom, Shader.TileMode.CLAMP
            )
            val endX = if (strokeRect.width() > strokeRect.height() * 1.6f) {
                strokeRect.left + strokeRect.height() * 1.2f
            } else {
                strokeRect.right
            }
            stroke.shader = LinearGradient(
                strokeRect.left, strokeRect.top, endX, strokeRect.bottom,
                rimColors, rimStops, Shader.TileMode.CLAMP
            )
        }
    }

    override fun draw(canvas: Canvas) {
        host.getLocationInWindow(location)
        matrix.setScale(scale, scale)
        matrix.postTranslate(-location[0].toFloat(), -location[1].toFloat())
        shader.setLocalMatrix(matrix)
        canvas.drawRoundRect(rect, radius, radius, fill)
        canvas.drawRoundRect(rect, radius, radius, overlay)
        if (border) {
            canvas.drawRoundRect(rect, radius, radius, sheen)
            canvas.drawRoundRect(strokeRect, strokeRadius, strokeRadius, stroke)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
