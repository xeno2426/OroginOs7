package dev.orogin.lumenhome.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.drawable.toBitmap
import androidx.recyclerview.widget.RecyclerView

class AppEntry(val label: String, val component: ComponentName, val icon: Bitmap)

/** Call off the main thread. */
fun loadApps(context: Context, iconPx: Int): List<AppEntry> {
    val pm = context.packageManager
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(query, 0).map {
        AppEntry(
            it.loadLabel(pm).toString(),
            ComponentName(it.activityInfo.packageName, it.activityInfo.name),
            it.loadIcon(pm).toBitmap(iconPx, iconPx)
        )
    }.sortedBy { it.label.lowercase() }
}

class AppAdapter(private val iconPx: Int, private val onClick: (AppEntry) -> Unit, private val onLongClick: (AppEntry) -> Unit) :
    RecyclerView.Adapter<AppAdapter.Holder>() {

    var apps: List<AppEntry> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    class Holder(root: View, val icon: ImageView, val label: TextView) : RecyclerView.ViewHolder(root)

    override fun getItemCount() = apps.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val pad = (10 * parent.resources.displayMetrics.density).toInt()
        val icon = ImageView(parent.context)
        val label = TextView(parent.context).apply {
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        val root = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, pad, 0, pad)
            layoutParams = RecyclerView.LayoutParams(-1, -2)
            addView(icon, LinearLayout.LayoutParams(iconPx, iconPx))
            addView(label, LinearLayout.LayoutParams(-1, -2))
        }
        val holder = Holder(root, icon, label)
        root.setOnClickListener {
            val i = holder.bindingAdapterPosition
            if (i != RecyclerView.NO_POSITION) onClick(apps[i])
        }
        root.setOnLongClickListener {
            val i = holder.bindingAdapterPosition
            if (i != RecyclerView.NO_POSITION) onLongClick(apps[i])
            true
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.icon.setImageBitmap(apps[position].icon)
        holder.label.text = apps[position].label
    }
}
