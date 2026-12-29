package dev.orogin.lumenhome.controlcenter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.island.IslandMath
import dev.orogin.lumenhome.island.MediaArt
import dev.orogin.lumenhome.island.MediaState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * OriginOS 7-inspired Liquid Glass Control Center (0.6.3).
 * Header includes time, date, battery, and Settings; compact Row 1/2/3/4 fit 720x1600 without scrolling.
 * Row 4 shows Screenshot and Lock screen only when Accessibility is connected, plus Camera and Calculator.
 */
class ControlCenterPanelView(
    context: Context,
    private val callbacks: Callbacks
) : FrameLayout(context) {

    interface Callbacks {
        fun onCloseRequested()
        fun onClosedSettled()
        fun onSettings()
        fun onWifi()
        fun onMobileData()
        fun onHotspot()
        fun onAirplane()
        fun onBluetooth()
        fun onRinger()
        fun onDnd()
        fun onTorch()
        fun onAutoRotate()
        fun onLocation()
        fun onDisplay()
        fun onScreenshot()
        fun onLockScreen()
        fun onCamera()
        fun onCalculator()
        fun onBrightness(fraction: Float, commit: Boolean)
        fun onVolume(fraction: Float, commit: Boolean)
        fun onVolumePanel()
        fun onMediaOpen()
        fun onMediaNotifAccess()
        fun onPrev()
        fun onPlayPause()
        fun onNext()
    }

    private val d = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val closeSwipeThreshold = 24f * d

    private val backdrop = BackdropBlurView(context)
    private val scrollView = ScrollView(context)
    private val contentColumn = LinearLayout(context)

    // Header.
    private val timeView = TextView(context)
    private val dateView = TextView(context)
    private val batteryView = TextView(context)
    private val batteryGlyph = BatteryPillView(context)
    private val settingsBtn = RoundGlassIconButton(context, ControlIconKind.SETTINGS, "Settings") { callbacks.onSettings() }

    // Row 1: Connectivity cluster (left) + Airplane & Bluetooth pills (right).
    private val wifiRowBtn = ClusterWifiRow(context) { callbacks.onWifi() }
    private val dataCircleBtn = CircleIconButton(context, ControlIconKind.DATA, "Mobile data") { callbacks.onMobileData() }
    private val hotspotCircleBtn = CircleIconButton(context, ControlIconKind.HOTSPOT, "Hotspot") { callbacks.onHotspot() }
    private val airplanePill = PillGlassTile(context, ControlIconKind.AIRPLANE, "Airplane\nmode", showChevron = false) { callbacks.onAirplane() }
    private val btPill = PillGlassTile(context, ControlIconKind.BLUETOOTH, "Bluetooth", showChevron = true) { callbacks.onBluetooth() }

    // Row 2: Ringer/DND pair + compact 2x2 Media card (left) beside Volume & Brightness sliders (right).
    private val ringerCircleBtn = CircleIconButton(context, ControlIconKind.RINGER_NORMAL, "Ringer mode") { callbacks.onRinger() }
    private val dndCircleBtn = CircleIconButton(context, ControlIconKind.DND, "Do Not Disturb") { callbacks.onDnd() }
    private val mediaCard = MediaCardView(context)
    private val volumeSlider = VerticalSliderView(
        context,
        ControlIconKind.VOLUME,
        onFractionChanged = { f, commit -> callbacks.onVolume(f, commit) },
        onIconTap = { callbacks.onVolumePanel() }
    )
    private val brightnessSlider = VerticalSliderView(
        context,
        ControlIconKind.BRIGHTNESS,
        onFractionChanged = { f, commit -> callbacks.onBrightness(f, commit) }
    )

    // Row 3: 4 labelled square toggles (moved up).
    private val rotateTile = SquareToggleTile(context, ControlIconKind.ROTATE, "Auto-rotate") { callbacks.onAutoRotate() }
    private val torchTile = SquareToggleTile(context, ControlIconKind.TORCH, "Torch") { callbacks.onTorch() }
    private val locationTile = SquareToggleTile(context, ControlIconKind.LOCATION, "Location") { callbacks.onLocation() }
    private val displayTile = SquareToggleTile(context, ControlIconKind.DISPLAY, "Display") { callbacks.onDisplay() }

    // Row 4: Screenshot & Lock screen (shown only when Accessibility is connected) + Camera & Calculator.
    private val screenshotTile = SquareToggleTile(context, ControlIconKind.SCREENSHOT, "Screenshot") { callbacks.onScreenshot() }
    private val lockTile = SquareToggleTile(context, ControlIconKind.LOCK, "Lock screen") { callbacks.onLockScreen() }
    private val cameraTile = SquareToggleTile(context, ControlIconKind.CAMERA, "Camera") { callbacks.onCamera() }
    private val calculatorTile = SquareToggleTile(context, ControlIconKind.CALCULATOR, "Calculator") { callbacks.onCalculator() }
    private val accSpacerLeft = Space(context)
    private val accSpacerRight = Space(context)

    private var openProgress = 0f
    private var isOpenTarget = false
    private var cutoutTopPx = 0
    private var downX = 0f
    private var downY = 0f
    private var closingBySwipe = false

    private val progressProperty = object : FloatPropertyCompat<ControlCenterPanelView>("open") {
        override fun getValue(view: ControlCenterPanelView): Float = view.openProgress
        override fun setValue(view: ControlCenterPanelView, value: Float) {
            view.openProgress = value
            view.applyOpenVisuals(value)
        }
    }

    private val openSpring = SpringAnimation(this, progressProperty).apply {
        spring = SpringForce().apply {
            dampingRatio = 0.75f
            stiffness = 400f
        }
        minimumVisibleChange = 0.002f
        addEndListener { _, canceled, _, _ ->
            if (!canceled && !isOpenTarget) {
                callbacks.onClosedSettled()
            }
        }
    }

    init {
        isForceDarkAllowed = false
        isFocusable = true
        isFocusableInTouchMode = true

        backdrop.setOnClickListener { callbacks.onCloseRequested() }
        addView(backdrop, LayoutParams(-1, -1))

        val hPad = (18 * d).toInt()
        val gap = (10 * d).toInt()
        val colGap = (14 * d).toInt()
        contentColumn.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, topInsetPx(), hPad, (14 * d).toInt())
            // Tapping empty space inside the scroll viewport closes the panel; tiles consume their own clicks.
            setOnClickListener { callbacks.onCloseRequested() }
        }

        // Header: Time + Date + Battery (left), Settings circle (right).
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headerInfo = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        timeView.apply {
            textSize = 15.5f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            maxLines = 1
        }
        dateView.apply {
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xD9FFFFFF.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        batteryView.apply {
            textSize = 12.5f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xD9FFFFFF.toInt())
            maxLines = 1
        }
        headerInfo.addView(timeView, LinearLayout.LayoutParams(-2, -2))
        headerInfo.addView(dateView, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (8 * d).toInt() })
        headerInfo.addView(batteryGlyph, LinearLayout.LayoutParams((20 * d).toInt(), (11 * d).toInt()).apply {
            marginStart = (10 * d).toInt()
        })
        headerInfo.addView(batteryView, LinearLayout.LayoutParams(-2, -2).apply {
            marginStart = (4 * d).toInt()
        })
        header.addView(headerInfo, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(settingsBtn, LinearLayout.LayoutParams((34 * d).toInt(), (34 * d).toInt()))
        contentColumn.addView(header, LinearLayout.LayoutParams(-1, (36 * d).toInt()))

        contentColumn.addView(Space(context), LinearLayout.LayoutParams(-1, (10 * d).toInt(), 0.25f))

        // Row 1: Connectivity cluster (left) + Airplane & Bluetooth pills (right).
        val row1H = (148 * d).toInt()
        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        val cluster = GlassCardContainer(context, 28f * d).apply {
            orientation = LinearLayout.VERTICAL
            val p = (10 * d).toInt()
            setPadding(p, p, p, p)
            isClickable = true
            addView(wifiRowBtn, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(View(context).apply { setBackgroundColor(0x26FFFFFF) }, LinearLayout.LayoutParams(-1, maxOf(1, (1 * d).toInt())).apply {
                topMargin = (5 * d).toInt()
                bottomMargin = (6 * d).toInt()
                marginStart = (4 * d).toInt()
                marginEnd = (4 * d).toInt()
            })
            val botRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            botRow.addView(dataCircleBtn, LinearLayout.LayoutParams(0, -1, 1f))
            botRow.addView(hotspotCircleBtn, LinearLayout.LayoutParams(0, -1, 1f))
            addView(botRow, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        row1.addView(cluster, LinearLayout.LayoutParams(0, row1H, 1f).apply { marginEnd = colGap / 2 })

        val rightPills = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rightPills.addView(airplanePill, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = gap / 2 })
        rightPills.addView(btPill, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = gap / 2 })
        row1.addView(rightPills, LinearLayout.LayoutParams(0, row1H, 1f).apply { marginStart = colGap / 2 })
        contentColumn.addView(row1, LinearLayout.LayoutParams(-1, row1H))

        contentColumn.addView(Space(context), LinearLayout.LayoutParams(-1, (10 * d).toInt(), 0.25f))

        // Row 2: Ringer/DND pair + compact 2x2 Media card (left) beside Volume & Brightness sliders (right).
        val row2H = (184 * d).toInt()
        val row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        val leftStack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val pairPill = GlassCardContainer(context, 28f * d).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val padH = (8 * d).toInt()
            setPadding(padH, (4 * d).toInt(), padH, (4 * d).toInt())
            isClickable = true
            addView(ringerCircleBtn, LinearLayout.LayoutParams(0, -1, 1f))
            addView(View(context).apply { setBackgroundColor(0x2EFFFFFF) }, LinearLayout.LayoutParams(maxOf(1, (1 * d).toInt()), (22 * d).toInt()))
            addView(dndCircleBtn, LinearLayout.LayoutParams(0, -1, 1f))
        }
        leftStack.addView(pairPill, LinearLayout.LayoutParams(-1, (56 * d).toInt()))
        leftStack.addView(mediaCard, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = (10 * d).toInt() })
        row2.addView(leftStack, LinearLayout.LayoutParams(0, row2H, 1f).apply { marginEnd = colGap / 2 })

        val slidersRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        slidersRow.addView(volumeSlider, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = gap / 2 })
        slidersRow.addView(brightnessSlider, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = gap / 2 })
        row2.addView(slidersRow, LinearLayout.LayoutParams(0, row2H, 1f).apply { marginStart = colGap / 2 })
        contentColumn.addView(row2, LinearLayout.LayoutParams(-1, row2H))

        contentColumn.addView(Space(context), LinearLayout.LayoutParams(-1, (12 * d).toInt(), 0.35f))

        // Row 3: 4 labelled square toggles (moved up).
        val tGap = (6 * d).toInt()
        val row3 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        row3.addView(rotateTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = tGap })
        row3.addView(torchTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = tGap; marginEnd = tGap })
        row3.addView(locationTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = tGap; marginEnd = tGap })
        row3.addView(displayTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = tGap })
        contentColumn.addView(row3, LinearLayout.LayoutParams(-1, -2))

        contentColumn.addView(Space(context), LinearLayout.LayoutParams(-1, (10 * d).toInt(), 0.25f))

        // Row 4: Screenshot & Lock screen (Accessibility only) + Camera & Calculator.
        val row4 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        row4.addView(screenshotTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = tGap })
        row4.addView(lockTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = tGap; marginEnd = tGap })
        row4.addView(accSpacerLeft, LinearLayout.LayoutParams(0, 1, 1f))
        row4.addView(cameraTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = tGap; marginEnd = tGap })
        row4.addView(calculatorTile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = tGap })
        row4.addView(accSpacerRight, LinearLayout.LayoutParams(0, 1, 1f))
        contentColumn.addView(row4, LinearLayout.LayoutParams(-1, -2))
        setAccessibilityActionsVisible(false)

        contentColumn.addView(Space(context), LinearLayout.LayoutParams(-1, (8 * d).toInt(), 0.5f))
        contentColumn.addView(HandleBarView(context), LinearLayout.LayoutParams(-1, (14 * d).toInt()))

        val colW = minOf(resources.displayMetrics.widthPixels, (412 * d).toInt())
        val scrollHost = FrameLayout(context).apply {
            addView(contentColumn, LayoutParams(colW, -1, Gravity.CENTER_HORIZONTAL))
        }
        scrollView.apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isForceDarkAllowed = false
            addView(scrollHost, LayoutParams(-1, -2))
        }
        addView(scrollView, LayoutParams(-1, -1))

        setOnApplyWindowInsetsListener { _, insets ->
            val top = insets.displayCutout?.safeInsetTop ?: 0
            if (top != cutoutTopPx) {
                cutoutTopPx = top
                contentColumn.setPadding(hPad, topInsetPx(), hPad, (14 * d).toInt())
            }
            insets
        }
        updateClock()
        applyOpenVisuals(0f)
    }

    private fun topInsetPx(): Int {
        val statusBar = InsetsHelper.statusBarHeightFallback(context)
        return maxOf(statusBar, cutoutTopPx) + (8 * d).toInt()
    }

    fun updateClock() {
        val now = Date()
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        timeView.text = SimpleDateFormat(pattern, Locale.getDefault()).format(now)
        dateView.text = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(now)
    }

    fun setAccessibilityActionsVisible(visible: Boolean) {
        screenshotTile.visibility = if (visible) View.VISIBLE else View.GONE
        lockTile.visibility = if (visible) View.VISIBLE else View.GONE
        accSpacerLeft.visibility = if (visible) View.GONE else View.VISIBLE
        accSpacerRight.visibility = if (visible) View.GONE else View.VISIBLE
    }

    fun bindControls(state: ControlState) {
        updateClock()
        batteryView.text = "${state.batteryPercent}%"
        batteryGlyph.setState(state.batteryPercent, state.isCharging)

        wifiRowBtn.setActive(state.wifiOn)
        dataCircleBtn.setActive(state.mobileDataOn, ControlIconKind.DATA)
        hotspotCircleBtn.setActive(false, ControlIconKind.HOTSPOT)

        airplanePill.update(active = state.airplaneOn, icon = ControlIconKind.AIRPLANE, label = "Airplane\nmode")
        btPill.update(active = state.bluetoothOn, icon = ControlIconKind.BLUETOOTH, label = "Bluetooth")

        val ringerIcon = when (state.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> ControlIconKind.RINGER_SILENT
            AudioManager.RINGER_MODE_VIBRATE -> ControlIconKind.RINGER_VIBRATE
            else -> ControlIconKind.RINGER_NORMAL
        }
        ringerCircleBtn.setActive(state.ringerMode != AudioManager.RINGER_MODE_SILENT, ringerIcon)
        dndCircleBtn.setActive(state.dndOn, ControlIconKind.DND)

        volumeSlider.setFraction(ControlCenterMath.volumeToFraction(state.volume, state.maxVolume))
        brightnessSlider.setFraction(
            ControlCenterMath.brightnessToFraction(state.brightness, state.brightnessMin, state.brightnessMax)
        )

        rotateTile.update(active = state.autoRotateOn, icon = ControlIconKind.ROTATE, label = "Auto-rotate")
        torchTile.update(active = state.torchOn, icon = ControlIconKind.TORCH, label = "Torch")
        locationTile.update(active = state.locationOn, icon = ControlIconKind.LOCATION, label = "Location")
        displayTile.update(active = false, icon = ControlIconKind.DISPLAY, label = "Display")

        screenshotTile.update(active = false, icon = ControlIconKind.SCREENSHOT, label = "Screenshot")
        lockTile.update(active = false, icon = ControlIconKind.LOCK, label = "Lock screen")
        cameraTile.update(active = false, icon = ControlIconKind.CAMERA, label = "Camera")
        calculatorTile.update(active = false, icon = ControlIconKind.CALCULATOR, label = "Calculator")

        mediaCard.setPermissionState(state.hasNotificationAccess)
    }

    fun bindMedia(media: MediaState?, art: MediaArt?) {
        mediaCard.bind(media, art)
    }

    fun animateOpen() {
        isOpenTarget = true
        requestFocus()
        openSpring.animateToFinalPosition(1f)
    }

    fun animateClose() {
        isOpenTarget = false
        openSpring.animateToFinalPosition(0f)
    }

    fun cancelAnimations() {
        openSpring.cancel()
        isOpenTarget = false
    }

    private fun applyOpenVisuals(progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        backdrop.alpha = clamped
        scrollView.alpha = clamped
        contentColumn.translationY = -28f * d * (1f - progress)
        val scale = IslandMath.lerp(0.95f, 1f, progress)
        contentColumn.scaleX = scale
        contentColumn.scaleY = scale
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                callbacks.onCloseRequested()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = ev.rawX
            downY = ev.rawY
            closingBySwipe = false
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                closingBySwipe = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (dy < -touchSlop && abs(dy) > abs(dx) && !scrollView.canScrollVertically(1)) {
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
                closingBySwipe = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!closingBySwipe && dy < -closeSwipeThreshold && abs(dy) > abs(dx)) {
                    closingBySwipe = true
                    callbacks.onCloseRequested()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!closingBySwipe) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private class HandleBarView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73FFFFFF }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            val w = 40f * d
            val h = 4f * d
            val left = (width - w) / 2f
            val top = (height - h) / 2f
            rect.set(left, top, left + w, top + h)
            canvas.drawRoundRect(rect, h / 2f, h / 2f, paint)
        }
    }

    private class BatteryPillView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * d
            color = 0xCCFFFFFF.toInt()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
        private val rect = RectF()
        private var percent = 0

        fun setState(pct: Int, charging: Boolean) {
            percent = pct.coerceIn(0, 100)
            fill.color = when {
                charging -> 0xFF4CD964.toInt()
                percent <= 20 -> 0xFFFFB340.toInt()
                else -> 0xE6FFFFFF.toInt()
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val capW = 2f * d
            val bodyR = w - capW - 1f * d
            val strokeHalf = outline.strokeWidth / 2f
            rect.set(strokeHalf, strokeHalf, bodyR - strokeHalf, h - strokeHalf)
            canvas.drawRoundRect(rect, 3f * d, 3f * d, outline)
            val pad = 2f * d
            val innerMax = (bodyR - 2f * pad).coerceAtLeast(1f)
            val innerW = innerMax * (percent / 100f)
            if (innerW > 0.5f) {
                rect.set(pad, pad, pad + innerW, h - pad)
                canvas.drawRoundRect(rect, 1.5f * d, 1.5f * d, fill)
            }
            rect.set(bodyR + 0.6f * d, h * 0.3f, w, h * 0.7f)
            canvas.drawRoundRect(rect, 1f * d, 1f * d, fill)
        }
    }

    private class GlassCardContainer(context: Context, radiusPx: Float) : LinearLayout(context) {
        private val surface = GlassSurfacePainter(resources.displayMetrics.density, radiusPx)
        init {
            isForceDarkAllowed = false
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            surface.draw(canvas, width, height, GlassSurfacePainter.GLASS_INACTIVE_FILL)
        }
    }

    private class RoundGlassIconButton(
        context: Context,
        kind: ControlIconKind,
        description: String,
        onClick: () -> Unit
    ) : FrameLayout(context) {
        private val d = resources.displayMetrics.density
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GlassSurfacePainter.GLASS_INACTIVE_FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
            color = 0x59FFFFFF
        }
        private val glyph = ControlGlyphView(context, kind, Color.WHITE)

        init {
            isForceDarkAllowed = false
            setWillNotDraw(false)
            isClickable = true
            isFocusable = true
            contentDescription = description
            val s = (18 * d).toInt()
            addView(glyph, LayoutParams(s, s, Gravity.CENTER))
            setOnClickListener { onClick() }
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.65f else 1f
        }

        override fun onDraw(canvas: Canvas) {
            val r = minOf(width, height) / 2f
            canvas.drawCircle(width / 2f, height / 2f, r, fillPaint)
            canvas.drawCircle(width / 2f, height / 2f, r - rimPaint.strokeWidth / 2f, rimPaint)
        }
    }

    private class ClusterWifiRow(context: Context, onClick: () -> Unit) : LinearLayout(context) {
        private val d = resources.displayMetrics.density
        private val badge = CircleBadgeView(context, ControlIconKind.WIFI)
        private val labelView = TextView(context)

        init {
            isForceDarkAllowed = false
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = "Wi-Fi"
            setPadding((2 * d).toInt(), 0, (4 * d).toInt(), 0)
            setOnClickListener { onClick() }

            val bs = (40 * d).toInt()
            addView(badge, LayoutParams(bs, bs))
            labelView.apply {
                text = "Wi-Fi"
                textSize = 13.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(labelView, LayoutParams(0, -2, 1f).apply { marginStart = (10 * d).toInt() })
        }

        fun setActive(active: Boolean) {
            badge.setState(active, ControlIconKind.WIFI)
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.65f else 1f
        }
    }

    private class CircleIconButton(
        context: Context,
        kind: ControlIconKind,
        description: String,
        onClick: () -> Unit
    ) : FrameLayout(context) {
        private val badge = CircleBadgeView(context, kind)

        init {
            isForceDarkAllowed = false
            isClickable = true
            isFocusable = true
            contentDescription = description
            val bs = (42 * resources.displayMetrics.density).toInt()
            addView(badge, LayoutParams(bs, bs, Gravity.CENTER))
            setOnClickListener { onClick() }
        }

        fun setActive(active: Boolean, kind: ControlIconKind) {
            badge.setState(active, kind)
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.65f else 1f
        }
    }

    private class CircleBadgeView(context: Context, private var kind: ControlIconKind) : View(context) {
        private val d = resources.displayMetrics.density
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GlassSurfacePainter.CIRCLE_INACTIVE_FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f * d
            color = GlassSurfacePainter.CIRCLE_RIM_COLOR
        }
        private val glyph = ControlGlyphView(context, kind, Color.WHITE)
        private var active = false

        init {
            isForceDarkAllowed = false
        }

        fun setState(nextActive: Boolean, nextKind: ControlIconKind) {
            active = nextActive
            kind = nextKind
            bgPaint.color = if (active) GlassSurfacePainter.GLASS_ACTIVE_FILL else GlassSurfacePainter.CIRCLE_INACTIVE_FILL
            rimPaint.color = if (active) Color.TRANSPARENT else GlassSurfacePainter.CIRCLE_RIM_COLOR
            glyph.setState(nextKind, if (active) GlassSurfacePainter.DARK_ICON_COLOR else Color.WHITE)
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val s = (minOf(w, h) * 0.54f).toInt().coerceAtLeast(1)
            glyph.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY))
            glyph.layout(0, 0, s, s)
        }

        override fun onDraw(canvas: Canvas) {
            val r = minOf(width, height) / 2f
            canvas.drawCircle(width / 2f, height / 2f, r, bgPaint)
            if (rimPaint.color != Color.TRANSPARENT) {
                canvas.drawCircle(width / 2f, height / 2f, r - rimPaint.strokeWidth / 2f, rimPaint)
            }
            val save = canvas.save()
            canvas.translate((width - glyph.width) / 2f, (height - glyph.height) / 2f)
            glyph.draw(canvas)
            canvas.restoreToCount(save)
        }
    }

    private class PillGlassTile(
        context: Context,
        iconKind: ControlIconKind,
        label: String,
        private val showChevron: Boolean,
        onClick: () -> Unit
    ) : LinearLayout(context) {
        private val d = resources.displayMetrics.density
        private val surface = GlassSurfacePainter(d, 26f * d)
        private val badge = CircleBadgeView(context, iconKind)
        private val labelView = TextView(context)
        private val chevronView = ControlGlyphView(context, ControlIconKind.CHEVRON_RIGHT, 0xA6FFFFFF.toInt())
        private var fillColor = GlassSurfacePainter.GLASS_INACTIVE_FILL

        init {
            isForceDarkAllowed = false
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setWillNotDraw(false)
            isClickable = true
            isFocusable = true
            val pad = (10 * d).toInt()
            setPadding(pad, 0, pad, 0)
            setOnClickListener { onClick() }

            val bs = (40 * d).toInt()
            addView(badge, LayoutParams(bs, bs))
            labelView.apply {
                text = label
                textSize = 12.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(labelView, LayoutParams(0, -2, 1f).apply { marginStart = (10 * d).toInt() })
            if (showChevron) {
                addView(chevronView, LayoutParams((13 * d).toInt(), (13 * d).toInt()))
            }
        }

        fun update(active: Boolean, icon: ControlIconKind, label: String) {
            fillColor = if (active) GlassSurfacePainter.GLASS_ACTIVE_FILL else GlassSurfacePainter.GLASS_INACTIVE_FILL
            val fg = if (active) GlassSurfacePainter.DARK_ICON_COLOR else Color.WHITE
            badge.setState(active, icon)
            labelView.text = label
            labelView.setTextColor(fg)
            if (showChevron) {
                chevronView.setState(ControlIconKind.CHEVRON_RIGHT, if (active) 0x99141820.toInt() else 0xA6FFFFFF.toInt())
            }
            invalidate()
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.65f else 1f
        }

        override fun onDraw(canvas: Canvas) {
            surface.draw(canvas, width, height, fillColor, drawSheen = fillColor != GlassSurfacePainter.GLASS_ACTIVE_FILL)
        }
    }

    private class SquareToggleTile(
        context: Context,
        iconKind: ControlIconKind,
        label: String,
        onClick: () -> Unit
    ) : LinearLayout(context) {
        private val d = resources.displayMetrics.density
        private val box = SquareBoxView(context, iconKind)
        private val labelView = TextView(context)

        init {
            isForceDarkAllowed = false
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            val boxSize = (56 * d).toInt()
            addView(box, LayoutParams(boxSize, boxSize))
            labelView.apply {
                text = label
                textSize = 11f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(0xE6FFFFFF.toInt())
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
            }
            addView(labelView, LayoutParams(-1, -2).apply { topMargin = (5 * d).toInt() })
        }

        fun update(active: Boolean, icon: ControlIconKind, label: String) {
            box.setState(active, icon)
            labelView.text = label
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.65f else 1f
        }

        private class SquareBoxView(context: Context, iconKind: ControlIconKind) : View(context) {
            private val d = resources.displayMetrics.density
            private val surface = GlassSurfacePainter(d, 18f * d)
            private val glyph = ControlGlyphView(context, iconKind, Color.WHITE)
            private var active = false

            init {
                isForceDarkAllowed = false
            }

            fun setState(nextActive: Boolean, nextKind: ControlIconKind) {
                active = nextActive
                glyph.setState(nextKind, if (active) GlassSurfacePainter.DARK_ICON_COLOR else Color.WHITE)
                invalidate()
            }

            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val s = (24 * d).toInt()
                glyph.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY))
                glyph.layout(0, 0, s, s)
            }

            override fun onDraw(canvas: Canvas) {
                val fill = if (active) GlassSurfacePainter.GLASS_ACTIVE_FILL else GlassSurfacePainter.GLASS_INACTIVE_FILL
                surface.draw(canvas, width, height, fill, drawSheen = !active)
                val save = canvas.save()
                canvas.translate((width - glyph.width) / 2f, (height - glyph.height) / 2f)
                glyph.draw(canvas)
                canvas.restoreToCount(save)
            }
        }
    }

    private inner class MediaCardView(context: Context) : LinearLayout(context) {
        private val d = resources.displayMetrics.density
        private val surface = GlassSurfacePainter(d, 26f * d)
        private val artBox = FrameLayout(context)
        private val artSurface = GlassSurfacePainter(d, 12f * d)
        private val artView = ImageView(context)
        private val notePlaceholder = ControlGlyphView(context, ControlIconKind.MUSIC_NOTE, 0xCCFFFFFF.toInt())
        private val titleView = TextView(context)
        private val artistView = TextView(context)
        private val prevBtn = ControlIconButton(context, ControlIconKind.PREV, "Previous") { callbacks.onPrev() }
        private val playBtn = ControlIconButton(context, ControlIconKind.PLAY, "Play") { callbacks.onPlayPause() }
        private val nextBtn = ControlIconButton(context, ControlIconKind.NEXT, "Next") { callbacks.onNext() }
        private val permissionPrompt = TextView(context)
        private val mediaContent = LinearLayout(context)

        private var hasNotifAccess = false
        private var glowColor = IslandMath.DEFAULT_GLOW_COLOR
        private val glowColors = intArrayOf(withAlpha(glowColor, 78), withAlpha(glowColor, 0))
        private val glowStops = floatArrayOf(0f, 1f)
        private var glowShader = RadialGradient(0.5f, 0.3f, 0.8f, glowColors, glowStops, Shader.TileMode.CLAMP)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = glowShader }

        init {
            isForceDarkAllowed = false
            orientation = VERTICAL
            setWillNotDraw(false)
            isClickable = true
            val pad = (10 * d).toInt()
            setPadding(pad, pad, pad, (6 * d).toInt())

            permissionPrompt.apply {
                text = "Enable notification access for media"
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(0xE6FFFFFF.toInt())
                gravity = Gravity.CENTER
                setOnClickListener { callbacks.onMediaNotifAccess() }
            }
            addView(permissionPrompt, LayoutParams(-1, -1))

            mediaContent.orientation = VERTICAL
            val topClickArea = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { callbacks.onMediaOpen() }
            }
            val artSize = (38 * d).toInt()
            artBox.apply {
                setWillNotDraw(false)
                background = object : android.graphics.drawable.Drawable() {
                    override fun draw(canvas: Canvas) {
                        artSurface.draw(canvas, bounds.width(), bounds.height(), 0x33FFFFFF, drawSheen = false)
                    }
                    override fun setAlpha(alpha: Int) = Unit
                    override fun setColorFilter(cf: android.graphics.ColorFilter?) = Unit
                    @Deprecated("Deprecated in Java")
                    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
                }
                artView.scaleType = ImageView.ScaleType.CENTER_CROP
                artView.clipToOutline = true
                artView.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, 12f * d)
                    }
                }
                addView(artView, FrameLayout.LayoutParams(-1, -1))
                addView(notePlaceholder, FrameLayout.LayoutParams((18 * d).toInt(), (18 * d).toInt(), Gravity.CENTER))
            }
            topClickArea.addView(artBox, LayoutParams(artSize, artSize))

            val textCol = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleView.apply {
                text = "Not playing"
                textSize = 12.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            artistView.apply {
                textSize = 11f
                setTextColor(0xB3FFFFFF.toInt())
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
            }
            textCol.addView(titleView, LayoutParams(-1, -2))
            textCol.addView(artistView, LayoutParams(-1, -2).apply { topMargin = (2 * d).toInt() })
            topClickArea.addView(textCol, LayoutParams(0, -2, 1f).apply { marginStart = (8 * d).toInt() })
            mediaContent.addView(topClickArea, LayoutParams(-1, 0, 1f))

            val controls = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            val btnSize = (36 * d).toInt()
            controls.addView(prevBtn, LayoutParams(btnSize, btnSize))
            controls.addView(playBtn, LayoutParams(btnSize, btnSize).apply {
                marginStart = (4 * d).toInt()
                marginEnd = (4 * d).toInt()
            })
            controls.addView(nextBtn, LayoutParams(btnSize, btnSize))
            mediaContent.addView(controls, LayoutParams(-1, (36 * d).toInt()))
            addView(mediaContent, LayoutParams(-1, -1))
        }

        fun setPermissionState(granted: Boolean) {
            if (hasNotifAccess == granted) return
            hasNotifAccess = granted
            permissionPrompt.visibility = if (granted) View.GONE else View.VISIBLE
            mediaContent.visibility = if (granted) View.VISIBLE else View.GONE
        }

        fun bind(media: MediaState?, art: MediaArt?) {
            if (media == null) {
                titleView.text = "Not playing"
                artistView.visibility = View.GONE
                artView.setImageBitmap(null)
                notePlaceholder.visibility = View.VISIBLE
                playBtn.setKind(ControlIconKind.PLAY, "Play")
                setGlow(0x00000000)
                return
            }
            titleView.text = media.title
            if (media.artist.isBlank()) {
                artistView.visibility = View.GONE
            } else {
                artistView.text = media.artist
                artistView.visibility = View.VISIBLE
            }
            val bmp: Bitmap? = art?.bitmap
            // Never call recycle() on album art bitmaps.
            artView.setImageBitmap(bmp)
            notePlaceholder.visibility = if (bmp == null) View.VISIBLE else View.GONE
            playBtn.setKind(
                if (media.isPlaying) ControlIconKind.PAUSE else ControlIconKind.PLAY,
                if (media.isPlaying) "Pause" else "Play"
            )
            setGlow(art?.glowColor ?: IslandMath.DEFAULT_GLOW_COLOR)
        }

        private fun setGlow(color: Int) {
            if (color == glowColor) return
            glowColor = color
            val alpha = if (color == 0) 0 else 78
            glowColors[0] = withAlpha(color, alpha)
            glowColors[1] = withAlpha(color, 0)
            if (width > 0 && height > 0) {
                glowShader = RadialGradient(width * 0.25f, height * 0.22f, maxOf(width, height) * 0.85f, glowColors, glowStops, Shader.TileMode.CLAMP)
                glowPaint.shader = glowShader
            }
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) {
                glowShader = RadialGradient(w * 0.25f, h * 0.22f, maxOf(w, h) * 0.85f, glowColors, glowStops, Shader.TileMode.CLAMP)
                glowPaint.shader = glowShader
            }
        }

        override fun onDraw(canvas: Canvas) {
            surface.draw(canvas, width, height, GlassSurfacePainter.GLASS_INACTIVE_FILL)
            if (hasNotifAccess && glowColor != 0 && width > 0 && height > 0) {
                canvas.drawPath(surface.getClipPath(width, height), glowPaint)
            }
        }

        private fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    private class ControlIconButton(
        context: Context,
        kind: ControlIconKind,
        description: String,
        onClick: () -> Unit
    ) : FrameLayout(context) {
        private val glyph = ControlGlyphView(context, kind, Color.WHITE)

        init {
            isForceDarkAllowed = false
            isClickable = true
            isFocusable = true
            contentDescription = description
            val s = (20 * resources.displayMetrics.density).toInt()
            addView(glyph, LayoutParams(s, s, Gravity.CENTER))
            setOnClickListener { onClick() }
        }

        fun setKind(next: ControlIconKind, description: String) {
            glyph.setState(next, Color.WHITE)
            contentDescription = description
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.55f else 1f
        }
    }
}
