package dev.orogin.lumenhome.launcher

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import dev.orogin.lumenhome.R

class HomeBoard(
    context: Context,
    private val iconPx: Int,
    private val onLaunch: (ComponentName) -> Unit,
    private val onMove: (Int, Int) -> Unit,
    private val onRemove: (Int) -> Unit
) : LinearLayout(context) {

    private val cells = arrayOfNulls<LinearLayout>(SlotLayout.SIZE)
    var onSwipeUp: () -> Unit = {}
    private var downY = 0f

    // Icons consume touches, so catch upward swipes before they do.
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) downY = event.y
        val swiped = event.actionMasked == MotionEvent.ACTION_MOVE &&
            downY - event.y > 48 * resources.displayMetrics.density
        if (swiped) onSwipeUp()
        return swiped
    }

    init {
        val d = resources.displayMetrics.density
        orientation = LinearLayout.VERTICAL
        addView(TextClock(context).apply {
            textSize = 52f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(-1, -2))
        val bin = TextView(context).apply {
            text = "Drop here to remove"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
            alpha = 0f
        }
        bin.setOnDragListener { view, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> view.alpha = 1f
                DragEvent.ACTION_DRAG_ENDED -> view.alpha = 0f
                DragEvent.ACTION_DROP -> {
                    val from = event.localState as Int
                    post { onRemove(from) }
                }
            }
            true
        }
        addView(bin, LinearLayout.LayoutParams(-1, -2))
        for (row in 0 until SlotLayout.ROWS) {
            addView(makeRow(row * SlotLayout.COLUMNS), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val dock = makeRow(SlotLayout.GRID)
        dock.setBackgroundResource(R.drawable.bg_glass_card)
        addView(dock, LinearLayout.LayoutParams(-1, (84 * d).toInt()))
    }

    private fun makeRow(first: Int): LinearLayout {
        val row = LinearLayout(context)
        for (slot in first until first + SlotLayout.COLUMNS) {
            val cell = LinearLayout(context)
            cell.gravity = Gravity.CENTER
            cell.setOnDragListener { _, event ->
                if (event.action == DragEvent.ACTION_DROP) {
                    val from = event.localState as Int
                    post { onMove(from, slot) }
                }
                true
            }
            cells[slot] = cell
            row.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return row
    }

    fun bind(layout: SlotLayout, apps: Map<String, AppEntry>) {
        for (slot in cells.indices) {
            val cell = cells[slot] ?: continue
            cell.removeAllViews()
            val app = layout[slot]?.let { apps[it] } ?: continue
            val item = LinearLayout(context)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER_HORIZONTAL
            val icon = ImageView(context)
            icon.setImageBitmap(app.icon)
            item.addView(icon, LinearLayout.LayoutParams(iconPx, iconPx))
            if (slot < SlotLayout.GRID) {
                item.addView(TextView(context).apply {
                    text = app.label
                    textSize = 11.5f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            item.setOnClickListener { onLaunch(app.component) }
            item.setOnLongClickListener { it.startDragAndDrop(null, View.DragShadowBuilder(it), slot, 0) }
            cell.addView(item, LinearLayout.LayoutParams(-1, -2))
        }
    }
}
