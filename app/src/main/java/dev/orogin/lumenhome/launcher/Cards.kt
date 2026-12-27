package dev.orogin.lumenhome.launcher

import android.content.*
import android.graphics.*
import android.os.BatteryManager
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.*
import android.widget.*
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import java.io.File
import kotlin.math.min

fun style(view: TextView, size: Float) {
    view.textSize = size
    view.gravity = Gravity.CENTER
    view.setTextColor(Color.WHITE)
    view.setShadowLayer(4f, 0f, 2f, 0x99000000.toInt())
}

fun widgetContent(context: Context, card: Card): View = when (card.type) {
    "battery" -> BatteryCard(context)
    "weather" -> WeatherCard(context)
    "photo" -> photoCard(context, card.id)
    else -> LinearLayout(context).apply {
        val d = context.resources.displayMetrics.density
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        val tall = card.h > 1
        val wide = card.w >= 3
        addView(TextClock(context).also {
            it.format12Hour = if (tall) "hh\nmm" else "h:mm"
            it.format24Hour = if (tall) "HH\nmm" else "HH:mm"
            it.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            it.fontFeatureSettings = "tnum"
            it.letterSpacing = -0.04f
            style(it, if (tall) 62f else if (wide) 48f else 40f)
            it.setShadowLayer(6f, 0f, 2f, 0x73000000)
            if (tall) it.setLineSpacing(0f, 0.80f)
        })
        addView(TextClock(context).also {
            it.format12Hour = "EEE, d MMM"
            it.format24Hour = "EEE, d MMM"
            it.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            style(it, 12.5f)
            it.setTextColor(0xCCFFFFFF.toInt())
            it.setShadowLayer(4f, 0f, 2f, 0x80000000.toInt())
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (2 * d).toInt() })
    }
}

fun photoFile(context: Context, id: String?): File =
    if (!id.isNullOrEmpty() && SlotLayout.isValidId(id)) File(context.filesDir, "photo_$id.jpg")
    else File(context.filesDir, "photo.jpg")

fun bigTemp(text: String): CharSequence {
    val end = text.indexOf('°') + 1
    if (end == 0) return text
    val formatted = text.replaceFirst("° ", "°\n")
    val out = SpannableString(formatted)
    out.setSpan(RelativeSizeSpan(2.15f), 0, end, 0)
    out.setSpan(StyleSpan(Typeface.BOLD), 0, end, 0)
    if (end < formatted.length) {
        out.setSpan(ForegroundColorSpan(0xCCFFFFFF.toInt()), end, formatted.length, 0)
    }
    return out
}

private fun photoCard(context: Context, id: String?): View {
    val image = ImageView(context)
    val radius = 24 * context.resources.displayMetrics.density
    image.scaleType = ImageView.ScaleType.CENTER_CROP
    image.outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) =
            outline.setRoundRect(0, 0, view.width, view.height, radius)
    }
    image.clipToOutline = true
    AppExecutors.io.execute {
        val target = photoFile(context, id)
        val bitmap = if (target.exists()) BitmapFactory.decodeFile(target.path) else null
        AppExecutors.runOnMain { if (bitmap != null) image.setImageBitmap(bitmap) }
    }
    return image
}

class BatteryCard(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7 * d
        strokeCap = Paint.Cap.ROUND
        color = 0x2EFFFFFF
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7 * d
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
        setShadowLayer(4f, 0f, 2f, 0x80000000.toInt())
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        color = 0xCCFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val oval = RectF()
    private var percent = 0
    private var charging = false
    private var label = ""
    private var listening = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            percent = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
            charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            label = "$percent%"
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = min(width, height) / 2f - 14 * d
        if (r <= 0f) return
        oval.set(x - r, y - r, x + r, y + r)
        canvas.drawArc(oval, 0f, 360f, false, trackPaint)
        val activeColor = when {
            charging -> 0xFF4CD964.toInt()
            percent <= 20 -> 0xFFFFB340.toInt()
            else -> 0xFFF5FFFFFF.toInt()
        }
        arcPaint.color = activeColor
        canvas.drawArc(oval, -90f, percent * 3.6f, false, arcPaint)
        textPaint.color = Color.WHITE
        val showSub = r >= 44 * d
        textPaint.textSize = r * if (showSub) 0.48f else 0.54f
        val textY = if (showSub) y + r * 0.06f else y + r * 0.19f
        canvas.drawText(label, x, textY, textPaint)
        if (showSub) {
            subPaint.textSize = r * 0.22f
            canvas.drawText(if (charging) "Charging" else "Battery", x, y + r * 0.36f, subPaint)
        }
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        else context.unregisterReceiver(receiver)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        listen(visibility == VISIBLE)
    }

    override fun onDetachedFromWindow() {
        listen(false)
        super.onDetachedFromWindow()
    }
}
