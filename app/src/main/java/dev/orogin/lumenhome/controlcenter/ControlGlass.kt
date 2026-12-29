package dev.orogin.lumenhome.controlcenter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import dev.orogin.lumenhome.island.IslandBackdrop
import dev.orogin.lumenhome.launcher.Glass
import java.lang.ref.WeakReference
import kotlin.math.abs

/** Builds a continuous superellipse (squircle) path into [out] without allocations. */
internal fun buildSuperellipsePath(
    out: Path,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radius: Float
) {
    out.reset()
    val w = right - left
    val h = bottom - top
    if (w <= 0f || h <= 0f) return
    val k = ControlCenterMath.superellipseCornerK(radius, w, h)
    val c = k * 0.36f
    out.moveTo(left + k, top)
    out.lineTo(right - k, top)
    out.cubicTo(right - c, top, right, top + c, right, top + k)
    out.lineTo(right, bottom - k)
    out.cubicTo(right, bottom - c, right - c, bottom, right - k, bottom)
    out.lineTo(left + k, bottom)
    out.cubicTo(left + c, bottom, left, bottom - c, left, bottom - k)
    out.lineTo(left, top + k)
    out.cubicTo(left, top + c, left + c, top, left + k, top)
    out.close()
}

/**
 * Zero-allocation Liquid Glass surface painter with continuous superellipse corners,
 * lighter ~18% glass fill, soft top sheen, and crisp 1dp diagonal specular rim.
 */
internal class GlassSurfacePainter(density: Float, private val radiusPx: Float) {
    private val strokeWidthPx = 1f * density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GLASS_INACTIVE_FILL }
    private val sheenShader = LinearGradient(
        0f, 0f, 0f, 1f, 0x26FFFFFF, 0x06FFFFFF, Shader.TileMode.CLAMP
    )
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sheenShader }
    private val sheenMatrix = Matrix()

    private val rimShader = LinearGradient(
        0f, 0f, 1f, 1f,
        intArrayOf(0x80FFFFFF.toInt(), 0x1CFFFFFF, 0x42FFFFFF),
        floatArrayOf(0f, 0.48f, 1f),
        Shader.TileMode.CLAMP
    )
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
        shader = rimShader
    }
    private val rimMatrix = Matrix()
    private val fillPath = Path()
    private val strokePath = Path()
    private var lastW = -1
    private var lastH = -1

    private fun ensurePaths(width: Int, height: Int) {
        if (width == lastW && height == lastH) return
        lastW = width
        lastH = height
        val w = width.toFloat()
        val h = height.toFloat()
        val half = strokeWidthPx / 2f
        buildSuperellipsePath(fillPath, 0f, 0f, w, h, radiusPx)
        buildSuperellipsePath(strokePath, half, half, w - half, h - half, maxOf(0f, radiusPx - half))

        sheenMatrix.setScale(1f, h)
        sheenShader.setLocalMatrix(sheenMatrix)

        val sw = maxOf(1f, w - strokeWidthPx)
        val sh = maxOf(1f, h - strokeWidthPx)
        val rimEndX = if (sw > sh * 1.6f) sh * 1.2f else sw
        rimMatrix.setScale(rimEndX, sh)
        rimMatrix.postTranslate(half, half)
        rimShader.setLocalMatrix(rimMatrix)
    }

    fun getClipPath(width: Int, height: Int): Path {
        ensurePaths(width, height)
        return fillPath
    }

    fun draw(canvas: Canvas, width: Int, height: Int, fillColor: Int = GLASS_INACTIVE_FILL, drawSheen: Boolean = true) {
        if (width <= 0 || height <= 0) return
        ensurePaths(width, height)
        fillPaint.color = fillColor
        canvas.drawPath(fillPath, fillPaint)
        if (drawSheen) {
            canvas.drawPath(fillPath, sheenPaint)
        }
        canvas.drawPath(strokePath, rimPaint)
    }

    companion object {
        const val GLASS_INACTIVE_FILL = 0x2EFFFFFF // ~18% white frosted glass
        const val GLASS_ACTIVE_FILL = 0xF2FFFFFF.toInt() // crisp white active state
        const val CIRCLE_INACTIVE_FILL = 0x33FFFFFF // clearly visible inactive circle (~20% white)
        const val CIRCLE_RIM_COLOR = 0x38FFFFFF
        const val DARK_ICON_COLOR = 0xFF141820.toInt()
    }
}

/** Fullscreen cached blurred wallpaper backdrop with a lighter dark veil (never a screen capture). */
internal class BackdropBlurView(context: Context) : View(context) {
    private var cachedBlurRef: WeakReference<Bitmap>? = null
    private var blurShader: BitmapShader? = null
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurMatrix = Matrix()
    private val tintPaint = Paint().apply { color = 0x590B0E14 } // ~35% veil so wallpaper glows through
    private val fallbackPaint = Paint().apply { color = 0x99121620.toInt() }
    private val screenLoc = IntArray(2)
    private var screenOffsetX = 0
    private var screenOffsetY = 0
    private var fullScreenW = 0
    private var fullScreenH = 0

    init {
        isForceDarkAllowed = false
        fitsSystemWindows = false
        updateDisplayBounds()
    }

    private fun updateDisplayBounds() {
        val dm = resources.displayMetrics
        fullScreenW = dm.widthPixels
        fullScreenH = dm.heightPixels
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateDisplayBounds()
        getLocationOnScreen(screenLoc)
        screenOffsetX = screenLoc[0]
        screenOffsetY = screenLoc[1]
    }

    override fun onDraw(canvas: Canvas) {
        val blur = IslandBackdrop.getBlur()
        if (blur != null) {
            if (cachedBlurRef?.get() !== blur) {
                cachedBlurRef = WeakReference(blur)
                blurShader = BitmapShader(blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                blurPaint.shader = blurShader
            }
            val shader = blurShader
            if (shader != null) {
                val crop = ControlCenterMath.backdropCrop(
                    viewWidth = width,
                    viewHeight = height,
                    fullScreenWidth = fullScreenW,
                    fullScreenHeight = fullScreenH,
                    blurWidth = blur.width,
                    blurHeight = blur.height,
                    minScale = Glass.SCALE,
                    screenOffsetX = screenOffsetX,
                    screenOffsetY = screenOffsetY
                )
                blurMatrix.setScale(crop.scale, crop.scale)
                blurMatrix.postTranslate(crop.dx, crop.dy)
                shader.setLocalMatrix(blurMatrix)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), blurPaint)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tintPaint)
                return
            }
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fallbackPaint)
    }
}

internal enum class ControlIconKind {
    WIFI, DATA, HOTSPOT, AIRPLANE,
    BLUETOOTH, RINGER_NORMAL, RINGER_VIBRATE, RINGER_SILENT,
    DND, TORCH, ROTATE, LOCATION, DISPLAY,
    ALARM, BATTERY_SAVER, CAMERA, CALCULATOR,
    SETTINGS, CHEVRON_RIGHT, MUSIC_NOTE,
    BRIGHTNESS, VOLUME,
    PREV, PLAY, PAUSE, NEXT
}

/** Original Canvas-drawn geometric icons for Control Center (zero allocations in draw). */
internal class ControlGlyphView(
    context: Context,
    private var kind: ControlIconKind,
    color: Int = Color.WHITE
) : View(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    init {
        isForceDarkAllowed = false
    }

    fun setState(nextKind: ControlIconKind, color: Int) {
        if (kind != nextKind || fillPaint.color != color) {
            kind = nextKind
            fillPaint.color = color
            strokePaint.color = color
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val u = s / 24f
        strokePaint.strokeWidth = 1.9f * u

        when (kind) {
            ControlIconKind.WIFI -> {
                canvas.drawCircle(cx, cy + 6.5f * u, 1.7f * u, fillPaint)
                for (r in floatArrayOf(5.5f, 9.5f)) {
                    val rr = r * u
                    rect.set(cx - rr, cy + 6.5f * u - rr, cx + rr, cy + 6.5f * u + rr)
                    canvas.drawArc(rect, -135f, 90f, false, strokePaint)
                }
            }
            ControlIconKind.DATA -> {
                canvas.drawLine(cx - 4f * u, cy + 6f * u, cx - 4f * u, cy - 6f * u, strokePaint)
                canvas.drawLine(cx - 7f * u, cy - 3f * u, cx - 4f * u, cy - 6f * u, strokePaint)
                canvas.drawLine(cx - 1f * u, cy - 3f * u, cx - 4f * u, cy - 6f * u, strokePaint)
                canvas.drawLine(cx + 4f * u, cy - 6f * u, cx + 4f * u, cy + 6f * u, strokePaint)
                canvas.drawLine(cx + 1f * u, cy + 3f * u, cx + 4f * u, cy + 6f * u, strokePaint)
                canvas.drawLine(cx + 7f * u, cy + 3f * u, cx + 4f * u, cy + 6f * u, strokePaint)
            }
            ControlIconKind.HOTSPOT -> {
                canvas.drawCircle(cx, cy, 2f * u, fillPaint)
                for (r in floatArrayOf(5.5f, 9f)) {
                    val rr = r * u
                    rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
                    canvas.drawArc(rect, -50f, 100f, false, strokePaint)
                    canvas.drawArc(rect, 130f, 100f, false, strokePaint)
                }
            }
            ControlIconKind.AIRPLANE -> {
                path.reset()
                path.moveTo(cx, cy - 9f * u)
                path.lineTo(cx + 2f * u, cy - 2.5f * u)
                path.lineTo(cx + 8.5f * u, cy + 1.5f * u)
                path.lineTo(cx + 8.5f * u, cy + 3.5f * u)
                path.lineTo(cx + 2f * u, cy + 1.5f * u)
                path.lineTo(cx + 2f * u, cy + 6f * u)
                path.lineTo(cx + 4.5f * u, cy + 7.5f * u)
                path.lineTo(cx + 4.5f * u, cy + 9f * u)
                path.lineTo(cx, cy + 7.5f * u)
                path.lineTo(cx - 4.5f * u, cy + 9f * u)
                path.lineTo(cx - 4.5f * u, cy + 7.5f * u)
                path.lineTo(cx - 2f * u, cy + 6f * u)
                path.lineTo(cx - 2f * u, cy + 1.5f * u)
                path.lineTo(cx - 8.5f * u, cy + 3.5f * u)
                path.lineTo(cx - 8.5f * u, cy + 1.5f * u)
                path.lineTo(cx - 2f * u, cy - 2.5f * u)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            ControlIconKind.BLUETOOTH -> {
                path.reset()
                path.moveTo(cx - 4.5f * u, cy - 4f * u)
                path.lineTo(cx + 4.5f * u, cy + 4f * u)
                path.lineTo(cx, cy + 8.5f * u)
                path.lineTo(cx, cy - 8.5f * u)
                path.lineTo(cx + 4.5f * u, cy - 4f * u)
                path.lineTo(cx - 4.5f * u, cy + 4f * u)
                canvas.drawPath(path, strokePaint)
            }
            ControlIconKind.RINGER_NORMAL, ControlIconKind.RINGER_VIBRATE, ControlIconKind.RINGER_SILENT -> {
                path.reset()
                path.moveTo(cx - 6f * u, cy + 3.5f * u)
                path.lineTo(cx - 4.5f * u, cy - 2.5f * u)
                path.quadTo(cx, cy - 8.5f * u, cx + 4.5f * u, cy - 2.5f * u)
                path.lineTo(cx + 6f * u, cy + 3.5f * u)
                path.close()
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx, cy + 6.5f * u, 1.5f * u, fillPaint)
                if (kind == ControlIconKind.RINGER_SILENT) {
                    canvas.drawLine(cx - 7.5f * u, cy - 7f * u, cx + 7.5f * u, cy + 7.5f * u, strokePaint)
                } else if (kind == ControlIconKind.RINGER_VIBRATE) {
                    canvas.drawLine(cx - 8.5f * u, cy - 3f * u, cx - 8.5f * u, cy + 2f * u, strokePaint)
                    canvas.drawLine(cx + 8.5f * u, cy - 3f * u, cx + 8.5f * u, cy + 2f * u, strokePaint)
                }
            }
            ControlIconKind.DND -> {
                path.reset()
                rect.set(cx - 7f * u, cy - 7f * u, cx + 7f * u, cy + 7f * u)
                path.arcTo(rect, 35f, 240f, false)
                path.quadTo(cx - 1f * u, cy + 1f * u, cx + 5.7f * u, cy + 4f * u)
                path.close()
                canvas.drawPath(path, strokePaint)
            }
            ControlIconKind.TORCH -> {
                rect.set(cx - 4.5f * u, cy - 8f * u, cx + 4.5f * u, cy - 4f * u)
                canvas.drawRoundRect(rect, 1.2f * u, 1.2f * u, strokePaint)
                rect.set(cx - 2.8f * u, cy - 4f * u, cx + 2.8f * u, cy + 8.5f * u)
                canvas.drawRoundRect(rect, 1.4f * u, 1.4f * u, strokePaint)
                canvas.drawCircle(cx, cy + 1f * u, 1.1f * u, fillPaint)
            }
            ControlIconKind.ROTATE -> {
                rect.set(cx - 7f * u, cy - 7f * u, cx + 7f * u, cy + 7f * u)
                canvas.drawArc(rect, -60f, 280f, false, strokePaint)
                canvas.drawLine(cx + 3.5f * u, cy - 9f * u, cx + 3.5f * u, cy - 4f * u, strokePaint)
                canvas.drawLine(cx + 3.5f * u, cy - 4f * u, cx + 8f * u, cy - 4f * u, strokePaint)
            }
            ControlIconKind.LOCATION -> {
                path.reset()
                path.moveTo(cx, cy + 8.5f * u)
                path.quadTo(cx - 6.8f * u, cy + 1f * u, cx - 6.5f * u, cy - 2.5f * u)
                rect.set(cx - 6.5f * u, cy - 9f * u, cx + 6.5f * u, cy + 4f * u)
                path.arcTo(rect, 180f, 180f, false)
                path.quadTo(cx + 6.8f * u, cy + 1f * u, cx, cy + 8.5f * u)
                path.close()
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx, cy - 2.5f * u, 2f * u, fillPaint)
            }
            ControlIconKind.DISPLAY -> {
                rect.set(cx - 8.5f * u, cy - 6f * u, cx + 8.5f * u, cy + 5f * u)
                canvas.drawRoundRect(rect, 2f * u, 2f * u, strokePaint)
                canvas.drawLine(cx, cy + 5f * u, cx, cy + 8.5f * u, strokePaint)
                canvas.drawLine(cx - 4.5f * u, cy + 8.5f * u, cx + 4.5f * u, cy + 8.5f * u, strokePaint)
            }
            ControlIconKind.ALARM -> {
                val acy = cy + 1f * u
                canvas.drawCircle(cx, acy, 6.6f * u, strokePaint)
                canvas.drawLine(cx - 8f * u, cy - 5.2f * u, cx - 4.4f * u, cy - 8.2f * u, strokePaint)
                canvas.drawLine(cx + 4.4f * u, cy - 8.2f * u, cx + 8f * u, cy - 5.2f * u, strokePaint)
                canvas.drawLine(cx - 4.6f * u, cy + 6.6f * u, cx - 6.2f * u, cy + 8.6f * u, strokePaint)
                canvas.drawLine(cx + 4.6f * u, cy + 6.6f * u, cx + 6.2f * u, cy + 8.6f * u, strokePaint)
                canvas.drawLine(cx, acy, cx, acy - 3.8f * u, strokePaint)
                canvas.drawLine(cx, acy, cx + 2.8f * u, acy + 1.6f * u, strokePaint)
            }
            ControlIconKind.BATTERY_SAVER -> {
                rect.set(cx - 2.4f * u, cy - 8.6f * u, cx + 2.4f * u, cy - 6.4f * u)
                canvas.drawRoundRect(rect, 0.8f * u, 0.8f * u, fillPaint)
                rect.set(cx - 5.2f * u, cy - 6.2f * u, cx + 5.2f * u, cy + 8.4f * u)
                canvas.drawRoundRect(rect, 2f * u, 2f * u, strokePaint)
                path.reset()
                path.moveTo(cx + 0.8f * u, cy - 3.6f * u)
                path.lineTo(cx - 2.2f * u, cy + 1.2f * u)
                path.lineTo(cx + 0.2f * u, cy + 1.2f * u)
                path.lineTo(cx - 0.8f * u, cy + 5.6f * u)
                path.lineTo(cx + 2.2f * u, cy + 0.8f * u)
                path.lineTo(cx - 0.2f * u, cy + 0.8f * u)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            ControlIconKind.CAMERA -> {
                path.reset()
                path.moveTo(cx - 8.5f * u, cy - 3.5f * u)
                path.lineTo(cx - 4f * u, cy - 3.5f * u)
                path.lineTo(cx - 2.6f * u, cy - 6.6f * u)
                path.lineTo(cx + 2.6f * u, cy - 6.6f * u)
                path.lineTo(cx + 4f * u, cy - 3.5f * u)
                path.lineTo(cx + 8.5f * u, cy - 3.5f * u)
                path.lineTo(cx + 8.5f * u, cy + 7f * u)
                path.lineTo(cx - 8.5f * u, cy + 7f * u)
                path.close()
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx, cy + 1.8f * u, 3.1f * u, strokePaint)
            }
            ControlIconKind.CALCULATOR -> {
                rect.set(cx - 6.8f * u, cy - 8.2f * u, cx + 6.8f * u, cy + 8.2f * u)
                canvas.drawRoundRect(rect, 2f * u, 2f * u, strokePaint)
                rect.set(cx - 4.2f * u, cy - 5.6f * u, cx + 4.2f * u, cy - 2.6f * u)
                canvas.drawRoundRect(rect, 0.8f * u, 0.8f * u, fillPaint)
                val dotR = 1.25f * u
                canvas.drawCircle(cx - 2.8f * u, cy + 1f * u, dotR, fillPaint)
                canvas.drawCircle(cx + 2.8f * u, cy + 1f * u, dotR, fillPaint)
                canvas.drawCircle(cx - 2.8f * u, cy + 4.8f * u, dotR, fillPaint)
                canvas.drawCircle(cx + 2.8f * u, cy + 4.8f * u, dotR, fillPaint)
            }
            ControlIconKind.SETTINGS -> {
                // Original rounded hexagon gear outline.
                path.reset()
                val r = 7.6f * u
                for (i in 0 until 6) {
                    val angle = i * Math.PI / 3.0 - Math.PI / 2.0
                    val x = cx + (Math.cos(angle) * r).toFloat()
                    val y = cy + (Math.sin(angle) * r).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx, cy, 2.7f * u, strokePaint)
            }
            ControlIconKind.CHEVRON_RIGHT -> {
                canvas.drawLine(cx - 2.5f * u, cy - 4.5f * u, cx + 2.5f * u, cy, strokePaint)
                canvas.drawLine(cx + 2.5f * u, cy, cx - 2.5f * u, cy + 4.5f * u, strokePaint)
            }
            ControlIconKind.MUSIC_NOTE -> {
                canvas.drawCircle(cx - 3.5f * u, cy + 5.5f * u, 2.8f * u, fillPaint)
                canvas.drawLine(cx - 1f * u, cy + 5.5f * u, cx - 1f * u, cy - 7f * u, strokePaint)
                canvas.drawLine(cx - 1f * u, cy - 7f * u, cx + 6f * u, cy - 5f * u, strokePaint)
                canvas.drawLine(cx + 6f * u, cy - 5f * u, cx + 6f * u, cy + 4f * u, strokePaint)
                canvas.drawCircle(cx + 3.5f * u, cy + 4f * u, 2.6f * u, fillPaint)
            }
            ControlIconKind.BRIGHTNESS -> {
                canvas.drawCircle(cx, cy, 4f * u, fillPaint)
                val inner = 6.5f * u
                val outer = 9f * u
                for (i in 0 until 8) {
                    val angle = i * Math.PI / 4.0
                    val cos = Math.cos(angle).toFloat()
                    val sin = Math.sin(angle).toFloat()
                    canvas.drawLine(cx + cos * inner, cy + sin * inner, cx + cos * outer, cy + sin * outer, strokePaint)
                }
            }
            ControlIconKind.VOLUME -> {
                path.reset()
                path.moveTo(cx - 7.5f * u, cy - 2.8f * u)
                path.lineTo(cx - 3.5f * u, cy - 2.8f * u)
                path.lineTo(cx + 1.5f * u, cy - 7f * u)
                path.lineTo(cx + 1.5f * u, cy + 7f * u)
                path.lineTo(cx - 3.5f * u, cy + 2.8f * u)
                path.lineTo(cx - 7.5f * u, cy + 2.8f * u)
                path.close()
                canvas.drawPath(path, fillPaint)
                rect.set(cx + 1f * u, cy - 4f * u, cx + 5.5f * u, cy + 4f * u)
                canvas.drawArc(rect, -55f, 110f, false, strokePaint)
                rect.set(cx + 1f * u, cy - 7.5f * u, cx + 9f * u, cy + 7.5f * u)
                canvas.drawArc(rect, -55f, 110f, false, strokePaint)
            }
            ControlIconKind.PREV -> {
                val barW = 2.4f * u
                rect.set(cx - 7f * u, cy - 6f * u, cx - 7f * u + barW, cy + 6f * u)
                canvas.drawRoundRect(rect, 0.8f * u, 0.8f * u, fillPaint)
                path.reset()
                path.moveTo(cx - 3.8f * u, cy)
                path.lineTo(cx + 7f * u, cy - 6f * u)
                path.lineTo(cx + 7f * u, cy + 6f * u)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            ControlIconKind.NEXT -> {
                val barW = 2.4f * u
                rect.set(cx + 7f * u - barW, cy - 6f * u, cx + 7f * u, cy + 6f * u)
                canvas.drawRoundRect(rect, 0.8f * u, 0.8f * u, fillPaint)
                path.reset()
                path.moveTo(cx + 3.8f * u, cy)
                path.lineTo(cx - 7f * u, cy - 6f * u)
                path.lineTo(cx - 7f * u, cy + 6f * u)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            ControlIconKind.PLAY -> {
                path.reset()
                path.moveTo(cx - 4.5f * u, cy - 7f * u)
                path.lineTo(cx + 7f * u, cy)
                path.lineTo(cx - 4.5f * u, cy + 7f * u)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            ControlIconKind.PAUSE -> {
                rect.set(cx - 5.5f * u, cy - 6.5f * u, cx - 1.5f * u, cy + 6.5f * u)
                canvas.drawRoundRect(rect, 1.2f * u, 1.2f * u, fillPaint)
                rect.set(cx + 1.5f * u, cy - 6.5f * u, cx + 5.5f * u, cy + 6.5f * u)
                canvas.drawRoundRect(rect, 1.2f * u, 1.2f * u, fillPaint)
            }
        }
    }
}

/** Tall superellipse glass vertical slider with light track, bright white fill, and dark icon. */
internal class VerticalSliderView(
    context: Context,
    private val iconKind: ControlIconKind,
    private val onFractionChanged: (Float, Boolean) -> Unit,
    private val onIconTap: (() -> Unit)? = null
) : View(context) {
    private val d = resources.displayMetrics.density
    private val radius = 26f * d
    private val surface = GlassSurfacePainter(d, radius)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GlassSurfacePainter.GLASS_ACTIVE_FILL }
    private val fillRect = RectF()
    private val iconDrawable = ControlGlyphView(context, iconKind, GlassSurfacePainter.DARK_ICON_COLOR)

    private var fraction = 0.5f
    private var downY = 0f
    private var dragging = false

    init {
        isForceDarkAllowed = false
        isClickable = true
        isFocusable = true
    }

    fun setFraction(value: Float) {
        val next = value.coerceIn(0f, 1f)
        if (abs(next - fraction) >= 0.002f) {
            fraction = next
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val iconSize = (24 * d).toInt()
        iconDrawable.measure(
            MeasureSpec.makeMeasureSpec(iconSize, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(iconSize, MeasureSpec.EXACTLY)
        )
        iconDrawable.layout(0, 0, iconSize, iconSize)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        surface.draw(canvas, width, height, GlassSurfacePainter.GLASS_INACTIVE_FILL, drawSheen = true)

        val clip = surface.getClipPath(width, height)
        val save = canvas.save()
        canvas.clipPath(clip)
        val fillTop = h * (1f - fraction)
        fillRect.set(0f, fillTop, w, h)
        canvas.drawRect(fillRect, fillPaint)
        canvas.restoreToCount(save)

        val iconColor = if (fraction > 0.18f) GlassSurfacePainter.DARK_ICON_COLOR else Color.WHITE
        iconDrawable.setState(iconKind, iconColor)
        val iconSave = canvas.save()
        canvas.translate((w - iconDrawable.width) / 2f, h - iconDrawable.height - 16f * d)
        iconDrawable.draw(canvas)
        canvas.restoreToCount(iconSave)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val h = height.toFloat().coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downY = event.y
                dragging = false
                if (onIconTap != null && event.y > h - 50f * d) {
                    return true
                }
                val next = (1f - event.y / h).coerceIn(0f, 1f)
                fraction = next
                invalidate()
                onFractionChanged(next, false)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.y - downY) > 6f * d) dragging = true
                if (dragging) {
                    val next = (1f - event.y / h).coerceIn(0f, 1f)
                    fraction = next
                    invalidate()
                    onFractionChanged(next, false)
                }
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!dragging && onIconTap != null && event.y > h - 50f * d) {
                    performClick()
                    onIconTap.invoke()
                } else {
                    val next = (1f - event.y / h).coerceIn(0f, 1f)
                    fraction = next
                    invalidate()
                    onFractionChanged(next, true)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
