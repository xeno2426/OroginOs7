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

class WeatherCard(context: Context) : LinearLayout(context) {
    private val label = TextView(context)

    init {
        val pad = (8 * resources.displayMetrics.density).toInt()
        gravity = Gravity.CENTER
        setPadding(pad, pad, pad, pad)
        label.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        label.fontFeatureSettings = "tnum"
        label.setLineSpacing(2 * resources.displayMetrics.density, 1.0f)
        style(label, 14f)
        addView(label)
        label.text = bigTemp(Weather.summary(context))
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) return
        val app = context.applicationContext
        thread {
            runCatching { Weather.refresh(app) }
            post { label.text = bigTemp(Weather.summary(app)) }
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
