package dev.orogin.lumenhome.launcher

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import dev.orogin.lumenhome.R

class DrawerView(
    context: Context,
    private val list: RecyclerView,
    private val adapter: AppAdapter,
    private val onLaunch: (AppEntry) -> Unit
) : LinearLayout(context) {

    private val search = EditText(context)

    var apps: List<AppEntry> = emptyList()
        set(value) {
            field = value
            refresh()
        }

    init {
        val pad = (14 * resources.displayMetrics.density).toInt()
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(context.getColor(R.color.bg_canvas))
        isFocusableInTouchMode = true // keeps the keyboard closed until the field is tapped
        visibility = View.GONE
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
            adapter.apps.firstOrNull()?.let(onLaunch)
            true
        }
        addView(search, LinearLayout.LayoutParams(-1, -2).apply { setMargins(pad, pad / 2, pad, pad / 2) })
        list.visibility = View.VISIBLE
        addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun refresh() {
        val query = search.text.toString()
        adapter.apps = apps.filter { matchRank(it.label, query) >= 0 }
            .sortedBy { matchRank(it.label, query) }
        list.scrollToPosition(0)
    }

    fun scrollToPosition(position: Int) = list.scrollToPosition(position)

    fun reset() {
        search.setText("")
        search.clearFocus()
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }
}
