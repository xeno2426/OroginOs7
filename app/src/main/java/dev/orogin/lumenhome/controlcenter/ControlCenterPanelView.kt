package dev.orogin.lumenhome.controlcenter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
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
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.island.IslandMath
import dev.orogin.lumenhome.island.MediaArt
import dev.orogin.lumenhome.island.MediaState
import kotlin.math.abs

/**
 * OriginOS-inspired Liquid Glass Control Center overlay view.
 * Uses cached blurred wallpaper backdrop (never a screen capture), original Canvas icons,
 * SpringAnimation open/close, and zero allocations in draw paths.
 */
class ControlCenterPanelView(
    context: Context,
    private val callbacks: Callbacks
) : FrameLayout(context) {

    interface Callbacks {
        fun onCloseRequested()
        fun onClosedSettled()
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
    private val closeSwipeThreshold = 36f * d

    private val backdrop = BackdropBlurView(context)
    private val contentColumn = LinearLayout(context)

    // Connectivity cluster items.
    private val wifiBtn = MiniClusterTile(context, ControlIconKind.WIFI, "Wi-Fi") { callbacks.onWifi() }
    private val dataBtn = MiniClusterTile(context, ControlIconKind.DATA, "Data") { callbacks.onMobileData() }
    private val hotspotBtn = MiniClusterTile(context, ControlIconKind.HOTSPOT, "Hotspot") { callbacks.onHotspot() }
    private val airplaneBtn = MiniClusterTile(context, ControlIconKind.AIRPLANE, "Airplane") { callbacks.onAirplane() }

    // Media card items.
    private val mediaCard = MediaCardView(context)

    // Quick tiles.
    private val btTile = QuickGlassTile(context, ControlIconKind.BLUETOOTH, "Bluetooth") { callbacks.onBluetooth() }
    private val ringerTile = QuickGlassTile(context, ControlIconKind.RINGER_NORMAL, "Sound") { callbacks.onRinger() }
    private val dndTile = QuickGlassTile(context, ControlIconKind.DND, "DND") { callbacks.onDnd() }
    private val torchTile = QuickGlassTile(context, ControlIconKind.TORCH, "Torch") { callbacks.onTorch() }
    private val rotateTile = QuickGlassTile(context, ControlIconKind.ROTATE, "Auto-rotate") { callbacks.onAutoRotate() }
    private val locationTile = QuickGlassTile(context, ControlIconKind.LOCATION, "Location") { callbacks.onLocation() }

    // Tall vertical sliders.
    private val brightnessSlider = VerticalSliderView(
        context,
        ControlIconKind.BRIGHTNESS,
        onFractionChanged = { f, commit -> callbacks.onBrightness(f, commit) }
    )
    private val volumeSlider = VerticalSliderView(
        context,
        ControlIconKind.VOLUME,
        onFractionChanged = { f, commit -> callbacks.onVolume(f, commit) },
        onIconTap = { callbacks.onVolumePanel() }
    )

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
        isFocusable = true
        isFocusableInTouchMode = true

        backdrop.setOnClickListener { callbacks.onCloseRequested() }
        addView(backdrop, LayoutParams(-1, -1))

        val hPad = (16 * d).toInt()
        val gap = (12 * d).toInt()
        contentColumn.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, topInsetPx(), hPad, (24 * d).toInt())
            // Consume clicks inside the column so tapping gaps doesn't close prematurely.
            isClickable = true
        }

        // Top subtle pill indicator / swipe area.
        contentColumn.addView(HandleBarView(context), LinearLayout.LayoutParams(-1, (20 * d).toInt()))

        // Row 1: Connectivity cluster + Media card (156dp tall).
        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val row1H = (156 * d).toInt()
        val cluster = GlassCardContainer(context, 26f * d).apply {
            orientation = LinearLayout.VERTICAL
            val innerPad = (10 * d).toInt()
            setPadding(innerPad, innerPad, innerPad, innerPad)
            val cRowTop = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            cRowTop.addView(wifiBtn, LinearLayout.LayoutParams(0, -1, 1f))
            cRowTop.addView(dataBtn, LinearLayout.LayoutParams(0, -1, 1f))
            val cRowBot = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            cRowBot.addView(hotspotBtn, LinearLayout.LayoutParams(0, -1, 1f))
            cRowBot.addView(airplaneBtn, LinearLayout.LayoutParams(0, -1, 1f))
            addView(cRowTop, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(cRowBot, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        row1.addView(cluster, LinearLayout.LayoutParams(0, row1H, 1f).apply { marginEnd = gap / 2 })
        row1.addView(mediaCard, LinearLayout.LayoutParams(0, row1H, 1f).apply { marginStart = gap / 2 })
        contentColumn.addView(row1, LinearLayout.LayoutParams(-1, row1H).apply { topMargin = (6 * d).toInt() })

        // Row 2: 2x2 quick tiles + 2 tall vertical sliders (176dp tall).
        val row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val row2H = (176 * d).toInt()
        val tilesGrid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val tRow1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tRow1.addView(btTile, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = gap / 2 })
        tRow1.addView(ringerTile, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = gap / 2 })
        val tRow2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tRow2.addView(dndTile, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = gap / 2 })
        tRow2.addView(torchTile, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = gap / 2 })
        tilesGrid.addView(tRow1, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = gap / 2 })
        tilesGrid.addView(tRow2, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = gap / 2 })
        row2.addView(tilesGrid, LinearLayout.LayoutParams(0, row2H, 1f).apply { marginEnd = gap / 2 })

        val slidersRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        slidersRow.addView(brightnessSlider, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = gap / 2 })
        slidersRow.addView(volumeSlider, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = gap / 2 })
        row2.addView(slidersRow, LinearLayout.LayoutParams(0, row2H, 1f).apply { marginStart = gap / 2 })
        contentColumn.addView(row2, LinearLayout.LayoutParams(-1, row2H).apply { topMargin = gap })

        // Row 3: Auto-rotate + Location (74dp tall).
        val row3 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val row3H = (74 * d).toInt()
        row3.addView(rotateTile, LinearLayout.LayoutParams(0, row3H, 1f).apply { marginEnd = gap / 2 })
        row3.addView(locationTile, LinearLayout.LayoutParams(0, row3H, 1f).apply { marginStart = gap / 2 })
        contentColumn.addView(row3, LinearLayout.LayoutParams(-1, row3H).apply { topMargin = gap })

        val colW = minOf(resources.displayMetrics.widthPixels, (392 * d).toInt())
        addView(contentColumn, LayoutParams(colW, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        setOnApplyWindowInsetsListener { _, insets ->
            val top = insets.displayCutout?.safeInsetTop ?: 0
            if (top != cutoutTopPx) {
                cutoutTopPx = top
                contentColumn.setPadding(hPad, topInsetPx(), hPad, (24 * d).toInt())
            }
            insets
        }
        applyOpenVisuals(0f)
    }

    private fun topInsetPx(): Int {
        val statusBar = InsetsHelper.statusBarHeightFallback(context)
        return maxOf(statusBar, cutoutTopPx) + (10 * d).toInt()
    }

    fun bindControls(state: ControlState) {
        wifiBtn.setActive(state.wifiOn, 0xFF2E7CF6.toInt())
        dataBtn.setActive(false, 0xFF34C759.toInt())
        hotspotBtn.setActive(false, 0xFF34C759.toInt())
        airplaneBtn.setActive(false, 0xFFFF9500.toInt())

        btTile.update(
            active = state.bluetoothOn,
            activeColor = 0xFF2E7CF6.toInt(),
            icon = ControlIconKind.BLUETOOTH,
            label = "Bluetooth",
            subtitle = if (state.bluetoothOn) "On" else "Off"
        )
        val (ringerIcon, ringerSub, ringerActive) = when (state.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> Triple(ControlIconKind.RINGER_SILENT, "Silent", false)
            AudioManager.RINGER_MODE_VIBRATE -> Triple(ControlIconKind.RINGER_VIBRATE, "Vibrate", true)
            else -> Triple(ControlIconKind.RINGER_NORMAL, "Sound", true)
        }
        ringerTile.update(
            active = ringerActive,
            activeColor = 0xFF34C759.toInt(),
            icon = ringerIcon,
            label = "Ringer",
            subtitle = if (state.hasDndAccess) ringerSub else "$ringerSub · No silent"
        )
        dndTile.update(
            active = state.dndOn,
            activeColor = 0xFF8E5CF6.toInt(),
            icon = ControlIconKind.DND,
            label = "DND",
            subtitle = when {
                !state.hasDndAccess -> "Allow access"
                state.dndOn -> "On"
                else -> "Off"
            }
        )
        torchTile.update(
            active = state.torchOn,
            activeColor = 0xFFFFB340.toInt(),
            icon = ControlIconKind.TORCH,
            label = "Torch",
            subtitle = when {
                !state.torchAvailable -> "Unavailable"
                state.torchOn -> "On"
                else -> "Off"
            }
        )
        rotateTile.update(
            active = state.autoRotateOn,
            activeColor = 0xFF2E7CF6.toInt(),
            icon = ControlIconKind.ROTATE,
            label = "Auto-rotate",
            subtitle = when {
                !state.hasWriteSettings -> "Allow access"
                state.autoRotateOn -> "On"
                else -> "Off"
            }
        )
        locationTile.update(
            active = state.locationOn,
            activeColor = 0xFF2E7CF6.toInt(),
            icon = ControlIconKind.LOCATION,
            label = "Location",
            subtitle = if (state.locationOn) "On · Settings" else "Off · Settings"
        )

        brightnessSlider.setFraction(
            ControlCenterMath.brightnessToFraction(state.brightness, state.brightnessMin, state.brightnessMax)
        )
        volumeSlider.setFraction(ControlCenterMath.volumeToFraction(state.volume, state.maxVolume))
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
        contentColumn.alpha = clamped
        contentColumn.translationY = -36f * d * (1f - progress)
        val scale = IslandMath.lerp(0.94f, 1f, progress)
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
                if (dy < -touchSlop && abs(dy) > abs(dx)) {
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
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            val w = 38f * d
            val h = 4f * d
            val left = (width - w) / 2f
            val top = (height - h) / 2f
            rect.set(left, top, left + w, top + h)
            canvas.drawRoundRect(rect, h / 2f, h / 2f, paint)
        }
    }

    private class GlassCardContainer(context: Context, radiusPx: Float) : LinearLayout(context) {
        private val surface = GlassSurfacePainter(resources.displayMetrics.density, radiusPx)
        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            surface.draw(canvas, width, height, 0x24FFFFFF)
        }
    }

    private class MiniClusterTile(
        context: Context,
        iconKind: ControlIconKind,
        label: String,
        onClick: () -> Unit
    ) : LinearLayout(context) {
        private val d = resources.displayMetrics.density
        private val badge = CircleBadgeView(context, iconKind)
        private val labelView = TextView(context)

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            val badgeSize = (42 * d).toInt()
            addView(badge, LayoutParams(badgeSize, badgeSize))

            labelView.apply {
                text = label
                textSize = 10f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(0xE6FFFFFF.toInt())
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
            }
            addView(labelView, LayoutParams(-1, -2).apply { topMargin = (3 * d).toInt() })
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.65f else 1f
        }

        fun setActive(active: Boolean, activeColor: Int) {
            badge.setColors(if (active) activeColor else 0x29FFFFFF, Color.WHITE)
        }

        private class CircleBadgeView(context: Context, iconKind: ControlIconKind) : View(context) {
            private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x29FFFFFF }
            private val glyph = ControlGlyphView(context, iconKind, Color.WHITE)

            fun setColors(bg: Int, fg: Int) {
                bgPaint.color = bg
                glyph.setState(nextKind = currentKind, color = fg)
                invalidate()
            }

            private val currentKind = iconKind

            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val size = (minOf(w, h) * 0.56f).toInt().coerceAtLeast(1)
                glyph.measure(
                    MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
                )
                glyph.layout(0, 0, size, size)
            }

            override fun onDraw(canvas: Canvas) {
                val r = minOf(width, height) / 2f
                canvas.drawCircle(width / 2f, height / 2f, r, bgPaint)
                val save = canvas.save()
                canvas.translate((width - glyph.width) / 2f, (height - glyph.height) / 2f)
                glyph.draw(canvas)
                canvas.restoreToCount(save)
            }
        }
    }

    private class QuickGlassTile(
        context: Context,
        iconKind: ControlIconKind,
        label: String,
        onClick: () -> Unit
    ) : LinearLayout(context) {
        private val d = resources.displayMetrics.density
        private val surface = GlassSurfacePainter(d, 22f * d)
        private val glyph = ControlGlyphView(context, iconKind, Color.WHITE)
        private val titleView = TextView(context)
        private val subView = TextView(context)
        private var fillColor = 0x24FFFFFF

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setWillNotDraw(false)
            isClickable = true
            isFocusable = true
            val pad = (11 * d).toInt()
            setPadding(pad, (8 * d).toInt(), pad, (8 * d).toInt())
            setOnClickListener { onClick() }

            val iconSize = (22 * d).toInt()
            addView(glyph, LayoutParams(iconSize, iconSize))

            titleView.apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(titleView, LayoutParams(-1, -2).apply { topMargin = (5 * d).toInt() })

            subView.apply {
                textSize = 10f
                setTextColor(0xB3FFFFFF.toInt())
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(subView, LayoutParams(-1, -2))
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            alpha = if (pressed) 0.65f else 1f
        }

        fun update(active: Boolean, activeColor: Int, icon: ControlIconKind, label: String, subtitle: String) {
            fillColor = if (active) activeColor else 0x24FFFFFF
            glyph.setState(icon, Color.WHITE)
            titleView.text = label
            subView.text = subtitle
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            surface.draw(canvas, width, height, fillColor)
        }
    }

    private inner class MediaCardView(context: Context) : LinearLayout(context) {
        private val d = resources.displayMetrics.density
        private val surface = GlassSurfacePainter(d, 26f * d)
        private val artView = ImageView(context)
        private val titleView = TextView(context)
        private val artistView = TextView(context)
        private val prevBtn = ControlIconButton(context, ControlIconKind.PREV, "Previous") { callbacks.onPrev() }
        private val playBtn = ControlIconButton(context, ControlIconKind.PLAY, "Play") { callbacks.onPlayPause() }
        private val nextBtn = ControlIconButton(context, ControlIconKind.NEXT, "Next") { callbacks.onNext() }
        private val permissionPrompt = TextView(context)
        private val mediaContent = LinearLayout(context)

        private var hasNotifAccess = false
        private var glowColor = IslandMath.DEFAULT_GLOW_COLOR
        private val glowColors = intArrayOf(withAlpha(glowColor, 95), withAlpha(glowColor, 0))
        private val glowStops = floatArrayOf(0f, 1f)
        private var glowShader = RadialGradient(0.5f, 0.35f, 0.8f, glowColors, glowStops, Shader.TileMode.CLAMP)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = glowShader }
        private val rect = RectF()

        init {
            orientation = VERTICAL
            setWillNotDraw(false)
            val pad = (12 * d).toInt()
            setPadding(pad, pad, pad, pad)

            permissionPrompt.apply {
                text = "Enable notification access for media controls"
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(0xE6FFFFFF.toInt())
                gravity = Gravity.CENTER
                setOnClickListener { callbacks.onMediaNotifAccess() }
            }
            addView(permissionPrompt, LayoutParams(-1, -1))

            mediaContent.orientation = VERTICAL
            val topRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { callbacks.onMediaOpen() }
            }
            val artSize = (40 * d).toInt()
            artView.scaleType = ImageView.ScaleType.CENTER_CROP
            artView.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 10f * d)
                }
            }
            artView.clipToOutline = true
            topRow.addView(artView, LayoutParams(artSize, artSize))

            val textCol = LinearLayout(context).apply { orientation = VERTICAL }
            titleView.apply {
                text = "No media"
                textSize = 12.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            artistView.apply {
                text = "Play music to control"
                textSize = 11f
                setTextColor(0xA6FFFFFF.toInt())
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            textCol.addView(titleView, LayoutParams(-1, -2))
            textCol.addView(artistView, LayoutParams(-1, -2).apply { topMargin = (2 * d).toInt() })
            topRow.addView(textCol, LayoutParams(0, -2, 1f).apply { marginStart = (8 * d).toInt() })
            mediaContent.addView(topRow, LayoutParams(-1, 0, 1f))

            val controls = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            val btnSize = (40 * d).toInt()
            controls.addView(prevBtn, LayoutParams(btnSize, btnSize))
            controls.addView(playBtn, LayoutParams(btnSize, btnSize).apply {
                marginStart = (4 * d).toInt()
                marginEnd = (4 * d).toInt()
            })
            controls.addView(nextBtn, LayoutParams(btnSize, btnSize))
            mediaContent.addView(controls, LayoutParams(-1, (48 * d).toInt()))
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
                titleView.text = "No media"
                artistView.text = "Open a player"
                artView.setImageBitmap(null)
                playBtn.setKind(ControlIconKind.PLAY, "Play")
                setGlow(IslandMath.DEFAULT_GLOW_COLOR)
                return
            }
            titleView.text = media.title
            artistView.text = media.artist.ifBlank { "Playing" }
            val bmp: Bitmap? = art?.bitmap
            // Never call recycle() on album art bitmaps.
            artView.setImageBitmap(bmp)
            playBtn.setKind(
                if (media.isPlaying) ControlIconKind.PAUSE else ControlIconKind.PLAY,
                if (media.isPlaying) "Pause" else "Play"
            )
            setGlow(art?.glowColor ?: IslandMath.DEFAULT_GLOW_COLOR)
        }

        private fun setGlow(color: Int) {
            if (color == glowColor) return
            glowColor = color
            glowColors[0] = withAlpha(color, 95)
            glowColors[1] = withAlpha(color, 0)
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) {
                glowShader = RadialGradient(w * 0.25f, h * 0.25f, maxOf(w, h) * 0.9f, glowColors, glowStops, Shader.TileMode.CLAMP)
                glowPaint.shader = glowShader
            }
        }

        override fun onDraw(canvas: Canvas) {
            surface.draw(canvas, width, height, 0x24FFFFFF)
            if (hasNotifAccess && width > 0 && height > 0) {
                rect.set(0f, 0f, width.toFloat(), height.toFloat())
                canvas.drawRoundRect(rect, 26f * d, 26f * d, glowPaint)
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
