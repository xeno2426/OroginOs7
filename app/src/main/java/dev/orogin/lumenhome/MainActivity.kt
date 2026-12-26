package dev.orogin.lumenhome

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import dev.orogin.lumenhome.core.diag.CrashLogActivity
import dev.orogin.lumenhome.core.diag.CrashLoopGuard
import dev.orogin.lumenhome.core.diag.PerfOverlayHost
import dev.orogin.lumenhome.core.miui.MiuiDetector
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.core.ui.Tokens

class MainActivity : Activity() {

    private lateinit var perfOverlayHost: PerfOverlayHost
    private lateinit var openLogsButton: Button
    private lateinit var guardSummaryText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.main_root)
        val pad = Tokens.dpPx(this, 16f)
        InsetsHelper.applyCutoutPadding(root, pad, pad, pad, pad)

        val app = application as LumenApp
        perfOverlayHost = PerfOverlayHost(this)

        findViewById<TextView>(R.id.header_version).text =
            "v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})"

        populateDeviceInfo()
        populateRoadmapCards()

        val overlaySwitch = findViewById<Switch>(R.id.switch_perf_overlay)
        overlaySwitch.isChecked = app.prefsStore.perfOverlayEnabled
        overlaySwitch.setOnCheckedChangeListener { _, isChecked ->
            app.prefsStore.perfOverlayEnabled = isChecked
            perfOverlayHost.syncWithPreference(resumed = true)
        }

        openLogsButton = findViewById(R.id.btn_open_crash_logs)
        openLogsButton.setOnClickListener {
            startActivity(Intent(this, CrashLogActivity::class.java))
        }

        guardSummaryText = findViewById(R.id.main_guard_summary)

        findViewById<Button>(R.id.btn_test_crash).setOnClickListener {
            confirmTestCrash()
        }
    }

    override fun onResume() {
        super.onResume()
        perfOverlayHost.syncWithPreference(resumed = true)
        refreshDiagSummary()
    }

    override fun onPause() {
        perfOverlayHost.onPause()
        super.onPause()
    }

    private fun refreshDiagSummary() {
        val app = application as LumenApp
        val recentCrashes = CrashLoopGuard.recentCount(
            app.prefsStore.readCrashTimestampsCsv(),
            System.currentTimeMillis()
        )
        guardSummaryText.text = getString(R.string.crash_loop_note, recentCrashes)

        AppExecutors.io.execute {
            val count = app.crashLogStore.countLogs()
            AppExecutors.runOnMain(Runnable {
                if (!isDestroyed && !isFinishing) {
                    openLogsButton.text = getString(R.string.crash_log_count_format, count)
                }
            })
        }
    }

    @Suppress("DEPRECATION")
    private fun populateDeviceInfo() {
        val container = findViewById<LinearLayout>(R.id.device_info_container)
        val dm = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(dm)
        val refreshHz = windowManager.defaultDisplay.refreshRate
        val miui = MiuiDetector.info()

        val rows = arrayOf(
            "Model" to "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Firmware" to miui.displayLabel,
            "Display" to "${dm.widthPixels}x${dm.heightPixels} @ ${refreshHz.toInt()} Hz (${dm.densityDpi} dpi)",
            "ABIs" to Build.SUPPORTED_ABIS.joinToString(", "),
            "Target" to "minSdk 29 · targetSdk 29 (sideload)"
        )

        val gap = Tokens.dpPx(this, 6f)
        for ((label, value) in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap }
            }
            val labelView = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(getColor(R.color.text_muted))
                layoutParams = LinearLayout.LayoutParams(
                    Tokens.dpPx(context, 78f),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val valueView = TextView(this).apply {
                text = value
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setTextColor(getColor(R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }
            row.addView(labelView)
            row.addView(valueView)
            container.addView(row)
        }
    }

    private fun populateRoadmapCards() {
        val container = findViewById<LinearLayout>(R.id.roadmap_container)
        val phases = listOf(
            "Phase 0 · Active" to "Skeleton, fixed debug keystore, crash logs, FPS & memory overlay",
            "Phase 1 · Planned" to "HOME launcher, grid, dock, drawer, search, icon cache, crash recovery, MIUI Autostart/Battery/Gesture setup",
            "Phase 2 · Planned" to "In-app wallpaper picker, single downscale, StackBlur, Liquid Glass crops, folders",
            "Phase 3 · Planned" to "Native clock, battery, Open-Meteo weather (manual city, cached), and media widgets",
            "Phase 4 · Planned" to "Floating pill overlay below status bar, notification/media listener, Overlay/Pop-up/Notification MIUI setup",
            "Phase 5 · Planned" to "Edge-swipe Control Center using public APIs & Settings Panels (optional Shizuku layer)",
            "Phase 6 · Planned" to "Accelerometer parallax WallpaperService on Canvas synced with glass crops",
            "Phase 7 · Planned" to "Optimisation, memory/overdraw audit, animation polish"
        )
        val padH = Tokens.dpPx(this, 14f)
        val padV = Tokens.dpPx(this, 12f)
        val gap = Tokens.dpPx(this, 8f)

        // Repeat summary blocks once so scrolling spans multiple viewports for frame-pacing tests.
        val items = phases + (1..8).map { i ->
            "Frame Pacing Block $i" to "Scroll smoothly with FPS & Memory Overlay enabled to verify <16.6 ms/frame on PowerVR GE8320."
        }
        for ((title, desc) in items) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_glass_card)
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap }
            }
            val titleView = TextView(this).apply {
                text = title
                textSize = 13f
                setTextColor(
                    getColor(
                        if (title.startsWith("Phase 0")) R.color.accent else R.color.text_primary
                    )
                )
            }
            val descView = TextView(this).apply {
                text = desc
                textSize = 12f
                setTextColor(getColor(R.color.text_secondary))
                setPadding(0, Tokens.dpPx(context, 3f), 0, 0)
            }
            card.addView(titleView)
            card.addView(descView)
            container.addView(card)
        }
    }

    private fun confirmTestCrash() {
        AlertDialog.Builder(this)
            .setTitle(R.string.test_crash_confirm_title)
            .setMessage(R.string.test_crash_confirm_msg)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.test_crash_confirm_ok) { _, _ ->
                throw RuntimeException("Intentional Phase 0 diagnostic test crash")
            }
            .show()
    }
}
