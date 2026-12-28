package dev.orogin.lumenhome.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import dev.orogin.lumenhome.launcher.Glass
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Floating Liquid Glass Island capsule supporting compact pill and expanded media card states.
 * Uses SpringAnimation (damping 0.75, stiffness 400) for morphing and 120ms content crossfade.
 * Uses getLocationOnScreen() for cached blurred wallpaper alignment when Home is foregrounded.
 * Zero allocations in onDraw() and dispatchDraw(). Never calls recycle() on bitmaps.
 */
class IslandPillView(
    context: Context,
    private val expandedWidthPx: Int,
    private val onOpen: () -> Unit,
    private val onDismiss: () -> Unit,
    private val onExpandRequest: () -> Unit,
    private val onCollapseRequest: () -> Unit,
    private val onCollapsedSettled: () -> Unit,
    private val onPrev: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onCutoutTop: (Int) -> Unit
) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val dismissThreshold = 40f * d
    private val expandThreshold = 20f * d
    private val collapseThreshold = 24f * d

    val compactHeightPx = (34 * d).toInt()
    val expandedHeightPx = (172 * d).toInt()
    private val minCompactWidthPx = (124 * d).toInt()
    private val maxCompactWidthPx = (196 * d).toInt()
    private val expandedRadius = 28f * d
    private val compactPadH = (10 * d).toInt()
    private val iconSize = (20 * d).toInt()
    private val dotSize = (8 * d).toInt()
    private val artSize = (56 * d).toInt()
    private val artCornerRadius = 14f * d

    private var compactWidthPx = minCompactWidthPx
    private var morph = 0f
    private var isExpandedTarget = false

    // Preallocated paints, shaders, matrices, and geometry (zero draw allocations).
    private val location = IntArray(2)
    private val capsuleRect = RectF()
    private val strokeRect = RectF()
    private val clipPath = Path()
    private val blurMatrix = Matrix()
    private val sheenMatrix = Matrix()
    private val rimMatrix = Matrix()
    private val glowMatrix = Matrix()

    private var cachedBlurRef: WeakReference<Bitmap>? = null
    private var blurShader: BitmapShader? = null
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val homeTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x800B0B0F.toInt() }
    private val otherAppsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0B0B0F.toInt() }

    private val sheenShader = LinearGradient(
        0f, 0f, 0f, 1f, 0x20FFFFFF, 0x05FFFFFF, Shader.TileMode.CLAMP
    )
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sheenShader }

    private val rimShader = LinearGradient(
        0f, 0f, 1f, 1f,
        intArrayOf(0x55FFFFFF, 0x08FFFFFF, 0x25FFFFFF),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP
    )
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
        shader = rimShader
    }

    private var glowColor = IslandMath.DEFAULT_GLOW_COLOR
    private val glowColors = intArrayOf(glowColorWithAlpha(glowColor, 110), glowColorWithAlpha(glowColor, 0))
    private val glowStops = floatArrayOf(0f, 1f)
    private var glowShader = RadialGradient(0.5f, 0.5f, 0.5f, glowColors, glowStops, Shader.TileMode.CLAMP)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = glowShader }

    // Compact pill content.
    private val compactContainer = LinearLayout(context)
    private val compactIconView = ImageView(context)
    private val compactTitleView = TextView(context)
    private val dotView = StatusDotView(context)

    // Expanded card content.
    private val expandedContainer = LinearLayout(context)
    private val artView = ImageView(context)
    private val expandedTitleView = TextView(context)
    private val expandedArtistView = TextView(context)
    private val expandedDotView = StatusDotView(context)
    private val progressView = ProgressBarView(context)
    private val elapsedView = TextView(context)
    private val durationView = TextView(context)
    private val prevBtn = ControlIconView(context, ControlIconView.Kind.PREV)
    private val playPauseBtn = ControlIconView(context, ControlIconView.Kind.PLAY)
    private val nextBtn = ControlIconView(context, ControlIconView.Kind.NEXT)

    private var currentState: MediaState? = null
    private var currentArtBitmap: Bitmap? = null
    private var lastIconPkg: String? = null
    private var cachedAppIcon: Drawable? = null
    private var iconGeneration = 0
    private var lastElapsedText = ""
    private var lastDurationText = ""

    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var actionTriggered = false

    private val morphProperty = object : FloatPropertyCompat<IslandPillView>("morph") {
        override fun getValue(view: IslandPillView): Float = view.morph
        override fun setValue(view: IslandPillView, value: Float) {
            view.morph = value
            view.updateCapsuleRect()
            view.invalidate()
        }
    }

    private val morphSpring = SpringAnimation(this, morphProperty).apply {
        spring = SpringForce().apply {
            dampingRatio = 0.75f
            stiffness = 400f
        }
        minimumVisibleChange = 0.002f
        addEndListener { _, canceled, _, _ ->
            if (!canceled && !isExpandedTarget) {
                morph = 0f
                updateCapsuleRect()
                invalidate()
                onCollapsedSettled()
            }
        }
    }

    init {
        isForceDarkAllowed = false
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        buildCompactContent()
        buildExpandedContent()
        addView(compactContainer)
        addView(expandedContainer)
        expandedContainer.alpha = 0f
        expandedContainer.visibility = View.GONE

        setOnApplyWindowInsetsListener { _, insets ->
            onCutoutTop(insets.displayCutout?.safeInsetTop ?: 0)
            insets
        }
    }

    private fun buildCompactContent() {
        compactContainer.orientation = LinearLayout.HORIZONTAL
        compactContainer.gravity = Gravity.CENTER_VERTICAL
        compactContainer.setPadding(compactPadH, 0, compactPadH, 0)

        compactIconView.scaleType = ImageView.ScaleType.FIT_CENTER
        compactContainer.addView(compactIconView, LinearLayout.LayoutParams(iconSize, iconSize))

        compactTitleView.apply {
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        compactContainer.addView(compactTitleView, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = (8 * d).toInt()
            marginEnd = (8 * d).toInt()
        })

        compactContainer.addView(dotView, LinearLayout.LayoutParams(dotSize, dotSize))
    }

    private fun buildExpandedContent() {
        val pad = (14 * d).toInt()
        expandedContainer.orientation = LinearLayout.VERTICAL
        expandedContainer.setPadding(pad, pad, pad, (10 * d).toInt())

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { onOpen() }
        }

        artView.scaleType = ImageView.ScaleType.CENTER_CROP
        artView.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, artCornerRadius)
            }
        }
        artView.clipToOutline = true
        header.addView(artView, LinearLayout.LayoutParams(artSize, artSize))

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        expandedTitleView.apply {
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        expandedArtistView.apply {
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(0xB3FFFFFF.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(expandedTitleView, LinearLayout.LayoutParams(-1, -2))
        textCol.addView(expandedArtistView, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = (2 * d).toInt()
        })
        header.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = (12 * d).toInt()
            marginEnd = (10 * d).toInt()
        })
        header.addView(expandedDotView, LinearLayout.LayoutParams(dotSize, dotSize).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = (6 * d).toInt()
        })
        expandedContainer.addView(header, LinearLayout.LayoutParams(-1, artSize))

        expandedContainer.addView(progressView, LinearLayout.LayoutParams(-1, (6 * d).toInt()).apply {
            topMargin = (14 * d).toInt()
        })

        val timeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        elapsedView.apply {
            textSize = 11f
            fontFeatureSettings = "tnum"
            setTextColor(0xB3FFFFFF.toInt())
        }
        durationView.apply {
            textSize = 11f
            fontFeatureSettings = "tnum"
            setTextColor(0xB3FFFFFF.toInt())
            gravity = Gravity.END
        }
        timeRow.addView(elapsedView, LinearLayout.LayoutParams(0, -2, 1f))
        timeRow.addView(durationView, LinearLayout.LayoutParams(0, -2, 1f))
        expandedContainer.addView(timeRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = (3 * d).toInt()
        })

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val btnW = (52 * d).toInt()
        val btnH = (44 * d).toInt()
        val gap = (18 * d).toInt()
        prevBtn.contentDescription = "Previous"
        prevBtn.setOnClickListener { onPrev() }
        playPauseBtn.contentDescription = "Play or pause"
        playPauseBtn.setOnClickListener { onPlayPause() }
        nextBtn.contentDescription = "Next"
        nextBtn.setOnClickListener { onNext() }
        controls.addView(prevBtn, LinearLayout.LayoutParams(btnW, btnH))
        controls.addView(playPauseBtn, LinearLayout.LayoutParams(btnW, btnH).apply {
            marginStart = gap
            marginEnd = gap
        })
        controls.addView(nextBtn, LinearLayout.LayoutParams(btnW, btnH))
        expandedContainer.addView(controls, LinearLayout.LayoutParams(-1, btnH).apply {
            topMargin = (6 * d).toInt()
        })
    }

    fun bind(state: MediaState) {
        currentState = state
        compactTitleView.text = state.title
        expandedTitleView.text = state.title
        expandedArtistView.text = state.artist
        expandedArtistView.visibility = if (state.artist.isBlank()) View.GONE else View.VISIBLE
        dotView.setPlaying(state.isPlaying)
        expandedDotView.setPlaying(state.isPlaying)
        playPauseBtn.setKind(if (state.isPlaying) ControlIconView.Kind.PAUSE else ControlIconView.Kind.PLAY)
        playPauseBtn.contentDescription = if (state.isPlaying) "Pause" else "Play"

        val nextCompactW = computeCompactWidth(state.title)
        if (nextCompactW != compactWidthPx) {
            compactWidthPx = nextCompactW
            requestLayout()
            updateCapsuleRect()
            invalidate()
        }

        if (state.packageName != lastIconPkg) {
            lastIconPkg = state.packageName
            cachedAppIcon = null
            val gen = ++iconGeneration
            val pkg = state.packageName
            val appCtx = context.applicationContext
            AppExecutors.io.execute {
                val drawable: Drawable? = runCatching {
                    appCtx.packageManager.getApplicationIcon(pkg)
                }.getOrNull()
                AppExecutors.runOnMain {
                    if (gen == iconGeneration) {
                        cachedAppIcon = drawable
                        compactIconView.setImageDrawable(drawable)
                        if (currentArtBitmap == null) {
                            artView.scaleType = ImageView.ScaleType.FIT_CENTER
                            artView.setImageDrawable(drawable)
                        }
                    }
                }
            }
        }
        updateProgress(SystemClock.elapsedRealtime())
    }

    fun bindArt(art: MediaArt?) {
        val nextBitmap = art?.bitmap
        currentArtBitmap = nextBitmap
        if (nextBitmap != null) {
            artView.scaleType = ImageView.ScaleType.CENTER_CROP
            artView.setImageBitmap(nextBitmap)
        } else {
            artView.scaleType = ImageView.ScaleType.FIT_CENTER
            artView.setImageDrawable(cachedAppIcon)
        }
        val nextGlow = art?.glowColor ?: IslandMath.DEFAULT_GLOW_COLOR
        if (nextGlow != glowColor) {
            glowColor = nextGlow
            glowColors[0] = glowColorWithAlpha(nextGlow, 110)
            glowColors[1] = glowColorWithAlpha(nextGlow, 0)
            glowShader = RadialGradient(0.5f, 0.5f, 0.5f, glowColors, glowStops, Shader.TileMode.CLAMP)
            glowPaint.shader = glowShader
            invalidate()
        }
    }

    fun updateProgress(nowElapsedRealtimeMs: Long) {
        val state = currentState ?: return
        val pos = IslandMath.computeProgressPositionMs(
            positionMs = state.positionMs,
            updateTimeMs = state.positionUpdateTimeMs,
            speed = state.playbackSpeed,
            isPlaying = state.isPlaying,
            durationMs = state.durationMs,
            nowMs = nowElapsedRealtimeMs
        )
        progressView.setProgress(IslandMath.progressFraction(pos, state.durationMs))
        val elapsedStr = IslandMath.formatTimeMs(pos)
        if (elapsedStr != lastElapsedText) {
            lastElapsedText = elapsedStr
            elapsedView.text = elapsedStr
        }
        val durationStr = if (state.durationMs > 0L) IslandMath.formatTimeMs(state.durationMs) else "--:--"
        if (durationStr != lastDurationText) {
            lastDurationText = durationStr
            durationView.text = durationStr
        }
    }

    fun setExpanded(expanded: Boolean) {
        isExpandedTarget = expanded
        compactContainer.animate().cancel()
        expandedContainer.animate().cancel()
        if (expanded) {
            expandedContainer.visibility = View.VISIBLE
            compactContainer.visibility = View.VISIBLE
            compactContainer.animate().alpha(0f).setDuration(CROSSFADE_MS).withEndAction {
                if (isExpandedTarget) compactContainer.visibility = View.INVISIBLE
            }.start()
            expandedContainer.animate().alpha(1f).setDuration(CROSSFADE_MS).start()
            updateProgress(SystemClock.elapsedRealtime())
            morphSpring.animateToFinalPosition(1f)
        } else {
            compactContainer.visibility = View.VISIBLE
            compactContainer.animate().alpha(1f).setDuration(CROSSFADE_MS).start()
            expandedContainer.animate().alpha(0f).setDuration(CROSSFADE_MS).withEndAction {
                if (!isExpandedTarget) expandedContainer.visibility = View.GONE
            }.start()
            morphSpring.animateToFinalPosition(0f)
        }
    }

    fun cancelAnimations() {
        morphSpring.cancel()
        compactContainer.animate().cancel()
        expandedContainer.animate().cancel()
        isExpandedTarget = false
        morph = 0f
        compactContainer.alpha = 1f
        compactContainer.visibility = View.VISIBLE
        expandedContainer.alpha = 0f
        expandedContainer.visibility = View.GONE
    }

    private fun computeCompactWidth(title: String): Int {
        val textW = ceil(compactTitleView.paint.measureText(title).toDouble()).toInt()
        val total = compactPadH * 2 + iconSize + (8 * d).toInt() + textW + (8 * d).toInt() + dotSize
        return total.coerceIn(minCompactWidthPx, maxCompactWidthPx)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val cWSpec = MeasureSpec.makeMeasureSpec(compactWidthPx, MeasureSpec.EXACTLY)
        val cHSpec = MeasureSpec.makeMeasureSpec(compactHeightPx, MeasureSpec.EXACTLY)
        compactContainer.measure(cWSpec, cHSpec)

        val eWSpec = MeasureSpec.makeMeasureSpec(expandedWidthPx, MeasureSpec.EXACTLY)
        val eHSpec = MeasureSpec.makeMeasureSpec(expandedHeightPx, MeasureSpec.EXACTLY)
        expandedContainer.measure(eWSpec, eHSpec)

        val outW = if (wMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec) else compactWidthPx
        val outH = if (hMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else compactHeightPx
        setMeasuredDimension(outW, outH)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val viewW = right - left
        val cLeft = (viewW - compactWidthPx) / 2
        compactContainer.layout(cLeft, 0, cLeft + compactWidthPx, compactHeightPx)

        val eLeft = (viewW - expandedWidthPx) / 2
        expandedContainer.layout(eLeft, 0, eLeft + expandedWidthPx, expandedHeightPx)
        updateCapsuleRect()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateCapsuleRect()
    }

    private fun updateCapsuleRect() {
        val w = IslandMath.lerp(compactWidthPx.toFloat(), expandedWidthPx.toFloat(), morph).coerceAtLeast(1f)
        val h = IslandMath.lerp(compactHeightPx.toFloat(), expandedHeightPx.toFloat(), morph).coerceAtLeast(1f)
        val left = (width - w) / 2f
        capsuleRect.set(left, 0f, left + w, h)
    }

    override fun onDraw(canvas: Canvas) {
        updateCapsuleRect()
        val h = capsuleRect.height()
        val clampedMorph = morph.coerceIn(0f, 1f)
        val r = minOf(h / 2f, IslandMath.lerp(compactHeightPx / 2f, expandedRadius, clampedMorph))

        val blur = if (IslandBackdrop.isHomeForeground) IslandBackdrop.getBlur() else null
        if (blur != null) {
            if (cachedBlurRef?.get() !== blur) {
                cachedBlurRef = WeakReference(blur)
                blurShader = BitmapShader(blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                blurPaint.shader = blurShader
            }
            val shader = blurShader
            if (shader != null) {
                getLocationOnScreen(location)
                blurMatrix.setScale(Glass.SCALE, Glass.SCALE)
                blurMatrix.postTranslate(
                    -(location[0] + capsuleRect.left),
                    -(location[1] + capsuleRect.top)
                )
                shader.setLocalMatrix(blurMatrix)
                canvas.drawRoundRect(capsuleRect, r, r, blurPaint)
                canvas.drawRoundRect(capsuleRect, r, r, homeTintPaint)
            } else {
                canvas.drawRoundRect(capsuleRect, r, r, otherAppsPaint)
            }
        } else {
            canvas.drawRoundRect(capsuleRect, r, r, otherAppsPaint)
        }

        if (clampedMorph > 0.01f) {
            val glowRadius = h * 1.45f
            val glowCx = capsuleRect.left + 44f * d
            val glowCy = capsuleRect.top + 46f * d
            glowMatrix.setScale(glowRadius * 2f, glowRadius * 2f)
            glowMatrix.postTranslate(glowCx - glowRadius, glowCy - glowRadius)
            glowShader.setLocalMatrix(glowMatrix)
            glowPaint.alpha = (255f * clampedMorph).toInt()
            canvas.drawRoundRect(capsuleRect, r, r, glowPaint)
        }

        sheenMatrix.setScale(1f, h)
        sheenMatrix.postTranslate(0f, capsuleRect.top)
        sheenShader.setLocalMatrix(sheenMatrix)
        canvas.drawRoundRect(capsuleRect, r, r, sheenPaint)

        val half = rimPaint.strokeWidth / 2f
        strokeRect.set(
            capsuleRect.left + half,
            capsuleRect.top + half,
            capsuleRect.right - half,
            capsuleRect.bottom - half
        )
        val sw = maxOf(1f, strokeRect.width())
        val sh = maxOf(1f, strokeRect.height())
        val rimEndX = if (sw > sh * 1.6f) sh * 1.2f else sw
        rimMatrix.setScale(rimEndX, sh)
        rimMatrix.postTranslate(strokeRect.left, strokeRect.top)
        rimShader.setLocalMatrix(rimMatrix)
        val sr = maxOf(0f, r - half)
        canvas.drawRoundRect(strokeRect, sr, sr, rimPaint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val h = capsuleRect.height()
        if (capsuleRect.width() <= 0f || h <= 0f) return
        val r = minOf(h / 2f, IslandMath.lerp(compactHeightPx / 2f, expandedRadius, morph.coerceIn(0f, 1f)))
        clipPath.reset()
        clipPath.addRoundRect(capsuleRect, r, r, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clipPath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE && isExpandedTarget) {
            onCollapseRequest()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isExpandedTarget) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                moved = false
                actionTriggered = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                    moved = true
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                moved = false
                actionTriggered = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                if (!actionTriggered) {
                    if (!isExpandedTarget) {
                        if (abs(dx) > dismissThreshold && abs(dx) > abs(dy)) {
                            actionTriggered = true
                            onDismiss()
                        } else if (dy > expandThreshold && dy > abs(dx)) {
                            actionTriggered = true
                            onExpandRequest()
                        }
                    } else if (dy < -collapseThreshold && abs(dy) > abs(dx)) {
                        actionTriggered = true
                        onCollapseRequest()
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!isExpandedTarget && !moved && !actionTriggered) {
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

    private class ProgressBarView(context: Context) : View(context) {
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF5FFFFFF.toInt() }
        private val rect = RectF()
        private var fraction = 0f

        fun setProgress(next: Float) {
            val clamped = next.coerceIn(0f, 1f)
            if (abs(clamped - fraction) >= 0.002f) {
                fraction = clamped
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val barH = minOf(height.toFloat(), 4f * resources.displayMetrics.density)
            val top = (height - barH) / 2f
            val r = barH / 2f
            rect.set(0f, top, width.toFloat(), top + barH)
            canvas.drawRoundRect(rect, r, r, trackPaint)
            if (fraction > 0f) {
                rect.set(0f, top, width * fraction, top + barH)
                canvas.drawRoundRect(rect, r, r, fillPaint)
            }
        }
    }

    private class ControlIconView(context: Context, private var kind: Kind) : View(context) {
        enum class Kind { PREV, PLAY, PAUSE, NEXT }

        private val d = resources.displayMetrics.density
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
        private val path = Path()
        private val rect = RectF()

        init {
            isClickable = true
            isFocusable = true
        }

        fun setKind(next: Kind) {
            if (kind != next) {
                kind = next
                invalidate()
            }
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.55f else 1f
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            if (kind == Kind.PLAY || kind == Kind.PAUSE) {
                canvas.drawCircle(cx, cy, 20f * d, badgePaint)
            }
            when (kind) {
                Kind.PLAY -> {
                    val s = 8f * d
                    path.reset()
                    path.moveTo(cx - s * 0.55f, cy - s)
                    path.lineTo(cx + s * 0.95f, cy)
                    path.lineTo(cx - s * 0.55f, cy + s)
                    path.close()
                    canvas.drawPath(path, iconPaint)
                }
                Kind.PAUSE -> {
                    val barW = 4.2f * d
                    val barH = 15f * d
                    val gap = 4.6f * d
                    val r = 1.6f * d
                    rect.set(cx - gap / 2f - barW, cy - barH / 2f, cx - gap / 2f, cy + barH / 2f)
                    canvas.drawRoundRect(rect, r, r, iconPaint)
                    rect.set(cx + gap / 2f, cy - barH / 2f, cx + gap / 2f + barW, cy + barH / 2f)
                    canvas.drawRoundRect(rect, r, r, iconPaint)
                }
                Kind.PREV -> {
                    val barW = 2.6f * d
                    val h = 13f * d
                    val left = cx - 7.5f * d
                    rect.set(left, cy - h / 2f, left + barW, cy + h / 2f)
                    canvas.drawRoundRect(rect, 1f * d, 1f * d, iconPaint)
                    path.reset()
                    path.moveTo(left + barW + 1f * d, cy)
                    path.lineTo(cx + 8f * d, cy - h / 2f)
                    path.lineTo(cx + 8f * d, cy + h / 2f)
                    path.close()
                    canvas.drawPath(path, iconPaint)
                }
                Kind.NEXT -> {
                    val barW = 2.6f * d
                    val h = 13f * d
                    val right = cx + 7.5f * d
                    rect.set(right - barW, cy - h / 2f, right, cy + h / 2f)
                    canvas.drawRoundRect(rect, 1f * d, 1f * d, iconPaint)
                    path.reset()
                    path.moveTo(right - barW - 1f * d, cy)
                    path.lineTo(cx - 8f * d, cy - h / 2f)
                    path.lineTo(cx - 8f * d, cy + h / 2f)
                    path.close()
                    canvas.drawPath(path, iconPaint)
                }
            }
        }
    }

    companion object {
        private const val CROSSFADE_MS = 120L

        private fun glowColorWithAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }
}
