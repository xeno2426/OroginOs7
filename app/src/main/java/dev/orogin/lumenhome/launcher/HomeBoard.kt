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
    if (label != null) item.addView(TextView(context).also {
        it.text = label
        it.textSize = 11.5f
        it.maxLines = 1
        it.ellipsize = TextUtils.TruncateAt.END
        it.gravity = Gravity.CENTER
        it.setTextColor(Color.WHITE)
        it.setShadowLayer(4f, 0f, 1f, Color.BLACK)
    }, LinearLayout.LayoutParams(-1, -2))
    return item
}

class HomeBoard(
    context: Context,
    private val iconPx: Int,
    private val onLaunch: (ComponentName) -> Unit,
    private val onMove: (Int, Int) -> Unit,
    private val onRemove: (Int) -> Unit,
    private val onFolder: (Int) -> Unit
) : LinearLayout(context) {

    private val cells = arrayOfNulls<LinearLayout>(SlotLayout.SIZE)
    val dock: LinearLayout
    var onSwipeUp: () -> Unit = {}
    var onDropApp: (String, Int) -> Unit = { _, _ -> }
    private var downY = 0f

    init {
        val d = resources.displayMetrics.density
        orientation = VERTICAL
        addView(TextClock(context).also {
            it.textSize = 52f
            it.gravity = Gravity.CENTER
            it.setTextColor(Color.WHITE)
            it.setShadowLayer(8f, 0f, 2f, Color.BLACK)
        }, LayoutParams(-1, -2))
        val bin = TextView(context)
        bin.text = "Drop here to remove"
        bin.gravity = Gravity.CENTER
        bin.setTextColor(Color.WHITE)
        bin.setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
        bin.alpha = 0f
        bin.setOnDragListener { view, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> view.alpha = 1f
                DragEvent.ACTION_DRAG_ENDED -> view.alpha = 0f
                DragEvent.ACTION_DROP -> {
                    val state = event.localState
                    post { if (state is Int) onRemove(state) }
                }
            }
            true
        }
        addView(bin, LayoutParams(-1, -2))
        for (row in 0 until SlotLayout.ROWS) {
            addView(makeRow(row * SlotLayout.COLUMNS), LayoutParams(-1, 0, 1f))
        }
        dock = makeRow(SlotLayout.GRID)
        val side = (16 * d).toInt()
        addView(dock, LayoutParams(-1, (76 * d).toInt()).apply { setMargins(side, 0, side, (10 * d).toInt()) })
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) downY = event.y
        val swiped = event.actionMasked == MotionEvent.ACTION_MOVE &&
            downY - event.y > 48 * resources.displayMetrics.density
        if (swiped) onSwipeUp()
        return swiped
    }

    private fun makeRow(first: Int): LinearLayout {
        val row = LinearLayout(context)
        for (slot in first until first + SlotLayout.COLUMNS) {
            val cell = LinearLayout(context)
            cell.gravity = Gravity.CENTER
            cell.setOnDragListener { _, event ->
                if (event.action == DragEvent.ACTION_DROP) {
                    val state = event.localState
                    post { if (state is Int) onMove(state, slot) else onDropApp(state as String, slot) }
                }
                true
            }
            cells[slot] = cell
            row.addView(cell, LayoutParams(0, -1, 1f))
        }
        return row
    }

    fun bind(layout: SlotLayout, apps: Map<String, AppEntry>) {
        for (slot in cells.indices) {
            val cell = cells[slot] ?: continue
            cell.removeAllViews()
            val found = layout.apps(slot).mapNotNull { apps[it] }
            if (found.isEmpty()) continue
            val folder = layout.apps(slot).size > 1
            val label = if (slot >= SlotLayout.GRID) null else if (folder) "Folder" else found[0].label
            val item = appItem(context, if (folder) folderIcon(found) else found[0].icon, label, iconPx)
            item.setOnClickListener { if (folder) onFolder(slot) else onLaunch(found[0].component) }
            item.setOnLongClickListener { it.startDragAndDrop(null, View.DragShadowBuilder(it), slot, 0) }
            cell.addView(item, LayoutParams(-1, -2))
        }
    }

    private fun folderIcon(apps: List<AppEntry>): Bitmap {
        val out = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = 0x55FFFFFF
        val r = iconPx * 0.28f
        canvas.drawRoundRect(0f, 0f, iconPx.toFloat(), iconPx.toFloat(), r, r, paint)
        paint.color = Color.WHITE
        val gap = iconPx / 12
        val mini = (iconPx - gap * 3) / 2
        apps.take(4).forEachIndexed { i, app ->
            val x = gap + (i % 2) * (mini + gap)
            val y = gap + (i / 2) * (mini + gap)
            canvas.drawBitmap(app.icon, null, Rect(x, y, x + mini, y + mini), paint)
        }
        return out
    }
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
