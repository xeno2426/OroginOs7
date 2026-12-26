package dev.orogin.lumenhome.core.diag

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Debug
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import dev.orogin.lumenhome.core.ui.Tokens
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, draggable in-app FPS & memory overlay.
 *
 * Performance guarantees:
 * - Zero object/String allocations inside [onDraw] or [doFrame].
 * - [Debug.getMemoryInfo] runs off the main thread on [AppExecutors.io] (~1 Hz).
 * - Choreographer callback and memory polling stop immediately when hidden,
 *   paused, or detached.
 */
class PerfOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), Choreographer.FrameCallback {

    private val density = context.resources.displayMetrics.density
    private val padH = 10f * density
    private val padV = 7f * density
    private val cornerRadius = 12f * density
    private val graphHeight = 22f * density
    private val lineGap = 4f * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Tokens.COLOR_OVERLAY_BG
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Tokens.COLOR_OVERLAY_BORDER
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Tokens.COLOR_TEXT_PRIMARY
        textSize = 11f * density
        typeface = Typeface.MONOSPACE
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Tokens.COLOR_TEXT_MUTED
        textSize = 10f * density
        typeface = Typeface.MONOSPACE
    }
    private val barPaint = Paint().apply {
        style = Paint.Style.FILL
    }
    private val budgetLinePaint = Paint().apply {
        color = Tokens.COLOR_BUDGET_LINE
        style = Paint.Style.STROKE
        strokeWidth = maxOf(1f, 0.8f * density)
    }

    private val bgRect = RectF()
    private val fontMetrics1 = Paint.FontMetrics()
    private val fontMetrics2 = Paint.FontMetrics()
    private val line1Height: Float
    private val line2Height: Float
    private val text1BaselineOffset: Float
    private val text2BaselineOffset: Float

    private val line1Buf = CharArray(48)
    private val line2Buf = CharArray(48)

    private val frameSamplesTenths = IntArray(SAMPLE_COUNT)
    private var sampleCursor = 0
    private var sampleCount = 0

    private var lastFrameNs = 0L
    private var windowStartNs = 0L
    private var windowFrames = 0
    private var windowSumTenths = 0
    private var windowMaxTenths = 0

    private var fps = 0
    private var avgTenths = 0
    private var maxTenths = 0

    // Updated from background thread (primitives only, zero GC churn in onDraw).
    @Volatile private var pssMbTenths = 0
    @Volatile private var javaUsedMb = 0
    @Volatile private var javaMaxMb = 0
    @Volatile private var nativeMb = 0

    private val memInfo = Debug.MemoryInfo()
    private val sampleInFlight = AtomicBoolean(false)

    private var hostActive = false
    private var running = false

    private var dragDownRawX = 0f
    private var dragDownRawY = 0f
    private var dragStartTx = 0f
    private var dragStartTy = 0f
    private var hasDefaultPos = false

    private val memoryPollRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (sampleInFlight.compareAndSet(false, true)) {
                AppExecutors.io.execute(memorySampleWorker)
            }
            AppExecutors.postDelayedOnMain(this, MEMORY_POLL_INTERVAL_MS)
        }
    }

    private val memorySampleWorker = Runnable {
        try {
            Debug.getMemoryInfo(memInfo)
            val rt = Runtime.getRuntime()
            val usedBytes = rt.totalMemory() - rt.freeMemory()
            val maxBytes = rt.maxMemory()
            val nativeBytes = Debug.getNativeHeapAllocatedSize()
            pssMbTenths = ((memInfo.totalPss * 10L) / 1024L).toInt()
            javaUsedMb = (usedBytes / MB).toInt()
            javaMaxMb = (maxBytes / MB).toInt()
            nativeMb = (nativeBytes / MB).toInt()
        } catch (_: Throwable) {
            // Best-effort diagnostics; never crash app.
        } finally {
            sampleInFlight.set(false)
        }
    }

    init {
        textPaint.getFontMetrics(fontMetrics1)
        subTextPaint.getFontMetrics(fontMetrics2)
        line1Height = fontMetrics1.descent - fontMetrics1.ascent
        line2Height = fontMetrics2.descent - fontMetrics2.ascent
        text1BaselineOffset = -fontMetrics1.ascent
        text2BaselineOffset = -fontMetrics2.ascent
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setHostActive(active: Boolean) {
        if (hostActive == active) return
        hostActive = active
        updateRunningState()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateRunningState()
    }

    override fun onDetachedFromWindow() {
        stopMonitoring()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateRunningState()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateRunningState()
    }

    private fun updateRunningState() {
        val shouldRun = hostActive &&
            isAttachedToWindow &&
            visibility == VISIBLE &&
            windowVisibility == VISIBLE
        if (shouldRun && !running) {
            startMonitoring()
        } else if (!shouldRun && running) {
            stopMonitoring()
        }
    }

    private fun startMonitoring() {
        running = true
        lastFrameNs = 0L
        windowStartNs = SystemClock.elapsedRealtimeNanos()
        windowFrames = 0
        windowSumTenths = 0
        windowMaxTenths = 0
        Choreographer.getInstance().postFrameCallback(this)
        AppExecutors.removeMainCallbacks(memoryPollRunnable)
        memoryPollRunnable.run()
    }

    private fun stopMonitoring() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        AppExecutors.removeMainCallbacks(memoryPollRunnable)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (lastFrameNs != 0L) {
            val deltaNs = frameTimeNanos - lastFrameNs
            if (deltaNs in 1L..2_000_000_000L) {
                val tenths = ((deltaNs + 50_000L) / 100_000L).toInt()
                frameSamplesTenths[sampleCursor] = tenths
                sampleCursor = (sampleCursor + 1) % SAMPLE_COUNT
                if (sampleCount < SAMPLE_COUNT) sampleCount++

                windowFrames++
                windowSumTenths += tenths
                if (tenths > windowMaxTenths) windowMaxTenths = tenths
            }
        }
        lastFrameNs = frameTimeNanos

        val elapsedNs = frameTimeNanos - windowStartNs
        if (elapsedNs >= STATS_WINDOW_NS && windowFrames > 0) {
            fps = ((windowFrames * 1_000_000_000L + (elapsedNs / 2L)) / elapsedNs).toInt()
            avgTenths = windowSumTenths / windowFrames
            maxTenths = windowMaxTenths
            windowStartNs = frameTimeNanos
            windowFrames = 0
            windowSumTenths = 0
            windowMaxTenths = 0
        }

        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = (224f * density + 0.5f).toInt()
        val desiredHeight = (padV * 2f + line1Height + lineGap + line2Height + lineGap + graphHeight + 0.5f).toInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        bgRect.set(0.5f * density, 0.5f * density, width - 0.5f * density, height - 0.5f * density)
        if (!hasDefaultPos && parent is View) {
            hasDefaultPos = true
            val p = parent as View
            translationX = maxOf(0f, p.width - width - 12f * density)
            translationY = 88f * density
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, borderPaint)

        // Line 1: "60 FPS  16.2ms max 16.8"
        var len1 = 0
        len1 = appendInt(line1Buf, len1, fps)
        len1 = appendChars(line1Buf, len1, LABEL_FPS)
        len1 = appendTenths(line1Buf, len1, avgTenths)
        len1 = appendChars(line1Buf, len1, LABEL_MS_MAX)
        len1 = appendTenths(line1Buf, len1, maxTenths)

        textPaint.color = when {
            maxTenths > Tokens.FRAME_BUDGET_TENTHS_MS -> Tokens.COLOR_BAD
            avgTenths > Tokens.FRAME_WARN_TENTHS_MS -> Tokens.COLOR_WARN
            else -> Tokens.COLOR_GOOD
        }
        val y1 = padV + text1BaselineOffset
        canvas.drawText(line1Buf, 0, len1, padH, y1, textPaint)

        // Line 2: "PSS 42.1M  H 12/256  N 8M"
        var len2 = 0
        len2 = appendChars(line2Buf, len2, LABEL_PSS)
        len2 = appendTenths(line2Buf, len2, pssMbTenths)
        len2 = appendChars(line2Buf, len2, LABEL_H)
        len2 = appendInt(line2Buf, len2, javaUsedMb)
        line2Buf[len2++] = '/'
        len2 = appendInt(line2Buf, len2, javaMaxMb)
        len2 = appendChars(line2Buf, len2, LABEL_N)
        len2 = appendInt(line2Buf, len2, nativeMb)
        line2Buf[len2++] = 'M'

        val y2 = padV + line1Height + lineGap + text2BaselineOffset
        canvas.drawText(line2Buf, 0, len2, padH, y2, subTextPaint)

        // Mini 60-frame timing bar graph with 16.6 ms line.
        val graphLeft = padH
        val graphRight = width - padH
        val graphTop = padV + line1Height + lineGap + line2Height + lineGap
        val graphBottom = graphTop + graphHeight
        val graphW = graphRight - graphLeft
        if (graphW <= 0f) return

        val budgetRatio = Tokens.FRAME_BUDGET_TENTHS_MS.toFloat() / MAX_GRAPH_TENTHS_MS.toFloat()
        val budgetY = graphBottom - graphHeight * budgetRatio
        canvas.drawLine(graphLeft, budgetY, graphRight, budgetY, budgetLinePaint)

        val step = graphW / SAMPLE_COUNT.toFloat()
        val barGap = if (step > 2f) 0.8f else 0f
        val startIdx = (sampleCursor - sampleCount + SAMPLE_COUNT) % SAMPLE_COUNT
        for (i in 0 until sampleCount) {
            val sample = frameSamplesTenths[(startIdx + i) % SAMPLE_COUNT]
            val clamped = if (sample > MAX_GRAPH_TENTHS_MS) MAX_GRAPH_TENTHS_MS else sample
            val barH = graphHeight * (clamped.toFloat() / MAX_GRAPH_TENTHS_MS.toFloat())
            barPaint.color = when {
                sample > Tokens.FRAME_BUDGET_TENTHS_MS -> Tokens.COLOR_BAD
                sample > Tokens.FRAME_WARN_TENTHS_MS -> Tokens.COLOR_WARN
                else -> Tokens.COLOR_GOOD
            }
            val left = graphLeft + i * step
            val right = left + step - barGap
            canvas.drawRect(left, graphBottom - barH, right, graphBottom, barPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val parentView = parent as? View ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDownRawX = event.rawX
                dragDownRawY = event.rawY
                dragStartTx = translationX
                dragStartTy = translationY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val maxTx = maxOf(0f, (parentView.width - width).toFloat())
                val maxTy = maxOf(0f, (parentView.height - height).toFloat())
                val nextX = dragStartTx + (event.rawX - dragDownRawX)
                val nextY = dragStartTy + (event.rawY - dragDownRawY)
                translationX = nextX.coerceIn(0f, maxTx)
                translationY = nextY.coerceIn(0f, maxTy)
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    private fun appendChars(buf: CharArray, start: Int, chars: CharArray): Int {
        var pos = start
        var i = 0
        while (i < chars.size && pos < buf.size) {
            buf[pos++] = chars[i++]
        }
        return pos
    }

    private fun appendInt(buf: CharArray, start: Int, rawValue: Int): Int {
        var pos = start
        var value = if (rawValue < 0) 0 else rawValue
        if (value == 0) {
            if (pos < buf.size) buf[pos++] = '0'
            return pos
        }
        val first = pos
        while (value > 0 && pos < buf.size) {
            buf[pos++] = ('0'.code + (value % 10)).toChar()
            value /= 10
        }
        var l = first
        var r = pos - 1
        while (l < r) {
            val tmp = buf[l]
            buf[l] = buf[r]
            buf[r] = tmp
            l++
            r--
        }
        return pos
    }

    private fun appendTenths(buf: CharArray, start: Int, rawTenths: Int): Int {
        val tenths = if (rawTenths < 0) 0 else rawTenths
        var pos = appendInt(buf, start, tenths / 10)
        if (pos + 2 <= buf.size) {
            buf[pos++] = '.'
            buf[pos++] = ('0'.code + (tenths % 10)).toChar()
        }
        return pos
    }

    private companion object {
        const val SAMPLE_COUNT = 60
        const val MAX_GRAPH_TENTHS_MS = 333 // 33.3 ms scale (half height = 16.6 ms)
        const val STATS_WINDOW_NS = 500_000_000L // 0.5 s rollup
        const val MEMORY_POLL_INTERVAL_MS = 1_000L
        const val MB = 1024L * 1024L

        val LABEL_FPS = " FPS ".toCharArray()
        val LABEL_MS_MAX = "ms max ".toCharArray()
        val LABEL_PSS = "PSS ".toCharArray()
        val LABEL_H = "M H ".toCharArray()
        val LABEL_N = " N ".toCharArray()
    }
}
