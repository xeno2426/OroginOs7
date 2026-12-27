package dev.orogin.lumenhome.launcher

import android.content.*
import android.graphics.*
import android.os.BatteryManager
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.view.*
import android.widget.*
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import java.io.File
import kotlin.math.min

fun style(view: TextView, size: Float) {
    view.textSize = size
    view.gravity = Gravity.CENTER
    view.setTextColor(Color.WHITE)
    view.setShadowLayer(4f, 0f, 1f, Color.BLACK)
}

fun widgetContent(context: Context, card: Card): View = when (card.type) {
    "battery" -> BatteryCard(context)
    "weather" -> WeatherCard(context)
    "photo" -> photoCard(context, card.id)
    else -> LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        val tall = card.h > 1
        addView(TextClock(context).also {
            it.format12Hour = if (tall) "hh\nmm" else "h:mm"
            it.format24Hour = if (tall) "HH\nmm" else "HH:mm"
            style(it, if (tall) 56f else 36f)
            it.setLineSpacing(0f, 0.85f)
        })
        addView(TextClock(context).also {
            it.format12Hour = "EEE, d MMM"
            it.format24Hour = "EEE, d MMM"
            style(it, 13f)
        })
    }
}

fun photoFile(context: Context, id: String?): File =
    if (!id.isNullOrEmpty() && SlotLayout.isValidId(id)) File(context.filesDir, "photo_$id.jpg")
    else File(context.filesDir, "photo.jpg")

fun bigTemp(text: String): CharSequence {
    val end = text.indexOf('°') + 1
    if (end == 0) return text
    val out = SpannableString(text.replaceFirst("° ", "°\n"))
    out.setSpan(RelativeSizeSpan(2f), 0, end, 0)
    return out
}

private fun photoCard(context: Context, id: String?): View {
    val image = ImageView(context)
    val radius = 22 * context.resources.displayMetrics.density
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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var percent = 0
    private var charging = false
    private var label = ""
    private var listening = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            percent = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 /
                intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            label = "$percent%"
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = min(width, height) / 2f - 14 * d
        oval.set(x - r, y - r, x + r, y + r)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 7 * d
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0x33FFFFFF
        canvas.drawArc(oval, 0f, 360f, false, paint)
        paint.color = if (charging) 0xFF4CD964.toInt() else Color.WHITE
        canvas.drawArc(oval, -90f, percent * 3.6f, false, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = r * 0.5f
        canvas.drawText(label, x, y + r * 0.18f, paint)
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
