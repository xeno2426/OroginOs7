package dev.orogin.lumenhome.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import dev.orogin.lumenhome.R

private class PreviewBox(context: Context) : FrameLayout(context) {
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true
}

class DrawerView(
    context: Context,
    private val list: RecyclerView,
    private val adapter: AppAdapter,
    private val onLaunch: (AppEntry) -> Unit,
    private val onWidgetDrag: (View, String) -> Unit
) : LinearLayout(context) {

    val search = EditText(context)

    private val d = resources.displayMetrics.density
    private val widgetItems = listOf("clock" to "Clock", "battery" to "Battery", "weather" to "Weather", "photo" to "Photo")
    private val appsLabel = TextView(context)
    private val widgetsLabel = TextView(context)
    private val appsBar = View(context)
    private val widgetsBar = View(context)
    private val widgetGrid = GridLayout(context).apply { columnCount = 2 }
    private val widgetGallery = ScrollView(context).apply {
        val pad = (10 * d).toInt()
        visibility = View.GONE
        setPadding(pad, 0, pad, (16 * d).toInt())
        clipToPadding = false
        addView(widgetGrid, FrameLayout.LayoutParams(-1, -2))
    }
    private var widgetsTab = false

    var glass: Bitmap? = null
        set(value) {
            field = value
            if (widgetsTab) refreshWidgets(search.text.toString())
        }

    var apps: List<AppEntry> = emptyList()
        set(value) {
            field = value
            if (!widgetsTab) refresh()
        }

    init {
        val pad = (14 * d).toInt()
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(context.getColor(R.color.bg_canvas))
        isFocusableInTouchMode = true // keeps the keyboard closed until the field is tapped
        isClickable = true // prevents touches/scrolls from leaking to home below
        visibility = View.GONE

        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((18 * d).toInt(), (10 * d).toInt(), (18 * d).toInt(), (4 * d).toInt())
        }
        tabs.addView(tabView(appsLabel, appsBar, "Apps") { switchTab(false) })
        tabs.addView(tabView(widgetsLabel, widgetsBar, "Widgets") { switchTab(true) }.apply {
            (layoutParams as MarginLayoutParams).marginStart = (22 * d).toInt()
        })
        addView(tabs, LayoutParams(-1, -2))

        search.hint = "Search apps"
        search.setSingleLine()
        search.setTextColor(Color.WHITE)
        search.setHintTextColor(0x8CFFFFFF.toInt())
        search.setBackgroundResource(R.drawable.bg_glass_card)
        search.setPadding(pad, pad, pad, pad)
        search.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        search.setOnEditorActionListener { _, _, _ ->
            if (widgetsTab) hideKeyboard() else adapter.apps.firstOrNull()?.let(onLaunch)
            true
        }
        addView(search, LayoutParams(-1, -2).apply { setMargins(pad, pad / 2, pad, pad / 2) })
        list.visibility = View.VISIBLE
        addView(list, LayoutParams(-1, 0, 1f))
        addView(widgetGallery, LayoutParams(-1, 0, 1f))
        updateTabStyle()
    }

    private fun tabView(label: TextView, bar: View, title: String, onClick: () -> Unit): LinearLayout {
        label.text = title
        label.textSize = 20f
        label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        bar.setBackgroundColor(Color.WHITE)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(-2, -2)
            setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
            addView(label, LayoutParams(-2, -2))
            addView(bar, LayoutParams(-1, (2.5f * d).toInt()).apply { topMargin = (4 * d).toInt() })
            setOnClickListener { onClick() }
        }
    }

    private fun switchTab(showWidgets: Boolean) {
        if (widgetsTab == showWidgets) return
        widgetsTab = showWidgets
        updateTabStyle()
        if (showWidgets) {
            list.visibility = View.GONE
            widgetGallery.visibility = View.VISIBLE
            widgetGallery.scrollTo(0, 0)
            search.hint = "Search widgets"
        } else {
            widgetGrid.removeAllViews()
            widgetGallery.visibility = View.GONE
            list.visibility = View.VISIBLE
            search.hint = "Search apps"
        }
        refresh()
    }

    private fun updateTabStyle() {
        appsLabel.setTextColor(if (!widgetsTab) Color.WHITE else 0x8CFFFFFF.toInt())
        widgetsLabel.setTextColor(if (widgetsTab) Color.WHITE else 0x8CFFFFFF.toInt())
        appsBar.visibility = if (!widgetsTab) View.VISIBLE else View.INVISIBLE
        widgetsBar.visibility = if (widgetsTab) View.VISIBLE else View.INVISIBLE
    }

    private fun refresh() {
        val query = search.text.toString()
        if (widgetsTab) {
            refreshWidgets(query)
        } else {
            adapter.apps = apps.filter { matchRank(it.label, query) >= 0 }
                .sortedBy { matchRank(it.label, query) }
            list.scrollToPosition(0)
        }
    }

    private fun refreshWidgets(query: String) {
        widgetGrid.removeAllViews()
        val matched = widgetItems.filter { matchRank(it.second, query) >= 0 }
            .sortedBy { matchRank(it.second, query) }
        val gap = (6 * d).toInt()
        for ((type, title) in matched) {
            val content = widgetContent(context, Card(type, 2, 1)).apply {
                isClickable = false
                isLongClickable = false
                background = glass?.let {
                    GlassDrawable(this, it, Glass.SCALE, 24 * d, 0x18FFFFFF, true,
                        sheenTop = 0x20FFFFFF, sheenBottom = 0x05FFFFFF,
                        rimStart = 0x55FFFFFF, rimMid = 0x08FFFFFF, rimEnd = 0x25FFFFFF)
                } ?: context.getDrawable(R.drawable.bg_glass_card)
            }
            val preview = PreviewBox(context).apply {
                isLongClickable = true
                addView(content, FrameLayout.LayoutParams(-1, -1))
                setOnLongClickListener {
                    onWidgetDrag(it, type)
                    true
                }
            }
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(preview, LayoutParams(-1, (104 * d).toInt()))
                addView(TextView(context).apply {
                    text = title
                    textSize = 12f
                    maxLines = 1
                    gravity = Gravity.CENTER
                    setTextColor(0xE6FFFFFF.toInt())
                    setPadding(0, (6 * d).toInt(), 0, 0)
                }, LayoutParams(-1, -2))
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                setMargins(gap, gap, gap, (12 * d).toInt())
            }
            widgetGrid.addView(tile, params)
        }
        if (matched.size % 2 == 1) {
            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply { width = 0 }
            widgetGrid.addView(Space(context), params)
        }
    }

    private fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }

    fun scrollToPosition(position: Int) = list.scrollToPosition(position)

    fun reset() {
        widgetsTab = false
        updateTabStyle()
        widgetGrid.removeAllViews()
        widgetGallery.visibility = View.GONE
        list.visibility = View.VISIBLE
        search.hint = "Search apps"
        search.setText("")
        search.clearFocus()
        hideKeyboard()
    }
}
