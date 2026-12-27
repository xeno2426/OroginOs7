package dev.orogin.lumenhome.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import kotlin.math.abs

/**
 * Compact obsidian Island pill showing app icon, track title, and play/pause dot.
 * Zero allocations in onDraw(). Tap opens media app; horizontal swipe dismisses.
 */
class IslandPillView(
    context: Context,
    private val onOpen: () -> Unit,
    private val onDismiss: () -> Unit,
    private val onCutoutTop: (Int) -> Unit
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val dismissThreshold = 40f * d
    private val iconSize = (20 * d).toInt()
    private val dotSize = (8 * d).toInt()
    private val pillHeight = (34 * d).toInt()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF20A0C10.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * d
        color = 0x2EFFFFFF
    }
    private val rect = RectF()
    private val borderRect = RectF()
    private val dotView = StatusDotView(context)
    private val iconView = ImageView(context)
    private val titleView = TextView(context)

    private var lastIconPkg: String? = null
    private var iconGeneration = 0
    private var downX = 0f
    private var downY = 0f
    private var dismissed = false
    private var moved = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        minimumWidth = (124 * d).toInt()
        minimumHeight = pillHeight
        val padH = (10 * d).toInt()
        setPadding(padH, 0, padH, 0)

        iconView.scaleType = ImageView.ScaleType.FIT_CENTER
        addView(iconView, LayoutParams(iconSize, iconSize))

        titleView.apply {
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = (126 * d).toInt()
        }
        addView(titleView, LayoutParams(-2, -2).apply {
            marginStart = (8 * d).toInt()
            marginEnd = (8 * d).toInt()
        })

        addView(dotView, LayoutParams(dotSize, dotSize))

        setOnApplyWindowInsetsListener { _, insets ->
            val cutoutTop = insets.displayCutout?.safeInsetTop ?: 0
            onCutoutTop(cutoutTop)
            insets
        }
    }

    fun bind(state: MediaState) {
        titleView.text = state.title
        dotView.setPlaying(state.isPlaying)
        if (state.packageName != lastIconPkg) {
            lastIconPkg = state.packageName
            val gen = ++iconGeneration
            val pkg = state.packageName
            val appCtx = context.applicationContext
            AppExecutors.io.execute {
                val drawable: Drawable? = runCatching {
                    appCtx.packageManager.getApplicationIcon(pkg)
                }.getOrNull()
                AppExecutors.runOnMain {
                    if (gen == iconGeneration) iconView.setImageDrawable(drawable)
                }
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val half = borderPaint.strokeWidth / 2f
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        borderRect.set(half, half, w - half, h - half)
    }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        canvas.drawRoundRect(rect, r, r, bgPaint)
        canvas.drawRoundRect(borderRect, maxOf(0f, r - borderPaint.strokeWidth / 2f), maxOf(0f, r - borderPaint.strokeWidth / 2f), borderPaint)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                moved = false
                dismissed = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                if (!dismissed && abs(dx) > dismissThreshold) {
                    dismissed = true
                    onDismiss()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && !dismissed) {
                    performClick()
                    onOpen()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private class StatusDotView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8CFFFFFF.toInt() }

        fun setPlaying(playing: Boolean) {
            val next = if (playing) 0xFF4CD964.toInt() else 0x8CFFFFFF.toInt()
            if (paint.color != next) {
                paint.color = next
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val r = minOf(width, height) / 2f
            canvas.drawCircle(width / 2f, height / 2f, r, paint)
        }
    }
}
