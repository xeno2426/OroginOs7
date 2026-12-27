package dev.orogin.lumenhome.launcher

import android.content.ComponentName
import android.content.Context
import android.graphics.*
import android.text.TextUtils
import android.view.*
import android.widget.*
import dev.orogin.lumenhome.R

fun appItem(context: Context, icon: Bitmap, label: String?, iconPx: Int): LinearLayout {
    val item = LinearLayout(context)
    item.orientation = LinearLayout.VERTICAL
    item.gravity = Gravity.CENTER_HORIZONTAL
    val image = ImageView(context)
    image.setImageBitmap(icon)
    item.addView(image, LinearLayout.LayoutParams(iconPx, iconPx))
    val labelGap = (6 * context.resources.displayMetrics.density).toInt()
    if (label != null) item.addView(TextView(context).also {
        it.text = label
        it.textSize = 11.5f
        it.maxLines = 1
        it.ellipsize = TextUtils.TruncateAt.END
        it.gravity = Gravity.CENTER
        it.setTextColor(Color.WHITE)
        it.setShadowLayer(4f, 0f, 2f, 0x99000000.toInt())
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = labelGap })
    return item
}

class FolderView(
    context: Context,
    private val iconPx: Int,
    private val onLaunch: (ComponentName) -> Unit,
    private val onTakeOut: (Int, String) -> Unit
) : FrameLayout(context) {
    val panel = GridLayout(context)

    init {
        val pad = (14 * resources.displayMetrics.density).toInt()
        setBackgroundColor(0x66000000)
        visibility = View.GONE
        panel.columnCount = 3
        panel.setBackgroundResource(R.drawable.bg_glass_card)
        panel.setPadding(pad, pad, pad, pad)
        panel.isClickable = true
        addView(panel, LayoutParams(-2, -2, Gravity.CENTER))
        setOnClickListener { close() }
    }

    fun open(slot: Int, apps: List<AppEntry>) {
        panel.removeAllViews()
        val cell = (92 * resources.displayMetrics.density).toInt()
        for (app in apps) {
            val item = appItem(context, app.icon, app.label, iconPx)
            item.gravity = Gravity.CENTER
            item.setOnClickListener {
                close()
                onLaunch(app.component)
            }
            item.setOnLongClickListener {
                close()
                onTakeOut(slot, app.component.flattenToString())
                true
            }
            panel.addView(item, ViewGroup.LayoutParams(cell, cell))
        }
        visibility = View.VISIBLE
    }

    fun close() {
        visibility = View.GONE
    }
}
