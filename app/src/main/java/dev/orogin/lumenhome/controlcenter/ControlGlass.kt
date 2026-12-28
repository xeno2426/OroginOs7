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

/**
 * Reusable zero-allocation Liquid Glass surface painter for Control Center cards/tiles.
 * Uses normalized 0..1 sheen and diagonal 3-stop rim (#55FFFFFF -> #08FFFFFF -> #25FFFFFF).
 */
internal class GlassSurfacePainter(density: Float, private val radiusPx: Float) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
    private val sheenShader = LinearGradient(
        0f, 0f, 0f, 1f, 0x20FFFFFF, 0x05FFFFFF, Shader.TileMode.CLAMP
    )
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sheenShader }
    private val sheenMatrix = Matrix()

    private val rimShader = LinearGradient(
        0f, 0f, 1f, 1f,
        intArrayOf(0x55FFFFFF, 0x08FFFFFF, 0x25FFFFFF),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP
    )
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        shader = rimShader
    }
    private val rimMatrix = Matrix()
    private val rect = RectF()
    private val strokeRect = RectF()

    fun draw(canvas: Canvas, width: Int, height: Int, fillColor: Int) {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val r = minOf(radiusPx, minOf(w, h) / 2f)
        rect.set(0f, 0f, w, h)
        fillPaint.color = fillColor
        canvas.drawRoundRect(rect, r, r, fillPaint)

        sheenMatrix.setScale(1f, h)
        sheenShader.setLocalMatrix(sheenMatrix)
        canvas.drawRoundRect(rect, r, r, sheenPaint)

        val half = rimPaint.strokeWidth / 2f
        strokeRect.set(half, half, w - half, h - half)
        val sw = maxOf(1f, strokeRect.width())
        val sh = maxOf(1f, strokeRect.height())
        val rimEndX = if (sw > sh * 1.6f) sh * 1.2f else sw
        rimMatrix.setScale(rimEndX, sh)
        rimMatrix.postTranslate(half, half)
        rimShader.setLocalMatrix(rimMatrix)
        val sr = maxOf(0f, r - half)
        canvas.drawRoundRect(strokeRect, sr, sr, rimPaint)
    }
}

/** Fullscreen cached blurred wallpaper backdrop tinted dark (never a screen capture). */
internal class BackdropBlurView(context: Context) : View(context) {
    private var cachedBlurRef: WeakReference<Bitmap>? = null
    private var blurShader: BitmapShader? = null
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurMatrix = Matrix()
    private val tintPaint = Paint().apply { color = 0xA60B0B0F.toInt() }
    private val fallbackPaint = Paint().apply { color = 0xD90B0B0F.toInt() }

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
                val sx = maxOf(Glass.SCALE, width.toFloat() / maxOf(1, blur.width))
                val sy = maxOf(Glass.SCALE, height.toFloat() / maxOf(1, blur.height))
                val scale = maxOf(sx, sy)
                val dx = (width - blur.width * scale) / 2f
                val dy = (height - blur.height * scale) / 2f
                blurMatrix.setScale(scale, scale)
                blurMatrix.postTranslate(dx, dy)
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
    DND, TORCH, ROTATE, LOCATION,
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
                // Up/down arrows.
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
                // Crescent moon drawn with arcs (no PorterDuff clear needed on hardware layer).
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

/** Tall rounded Liquid Glass vertical slider (zero allocations in onDraw). */
internal class VerticalSliderView(
    context: Context,
    private val iconKind: ControlIconKind,
    private val onFractionChanged: (Float, Boolean) -> Unit,
    private val onIconTap: (() -> Unit)? = null
) : View(context) {
    private val d = resources.displayMetrics.density
    private val radius = 28f * d
    private val surface = GlassSurfacePainter(d, radius)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    private val clipPath = Path()
    private val fillRect = RectF()
    private val iconDrawable = ControlGlyphView(context, iconKind, 0xFF141820.toInt())

    private var fraction = 0.5f
    private var downY = 0f
    private var dragging = false

    init {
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
        val r = minOf(radius, w / 2f)
        surface.draw(canvas, width, height, 0x29FFFFFF)

        clipPath.reset()
        fillRect.set(0f, 0f, w, h)
        clipPath.addRoundRect(fillRect, r, r, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clipPath)
        val fillTop = h * (1f - fraction)
        fillRect.set(0f, fillTop, w, h)
        canvas.drawRect(fillRect, fillPaint)
        canvas.restoreToCount(save)

        val iconColor = if (fraction > 0.22f) 0xFF141820.toInt() else Color.WHITE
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
