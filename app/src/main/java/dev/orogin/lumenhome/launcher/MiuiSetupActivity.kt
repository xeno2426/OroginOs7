package dev.orogin.lumenhome.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.orogin.lumenhome.R

class MiuiSetupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun note(message: String) {
            page.addView(TextView(this).apply {
                text = message
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(0, pad, 0, pad / 2)
            })
        }
        fun action(label: String, vararg intents: Intent) {
            page.addView(Button(this).apply {
                text = label
                setOnClickListener { openFirst(intents) }
            })
        }
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        note("Autostart: turn it on for Lumen Home. The app can't read this setting, so check it yourself.")
        action("Open Autostart", Intent().setComponent(ComponentName(
            "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")), details)
        note("Battery saver: choose No restrictions.")
        action("Open battery saver", Intent().setComponent(ComponentName(
            "com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
            .putExtra("package_name", packageName)
            .putExtra("package_label", getString(R.string.app_name)), details)
        note("Gesture navigation works with Lumen Home on the tested Redmi 9i.")
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(page)
        })
    }

    private fun openFirst(intents: Array<out Intent>) {
        for (intent in intents) if (runCatching { startActivity(intent) }.isSuccess) return
        Toast.makeText(this, "Can't open this setting", Toast.LENGTH_SHORT).show()
    }
}
