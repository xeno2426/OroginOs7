package dev.orogin.lumenhome.launcher

import android.content.*
import android.graphics.*
import android.view.*
import android.widget.*
import dev.orogin.lumenhome.R
import kotlin.math.roundToInt

class Grid(context: Context, val rows: Int) : ViewGroup(context) {
    class Cell(val col: Int, val row: Int, val w: Int, val h: Int) : ViewGroup.LayoutParams(0, 0)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val height = MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(width, height)
        for (i in 0 until childCount) {
            val p = getChildAt(i).layoutParams as Cell
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(width / 4 * p.w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height / rows * p.h, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val p = child.layoutParams as Cell
            val x = width / 4 * p.col
            val y = height / rows * p.row
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
    }
}

class HomeBoard(
    context: Context,
    private val iconPx: Int,
    private val onLaunch: (ComponentName) -> Unit,
    private val onMove: (Int, Int) -> Unit,
    private val onRemove: (Int) -> Unit,
    private val onFolder: (Int) -> Unit
) : LinearLayout(context) {
    private val d = resources.displayMetrics.density
    private val grid = Grid(context, SlotLayout.ROWS)
    val dock = Grid(context, 1)
    var onSwipeUp: () -> Unit = {}
    var onSwipeDown: () -> Unit = {}
    var onDropApp: (String, Int) -> Unit = { _, _ -> }
    var onDropWidget: (String, Int) -> Unit = { _, _ -> }
    var onWidgetTap: (Int) -> Unit = {}
    var glass: Bitmap? = null
    private var model: SlotLayout? = null
    private var downX = 0f
    private var downY = 0f
    private var swipeHandled = false
    var onResize: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    private var frame: ResizeFrame? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    fun showFrame(slot: Int) {
        clearFrame()
        val card = model?.widget(slot) ?: return
        val view = grid.findViewWithTag<View>(slot) ?: return
        val outline = ResizeFrame(context, grid, view, slot, card,
            { to, w, h -> model?.fits(to, w, h, slot) == true },
            { to, w, h -> post { onResize(slot, to, w, h); showFrame(to) } },
            { clearFrame() })
        grid.addView(outline, Grid.Cell(slot % 4, slot / 4, card.w, card.h))
        frame = outline
    }

    fun clearFrame() {
        frame?.let { grid.removeView(it) }
        frame = null
    }

    init {
        orientation = VERTICAL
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
        addView(grid, LayoutParams(-1, 0, 1f))
        val side = (16 * d).toInt()
        addView(dock, LayoutParams(-1, (76 * d).toInt()).apply { setMargins(side, 0, side, (10 * d).toInt()) })
        listen(grid, 0)
        listen(dock, SlotLayout.GRID)
    }

    private fun listen(target: Grid, first: Int) {
        target.setOnDragListener { _, event ->
            if (event.action == DragEvent.ACTION_DROP) {
                val state = event.localState
                val card = when (state) {
                    is Int -> model?.widget(state)
                    is Card -> state
                    else -> null
                }
                val w = card?.w ?: 1
                val h = card?.h ?: 1
                val col = (event.x / target.width * 4 - w / 2f).roundToInt().coerceIn(0, 4 - w)
                val row = (event.y / target.height * target.rows - h / 2f).roundToInt()
                    .coerceIn(0, maxOf(0, target.rows - h))
                val slot = first + row * 4 + col
                post {
                    when (state) {
                        is Int -> onMove(state, slot)
                        is Card -> onDropWidget(state.type, slot)
                        is String -> onDropApp(state, slot)
                    }
                }
            }
            true
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        frame?.let {
            val area = Rect()
            it.getGlobalVisibleRect(area)
            if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                !area.contains(event.rawX.toInt(), event.rawY.toInt())) clearFrame()
        }
        if (frame != null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                swipeHandled = false
            }
            MotionEvent.ACTION_MOVE -> if (!swipeHandled) {
                when (HomeSwipe.classify(event.x - downX, event.y - downY, 48f * d)) {
                    HomeSwipe.Direction.UP -> {
                        swipeHandled = true
                        onSwipeUp()
                        return true
                    }
                    HomeSwipe.Direction.DOWN -> {
                        swipeHandled = true
                        onSwipeDown()
                        return true
                    }
                    HomeSwipe.Direction.NONE -> Unit
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swipeHandled = false
        }
        return false
    }

    fun bind(layout: SlotLayout, apps: Map<String, AppEntry>) {
        model = layout; frame = null
        grid.removeAllViews()
        dock.removeAllViews()
        for (slot in 0 until SlotLayout.SIZE) {
            val docked = slot >= SlotLayout.GRID
            val card = layout.widget(slot)
            val view: View = if (card != null) cardView(slot, card) else {
                val names = layout.apps(slot)
                val found = names.mapNotNull { apps[it] }
                if (found.isEmpty()) continue
                val folder = names.size > 1
                val label = if (docked) null else if (folder) "Folder" else found[0].label
                appItem(context, if (folder) folderIcon(found) else found[0].icon, label, iconPx).apply {
                    gravity = Gravity.CENTER
                    setOnClickListener { if (folder) onFolder(slot) else onLaunch(found[0].component) }
                }
            }
            if (card != null) attachCardTouch(view, slot)
            else view.setOnLongClickListener { it.startDragAndDrop(null, View.DragShadowBuilder(it), slot, 0) }
            view.tag = slot
            if (docked) dock.addView(view, Grid.Cell(slot - SlotLayout.GRID, 0, 1, 1))
            else grid.addView(view, Grid.Cell(slot % 4, slot / 4, card?.w ?: 1, card?.h ?: 1))
        }
    }

    private fun attachCardTouch(view: View, slot: Int) {
        var downX = 0f
        var downY = 0f
        var longPressed = false
        var dragging = false
        val slopSq = touchSlop * touchSlop
        view.setOnLongClickListener {
            longPressed = true
            view.parent?.requestDisallowInterceptTouchEvent(true)
            showFrame(slot)
            true
        }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    longPressed = false
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> if (longPressed && !dragging) {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (dx * dx + dy * dy > slopSq) {
                        dragging = true
                        clearFrame()
                        v.startDragAndDrop(null, View.DragShadowBuilder(v), slot, 0)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressed = false
                    dragging = false
                }
            }
            false
        }
    }

    private fun cardView(slot: Int, card: Card): View {
        val content = widgetContent(context, card)
        content.background = glass?.let {
            GlassDrawable(content, it, Glass.SCALE, 24 * d, 0x18FFFFFF, true,
                sheenTop = 0x20FFFFFF, sheenBottom = 0x05FFFFFF,
                rimStart = 0x55FFFFFF, rimMid = 0x08FFFFFF, rimEnd = 0x25FFFFFF)
        } ?: context.getDrawable(R.drawable.bg_glass_card)
        val frame = FrameLayout(context)
        val pad = (6 * d).toInt()
        frame.setPadding(pad, pad, pad, pad)
        frame.addView(content)
        frame.setOnClickListener { onWidgetTap(slot) }
        return frame
    }

    private fun folderIcon(apps: List<AppEntry>): Bitmap {
        val size = iconPx.toFloat()
        val out = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val shape = squirclePath(size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = 0x2EFFFFFF
        canvas.drawPath(shape, paint)
        paint.shader = LinearGradient(
            0f, 0f, 0f, size, 0x26FFFFFF, 0x05FFFFFF, Shader.TileMode.CLAMP
        )
        canvas.drawPath(shape, paint)
        paint.shader = null
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * d
            shader = LinearGradient(
                0f, 0f, size, size,
                intArrayOf(0x55FFFFFF, 0x08FFFFFF, 0x25FFFFFF),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(shape, rim)
        paint.color = Color.WHITE
        val pad = (iconPx * 0.16f).roundToInt()
        val gap = (iconPx * 0.08f).roundToInt()
        val mini = (iconPx - pad * 2 - gap) / 2
        apps.take(4).forEachIndexed { i, app ->
            val x = pad + (i % 2) * (mini + gap)
            val y = pad + (i / 2) * (mini + gap)
            canvas.drawBitmap(app.icon, null, Rect(x, y, x + mini, y + mini), paint)
        }
        return out
    }
}
