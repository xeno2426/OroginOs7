package dev.orogin.lumenhome.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

class ResizeFrame(
    context: Context,
    private val grid: Grid,
    private val card: View,
    slot: Int,
    size: Card,
    private val canPlace: (Int, Int, Int) -> Boolean,
    private val commit: (Int, Int, Int) -> Unit,
    private val dismiss: () -> Unit
) : View(context) {
    private val d = resources.displayMetrics.density
    private val startCol = slot % 4
    private val startRow = slot / 4
    private val startW = size.w
    private val startH = size.h
    private var col = startCol
    private var row = startRow
    private var w = startW
    private var h = startH
    private var edge = 0
    private val location = IntArray(2)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.style = Paint.Style.STROKE
        it.strokeWidth = 2 * d
        it.color = 0xFF33B5FF.toInt()
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = 0xFF33B5FF.toInt() }

    override fun onDraw(canvas: Canvas) {
        val r = 8 * d
        canvas.drawRect(r, r, width - r, height - r, line)
        diamond(canvas, r, height / 2f)
        diamond(canvas, width - r, height / 2f)
        diamond(canvas, width / 2f, r)
        diamond(canvas, width / 2f, height - r)
    }

    private fun diamond(canvas: Canvas, x: Float, y: Float) {
        val s = 5 * d
        canvas.save()
        canvas.rotate(45f, x, y)
        canvas.drawRect(x - s, y - s, x + s, y + s, dot)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val tx = minOf(32 * d, width / 3f)
        val ty = minOf(32 * d, height / 3f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                edge = when {
                    event.x < tx -> 1
                    event.x > width - tx -> 2
                    event.y < ty -> 3
                    event.y > height - ty -> 4
                    else -> 0
                }
            }
            MotionEvent.ACTION_MOVE -> if (edge != 0) drag(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> {
                val active = edge
                edge = 0
                if (active == 0) dismiss() else commit(row * 4 + col, w, h)
            }
            MotionEvent.ACTION_CANCEL -> {
                if (edge != 0) {
                    col = startCol
                    row = startRow
                    w = startW
                    h = startH
                    card.layoutParams = Grid.Cell(col, row, w, h)
                    layoutParams = Grid.Cell(col, row, w, h)
                }
                edge = 0
            }
        }
        return true
    }

    private fun drag(x: Float, y: Float) {
        if (grid.width <= 0 || grid.height <= 0) return
        grid.getLocationOnScreen(location)
        val c = ((x - location[0]) / (grid.width / 4f)).roundToInt()
        val r = ((y - location[1]) / (grid.height / grid.rows.toFloat())).roundToInt()
        var left = col
        var top = row
        var right = col + w
        var bottom = row + h
        when (edge) {
            1 -> left = c.coerceIn(0, right - 2)
            2 -> right = c.coerceIn(left + 2, 4)
            3 -> top = r.coerceIn(0, bottom - 1)
            else -> bottom = r.coerceIn(top + 1, grid.rows)
        }
        if (!canPlace(top * 4 + left, right - left, bottom - top)) return
        col = left
        row = top
        w = right - left
        h = bottom - top
        card.layoutParams = Grid.Cell(col, row, w, h)
        layoutParams = Grid.Cell(col, row, w, h)
    }
}
