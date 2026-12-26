package dev.orogin.lumenhome.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.orogin.lumenhome.LumenApp
import dev.orogin.lumenhome.MainActivity
import dev.orogin.lumenhome.R
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import dev.orogin.lumenhome.core.diag.CrashLogActivity
import dev.orogin.lumenhome.core.diag.CrashLoopGuard
import dev.orogin.lumenhome.core.diag.PerfOverlayHost

class HomeActivity : Activity() {
    private var board: HomeBoard? = null
    private var drawer: RecyclerView? = null
    private var appAdapter: AppAdapter? = null
    private var perf: PerfOverlayHost? = null
    private var launcherApps: LauncherApps? = null
    private var generation = 0
    private var appsByKey: Map<String, AppEntry> = emptyMap()
    private val iconPx by lazy { (52 * resources.displayMetrics.density).toInt() }
    private val layoutPrefs by lazy { getSharedPreferences("lumen_layout", MODE_PRIVATE) }
    private val slots by lazy { SlotLayout(layoutPrefs.getString("slots", "").orEmpty()) }

    private val packageCallback = object : LauncherApps.Callback() {
        override fun onPackageAdded(p: String, u: UserHandle) = reload()
        override fun onPackageRemoved(p: String, u: UserHandle) {
            slots.removePackage(p)
            save()
            reload()
        }
        override fun onPackageChanged(p: String, u: UserHandle) = reload()
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = reload()
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = reload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = (application as LumenApp).prefsStore
        if (CrashLoopGuard.shouldEnterRecovery(prefs.readCrashTimestampsCsv(), System.currentTimeMillis())) {
            showRecovery()
        } else {
            showHome()
        }
    }

    private fun showHome() {
        val d = resources.displayMetrics.density
        val home = HomeBoard(
            this, iconPx, ::launchApp,
            { from, to -> slots.move(from, to); save() },
            { slot -> slots.remove(slot); save() }
        )
        val button = Button(this).apply {
            text = "Apps"
            setOnClickListener { openDrawer() }
        }
        home.addView(button, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (velocityY < -800f) openDrawer()
                return true
            }
            override fun onLongPress(e: MotionEvent) = showMenu()
        })
        home.setOnTouchListener { _, event -> gestures.onTouchEvent(event) }
        val adapterForList = AppAdapter(iconPx, { launchApp(it.component) }, { addToHome(it) })
        val list = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@HomeActivity, 4)
            adapter = adapterForList
            setHasFixedSize(true)
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            setBackgroundColor(getColor(R.color.bg_canvas))
            visibility = View.GONE
        }
        board = home
        appAdapter = adapterForList
        drawer = list
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(home)
            addView(list)
        })
        perf = PerfOverlayHost(this)
        launcherApps = getSystemService(LauncherApps::class.java).also { it.registerCallback(packageCallback) }
        reload()
    }

    private fun reload() {
        val current = ++generation
        val context = applicationContext
        AppExecutors.io.execute {
            val apps = loadApps(context, iconPx)
            AppExecutors.runOnMain {
                if (current == generation && !isDestroyed) {
                    appsByKey = apps.associateBy { it.component.flattenToString() }
                    appAdapter?.apps = apps
                    board?.bind(slots, appsByKey)
                }
            }
        }
    }

    private fun save() {
        layoutPrefs.edit().putString("slots", slots.encode()).apply()
        board?.bind(slots, appsByKey)
    }

    private fun addToHome(app: AppEntry) {
        val added = slots.add(app.component.flattenToString())
        if (added) {
            save()
            closeDrawer()
        }
        val message = if (added) "Added to home" else "Already on home, or home is full"
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun openDrawer() {
        val list = drawer ?: return
        if (list.visibility == View.VISIBLE) return
        list.scrollToPosition(0)
        list.alpha = 0f
        list.translationY = 80 * resources.displayMetrics.density
        list.visibility = View.VISIBLE
        list.animate().alpha(1f).translationY(0f).setDuration(180).start()
    }

    private fun closeDrawer() {
        drawer?.animate()?.cancel()
        drawer?.visibility = View.GONE
    }

    private fun launchApp(component: ComponentName) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { startActivity(intent) }
            .onFailure { Toast.makeText(this, "Can't open app", Toast.LENGTH_SHORT).show() }
    }

    private fun showMenu() {
        AlertDialog.Builder(this)
            .setItems(arrayOf("Diagnostics", "Change default launcher")) { _, which ->
                if (which == 0) startActivity(Intent(this, MainActivity::class.java)) else openHomeSettings()
            }
            .show()
    }

    private fun openHomeSettings() {
        val actions = arrayOf(
            Settings.ACTION_HOME_SETTINGS,
            Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
            Settings.ACTION_SETTINGS
        )
        for (action in actions) {
            if (runCatching { startActivity(Intent(action)) }.isSuccess) return
        }
    }

    private fun showRecovery() {
        val prefs = (application as LumenApp).prefsStore
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            fitsSystemWindows = true
        }
        layout.addView(TextView(this).apply {
            text = "Lumen Home crashed repeatedly"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        })
        fun addButton(label: String, action: () -> Unit) {
            layout.addView(Button(this).apply {
                text = label
                setOnClickListener { action() }
            })
        }
        addButton("Change default launcher") { openHomeSettings() }
        addButton("View crash logs") { startActivity(Intent(this, CrashLogActivity::class.java)) }
        addButton("Try again") {
            prefs.writeCrashTimestampsCsvSync("")
            recreate()
        }
        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        perf?.syncWithPreference(true)
    }

    override fun onPause() {
        perf?.onPause()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        closeDrawer()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeDrawer()
    }

    override fun onDestroy() {
        launcherApps?.unregisterCallback(packageCallback)
        super.onDestroy()
    }
}
