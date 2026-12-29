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

    private fun widgetMenu(slot: Int) {
        val type = slots.widget(slot)?.type ?: return
        val options = when (type) {
            "weather" -> arrayOf("Remove", "Set city")
            "photo" -> arrayOf("Remove", "Change photo")
            else -> arrayOf("Remove")
        }
        AlertDialog.Builder(this).setItems(options) { _, i ->
            when {
                i == 0 -> removeItem(slot)
                type == "weather" -> askCity()
                else -> pickPhoto(slot)
            }
        }.show()
    }

    private fun removeItem(slot: Int) {
        val removed = slots.remove(slot)
        save()
        if (removed?.type == "photo") removed.id?.let(::deletePhoto)
    }

    private fun deletePhoto(id: String) {
        val context = applicationContext
        AppExecutors.io.execute {
            runCatching { photoFile(context, id).delete() }
        }
    }

    private fun pickPhoto(slot: Int) {
        val card = slots.widget(slot) ?: return
        val id = card.id ?: run {
            val fresh = slots.assignPhotoId(slot) ?: return
            layoutPrefs.edit().putString("slots", slots.encode()).commit()
            val legacy = java.io.File(filesDir, "photo.jpg")
            if (legacy.exists()) {
                val context = applicationContext
                AppExecutors.io.execute {
                    runCatching { copyFileAtomic(legacy, photoFile(context, fresh)) }
                }
            }
            fresh
        }
        layoutPrefs.edit().putString("pending_photo_id", id).commit()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        if (runCatching { startActivityForResult(intent, 2) }.isFailure) {
            layoutPrefs.edit().remove("pending_photo_id").apply()
            note("Can't open image picker")
        }
    }

    private fun copyFileAtomic(src: java.io.File, dst: java.io.File) {
        val tmp = java.io.File(dst.parentFile, "${dst.name}.tmp")
        src.inputStream().use { input -> tmp.outputStream().use { output -> input.copyTo(output) } }
        if (!tmp.renameTo(dst)) {
            dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.delete()
                throw java.io.IOException("Rename failed for ${dst.name}")
            }
        }
    }

    private fun migratePhotoCards() {
        val legacySlots = slots.legacyPhotoSlots()
        if (legacySlots.isEmpty()) return
        val assigned = legacySlots.map { it to SlotLayout.generateId() }
        val context = applicationContext
        AppExecutors.io.execute {
            val legacyFile = java.io.File(context.filesDir, "photo.jpg")
            val copied = mutableListOf<Pair<Int, String>>()
            var allOk = true
            for ((slot, id) in assigned) {
                val ok = !legacyFile.exists() || runCatching {
                    copyFileAtomic(legacyFile, photoFile(context, id))
                }.isSuccess
                if (ok) copied.add(slot to id) else allOk = false
            }
            AppExecutors.runOnMain {
                if (isDestroyed || copied.isEmpty()) return@runOnMain
                var changed = false
                for ((slot, id) in copied) {
                    val current = slots.widget(slot)
                    if (current?.type == "photo" && current.id == null) {
                        slots.assignPhotoId(slot, id)
                        changed = true
                    }
                }
                if (changed) {
                    layoutPrefs.edit().putString("slots", slots.encode()).commit()
                    board?.bind(slots, appsByKey)
                }
                if (allOk && slots.legacyPhotoSlots().isEmpty() && legacyFile.exists()) {
                    AppExecutors.io.execute { runCatching { legacyFile.delete() } }
                }
            }
        }
    }

    private fun savePhotoFrom(uri: android.net.Uri, id: String) {
        val context = applicationContext
        AppExecutors.io.execute {
            val target = photoFile(context, id)
            val tmp = java.io.File(target.parentFile, "${target.name}.tmp")
            val ok = runCatching {
                val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
                val photo = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val s = minOf(1f, 720f / maxOf(info.size.width, info.size.height))
                    decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSize(
                        (info.size.width * s).toInt().coerceAtLeast(1),
                        (info.size.height * s).toInt().coerceAtLeast(1))
                }
                tmp.outputStream().use {
                    photo.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
                }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) throw java.io.IOException("Rename failed")
                }
            }.onFailure { tmp.delete() }.isSuccess
            AppExecutors.runOnMain {
                if (!ok) {
                    note("Can't use that image")
                } else if (!slots.hasPhotoId(id)) {
                    deletePhoto(id)
                } else if (!isDestroyed) {
                    board?.bind(slots, appsByKey)
                }
            }
        }
    }

    private fun note(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun askCity() {
        val field = android.widget.EditText(this)
        field.hint = "City name"
        field.setSingleLine()
        AlertDialog.Builder(this).setTitle("Weather city").setMessage("Data: Open-Meteo.com").setView(field)
            .setPositiveButton("Save") { _, _ ->
                val name = field.text.toString().trim()
                val context = applicationContext
                kotlin.concurrent.thread {
                    val ok = runCatching { Weather.setCity(context, name) }.getOrDefault(false)
                    runOnUiThread { if (ok) board?.bind(slots, appsByKey) else note("City not found or offline") }
                }
            }.show()
    }

    private fun dragFromDrawer(view: View, app: AppEntry) {
        val shadow = View.DragShadowBuilder(view)
        closeDrawer()
        board?.startDragAndDrop(null, shadow, app.component.flattenToString(), 0)
    }

    private fun dragWidgetFromDrawer(view: View, type: String) {
        val shadow = View.DragShadowBuilder(view)
        folder?.close()
        board?.clearFrame()
        drawer?.animate()?.cancel()
        drawer?.visibility = View.GONE
        board?.startDragAndDrop(null, shadow, Card(type, 2, 1), 0)
        drawer?.reset()
    }
    private var folder: FolderView? = null

    private fun openFolder(slot: Int) {
        folder?.open(slot, slots.apps(slot).mapNotNull { appsByKey[it] })
    }

    private fun screenSize() = android.graphics.Point().also { windowManager.defaultDisplay.getRealSize(it) }

    private fun applyGlass() {
        window.statusBarColor = Color.TRANSPARENT
        val size = screenSize()
        val context = applicationContext
        val d = resources.displayMetrics.density
        AppExecutors.io.execute {
            val (sharp, blur) = Glass.load(context, size.x, size.y)
            AppExecutors.runOnMain {
                if (!isDestroyed) {
                    board?.glass = blur; board?.bind(slots, appsByKey)
                    drawer?.glass = blur
                    dev.orogin.lumenhome.island.IslandBackdrop.updateBlur(blur)
                    window.setBackgroundDrawable(GlassDrawable(window.decorView, sharp, 1f, 0f, 0x22000000, false))
                    board?.dock?.let {
                        it.background = GlassDrawable(it, blur, Glass.SCALE, 28 * d, 0x1FFFFFFF, true,
                            sheenTop = 0x1AFFFFFF, sheenBottom = 0x05FFFFFF,
                            rimStart = 0x73FFFFFF, rimMid = 0x24FFFFFF, rimEnd = 0x40FFFFFF,
                            borderWidthDp = 1.4f)
                    }
                    drawer?.let { it.background = GlassDrawable(it, blur, Glass.SCALE, 0f, 0x99000000.toInt(), false) }
                    drawer?.search?.let {
                        it.background = GlassDrawable(it, blur, Glass.SCALE, 20 * d, 0x1FFFFFFF, true,
                            sheenTop = 0x1AFFFFFF, sheenBottom = 0x05FFFFFF,
                            rimStart = 0x66FFFFFF, rimMid = 0x20FFFFFF, rimEnd = 0x38FFFFFF,
                            borderWidthDp = 1.3f)
                    }
                    folder?.panel?.let {
                        it.background = GlassDrawable(it, blur, Glass.SCALE, 26 * d, 0x1FFFFFFF, true,
                            sheenTop = 0x1CFFFFFF, sheenBottom = 0x05FFFFFF,
                            rimStart = 0x55FFFFFF, rimMid = 0x08FFFFFF, rimEnd = 0x25FFFFFF)
                    }
                }
            }
        }
    }

    private fun pickWallpaper() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        runCatching { startActivityForResult(intent, 1) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2) {
            val id = layoutPrefs.getString("pending_photo_id", null)
            layoutPrefs.edit().remove("pending_photo_id").apply()
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null && id != null && slots.hasPhotoId(id)) {
                savePhotoFrom(uri, id)
            }
            return
        }
        val uri = data?.data ?: return
        if (requestCode != 1 || resultCode != RESULT_OK) return
        val size = screenSize()
        val context = applicationContext
        AppExecutors.io.execute {
            val ok = runCatching { Glass.save(context, uri, size.x, size.y) }.isSuccess
            AppExecutors.runOnMain {
                if (ok) applyGlass() else Toast.makeText(this, "Can't use that image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private var drawer: DrawerView? = null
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

    private var inRecovery = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = (application as LumenApp).prefsStore
        if (CrashLoopGuard.shouldEnterRecovery(prefs.readCrashTimestampsCsv(), System.currentTimeMillis())) {
            inRecovery = true
            runCatching {
                dev.orogin.lumenhome.island.IslandPrefs.setEnabled(this, false)
                dev.orogin.lumenhome.island.IslandOverlayService.stop(this)
                dev.orogin.lumenhome.controlcenter.ControlCenterPrefs.setEnabled(this, false)
                dev.orogin.lumenhome.controlcenter.ControlCenterService.stop(this)
            }
            showRecovery()
        } else {
            inRecovery = false
            showHome()
            runCatching {
                dev.orogin.lumenhome.island.IslandOverlayService.syncState(this)
                dev.orogin.lumenhome.controlcenter.ControlCenterService.syncState(this)
            }
        }
    }

    private fun showHome() {
        val d = resources.displayMetrics.density
        val home = HomeBoard(
            this, iconPx, ::launchApp,
            { from, to -> slots.move(from, to); save() },
            { slot -> removeItem(slot) },
            { slot -> openFolder(slot) }
        )
        var emptyDownX = 0f
        var emptyDownY = 0f
        var emptySwipeHandled = false
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                emptyDownX = e.x
                emptyDownY = e.y
                emptySwipeHandled = false
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (emptySwipeHandled || kotlin.math.abs(velocityY) <= kotlin.math.abs(velocityX)) return true
                if (velocityY < -800f) {
                    emptySwipeHandled = true
                    openDrawer()
                } else if (velocityY > 800f) {
                    emptySwipeHandled = true
                    openControlCenter()
                }
                return true
            }
            override fun onLongPress(e: MotionEvent) {
                if (!emptySwipeHandled) showMenu()
            }
        })
        home.setOnTouchListener { _, event ->
            val handledByDetector = gestures.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (!emptySwipeHandled) {
                    when (HomeSwipe.classify(event.x - emptyDownX, event.y - emptyDownY, 48f * d)) {
                        HomeSwipe.Direction.UP -> {
                            emptySwipeHandled = true
                            openDrawer()
                            return@setOnTouchListener true
                        }
                        HomeSwipe.Direction.DOWN -> {
                            emptySwipeHandled = true
                            openControlCenter()
                            return@setOnTouchListener true
                        }
                        HomeSwipe.Direction.NONE -> Unit
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> emptySwipeHandled = false
            }
            handledByDetector
        }
        home.onSwipeUp = { openDrawer() }
        home.onSwipeDown = { openControlCenter() }
        home.onWidgetTap = { widgetMenu(it) }
        home.onResize = { from, to, w, h -> slots.setBounds(from, to, w, h); save() }
        home.onDropApp = { app, slot -> slots.place(app, slot); save() }
        home.onDropWidget = { type, slot -> if (slots.placeWidget(type, slot)) save() else note("No space there") }
        val adapterForList = AppAdapter(iconPx, { launchApp(it.component) }, { view, app -> dragFromDrawer(view, app) })
        val list = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@HomeActivity, 4)
            adapter = adapterForList
            setHasFixedSize(true)
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            visibility = View.GONE
        }
        board = home
        appAdapter = adapterForList
        val panel = DrawerView(this, list, adapterForList, { launchApp(it.component) }, ::dragWidgetFromDrawer); drawer = panel
        val folderView = FolderView(this, iconPx, ::launchApp) { slot, app -> slots.takeOut(slot, app); save() }; folder = folderView
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(home)
            addView(panel); addView(folderView)
        })
        perf = PerfOverlayHost(this)
        applyGlass()
        migratePhotoCards()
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
                    drawer?.apps = apps
                    board?.bind(slots, appsByKey)
                }
            }
        }
    }

    private fun save() {
        layoutPrefs.edit().putString("slots", slots.encode()).apply()
        board?.bind(slots, appsByKey)
    }


    private fun openDrawer() {
        val list = drawer ?: return
        if (list.visibility == View.VISIBLE) return
        list.scrollToPosition(0)
        list.alpha = 0f
        list.visibility = View.VISIBLE
        list.animate().alpha(1f).translationY(0f).setDuration(180).start()
    }

    private fun openControlCenter() {
        if (!dev.orogin.lumenhome.controlcenter.ControlCenterPrefs.isEnabled(this)) {
            Toast.makeText(this, "Turn on Control Center in MIUI setup", Toast.LENGTH_SHORT).show()
            return
        }
        if (!dev.orogin.lumenhome.controlcenter.ControlCenterPrefs.hasOverlayPermission(this)) {
            Toast.makeText(this, "Grant overlay access in MIUI setup", Toast.LENGTH_SHORT).show()
            return
        }
        dev.orogin.lumenhome.controlcenter.ControlCenterService.openPanel(this)
    }

    private fun closeDrawer() {
        drawer?.reset()
        folder?.close()
        board?.clearFrame()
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
            .setItems(arrayOf("Diagnostics", "Change default launcher", "MIUI setup", "Change wallpaper")) { _, which ->
                when (which) { 0 -> startActivity(Intent(this, MainActivity::class.java)); 1 -> openHomeSettings(); 2 -> startActivity(Intent(this, MiuiSetupActivity::class.java)); else -> pickWallpaper() }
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
        if (!inRecovery) {
            dev.orogin.lumenhome.island.IslandBackdrop.setHomeForeground(true)
            runCatching {
                dev.orogin.lumenhome.island.IslandOverlayService.syncState(this)
                dev.orogin.lumenhome.controlcenter.ControlCenterService.syncState(this)
            }
        }
    }

    override fun onPause() {
        dev.orogin.lumenhome.island.IslandBackdrop.setHomeForeground(false)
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
