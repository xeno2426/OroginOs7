package dev.orogin.lumenhome.launcher

import android.content.*
import android.graphics.Color
import android.os.BatteryManager
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Date
import kotlin.concurrent.thread
import kotlin.math.roundToInt

fun widgetContent(context: Context, card: Card): View = when (card.type) {
    "battery" -> BatteryCard(context)
    "weather" -> WeatherCard(context)
    else -> column(context).apply {
        addView(TextClock(context).also { style(it, if (card.h > 1) 42f else 30f) })
        addView(TextClock(context).also {
            it.format12Hour = "EEE, d MMM"
            it.format24Hour = "EEE, d MMM"
            style(it, 14f)
        })
    }
}

private fun column(context: Context) = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
}

private fun style(view: TextView, size: Float) {
    view.textSize = size
    view.gravity = Gravity.CENTER
    view.setTextColor(Color.WHITE)
    view.setShadowLayer(4f, 0f, 1f, Color.BLACK)
}

class BatteryCard(context: Context) : LinearLayout(context) {
    private val label = TextView(context)
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal)
    private var listening = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val percent = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 /
                intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            label.text = "$percent%" + if (charging) "\nCharging" else "\nBattery"
            bar.progress = percent
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(32, 16, 32, 16)
        style(label, 18f)
        addView(label)
        addView(bar, LayoutParams(-1, -2))
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        else context.unregisterReceiver(receiver)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        listen(visibility == View.VISIBLE)
    }

    override fun onDetachedFromWindow() {
        listen(false)
        super.onDetachedFromWindow()
    }
}

class WeatherCard(context: Context) : LinearLayout(context) {
    private val label = TextView(context)

    init {
        gravity = Gravity.CENTER
        style(label, 16f)
        addView(label)
        label.text = Weather.summary(context)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) return
        val app = context.applicationContext
        thread {
            runCatching { Weather.refresh(app) }
            post { label.text = Weather.summary(app) }
        }
    }
}

/** Data from Open-Meteo.com. Network calls must run off the main thread. */
object Weather {
    private fun prefs(context: Context) = context.getSharedPreferences("lumen_weather", Context.MODE_PRIVATE)

    fun setCity(context: Context, name: String): Boolean {
        val found = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" +
            URLEncoder.encode(name, "UTF-8")).optJSONArray("results")?.getJSONObject(0) ?: return false
        prefs(context).edit().clear()
            .putString("city", found.getString("name"))
            .putString("query", "latitude=${found.getDouble("latitude")}&longitude=${found.getDouble("longitude")}")
            .apply()
        return true
    }

    fun refresh(context: Context) {
        val prefs = prefs(context)
        val query = prefs.getString("query", null) ?: return
        if (System.currentTimeMillis() - prefs.getLong("time", 0L) < 1_800_000L) return
        val now = get("https://api.open-meteo.com/v1/forecast?current=temperature_2m,weather_code&$query")
            .getJSONObject("current")
        val sky = when (now.getInt("weather_code")) {
            0 -> "Clear"
            in 1..3 -> "Cloudy"
            45, 48 -> "Fog"
            in 51..67 -> "Rain"
            in 71..77 -> "Snow"
            in 80..86 -> "Showers"
            else -> "Storm"
        }
        prefs.edit().putString("now", "${now.getDouble("temperature_2m").roundToInt()}° $sky")
            .putLong("time", System.currentTimeMillis()).apply()
    }

    fun summary(context: Context): String {
        val prefs = prefs(context)
        val city = prefs.getString("city", null) ?: return "Tap to set city"
        val time = prefs.getLong("time", 0L)
        val updated = if (time == 0L) "" else "\nat " + DateFormat.getTimeFormat(context).format(Date(time))
        return (prefs.getString("now", null) ?: "No data") + "\n" + city + updated
    }

    private fun get(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        return try {
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}
