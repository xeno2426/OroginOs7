package dev.orogin.lumenhome.core.diag

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.orogin.lumenhome.BuildConfig
import dev.orogin.lumenhome.LumenApp
import dev.orogin.lumenhome.R
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import dev.orogin.lumenhome.core.ui.InsetsHelper
import dev.orogin.lumenhome.core.ui.Tokens

class CrashLogActivity : Activity() {

    private lateinit var logStore: CrashLogStore
    private lateinit var listContainer: LinearLayout
    private lateinit var detailText: TextView
    private lateinit var emptyText: TextView
    private lateinit var guardStatusText: TextView
    private lateinit var shareButton: Button
    private lateinit var copyButton: Button

    private var entries: List<CrashLogStore.Entry> = emptyList()
    private var selectedEntry: CrashLogStore.Entry? = null
    private var selectedContent: String = ""
    private var activeGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_crash_log)

        val app = application as LumenApp
        logStore = app.crashLogStore

        val root = findViewById<View>(R.id.crash_root)
        val pad = Tokens.dpPx(this, 16f)
        InsetsHelper.applyCutoutPadding(root, pad, pad, pad, pad)

        listContainer = findViewById(R.id.crash_list_container)
        detailText = findViewById(R.id.crash_detail_text)
        emptyText = findViewById(R.id.crash_empty_text)
        guardStatusText = findViewById(R.id.crash_guard_status)
        shareButton = findViewById(R.id.btn_share_crash)
        copyButton = findViewById(R.id.btn_copy_crash)

        findViewById<Button>(R.id.btn_crash_back).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_clear_crashes).setOnClickListener { clearLogs() }
        findViewById<Button>(R.id.btn_reset_guard).setOnClickListener {
            app.prefsStore.writeCrashTimestampsCsvSync("")
            refreshGuardStatus()
            Toast.makeText(this, R.string.crash_guard_reset_toast, Toast.LENGTH_SHORT).show()
        }
        shareButton.setOnClickListener { shareSelected() }
        copyButton.setOnClickListener { copySelected() }

        refreshGuardStatus()
        loadLogs()
    }

    override fun onDestroy() {
        activeGeneration++
        super.onDestroy()
    }

    private fun refreshGuardStatus() {
        val prefs = (application as LumenApp).prefsStore
        val count = CrashLoopGuard.recentCount(
            prefs.readCrashTimestampsCsv(),
            System.currentTimeMillis()
        )
        guardStatusText.text = getString(R.string.crash_loop_note, count)
    }

    private fun loadLogs() {
        val gen = ++activeGeneration
        AppExecutors.io.execute {
            val loaded = logStore.listLogs()
            val firstEntry = loaded.firstOrNull()
            val firstText = if (firstEntry != null) logStore.readLog(firstEntry.file) else ""
            AppExecutors.runOnMain(Runnable {
                if (isDestroyed || isFinishing || gen != activeGeneration) return@Runnable
                entries = loaded
                selectedEntry = firstEntry
                selectedContent = firstText
                renderList()
                renderDetail()
            })
        }
    }

    private fun selectEntry(entry: CrashLogStore.Entry) {
        val gen = ++activeGeneration
        selectedEntry = entry
        renderList()
        AppExecutors.io.execute {
            val text = logStore.readLog(entry.file)
            AppExecutors.runOnMain(Runnable {
                if (isDestroyed || isFinishing || gen != activeGeneration) return@Runnable
                selectedContent = text
                renderDetail()
            })
        }
    }

    private fun renderList() {
        listContainer.removeAllViews()
        if (entries.isEmpty()) {
            emptyText.visibility = View.VISIBLE
            return
        }
        emptyText.visibility = View.GONE
        val padH = Tokens.dpPx(this, 12f)
        val padV = Tokens.dpPx(this, 10f)
        val marginB = Tokens.dpPx(this, 6f)

        for (entry in entries) {
            val isSelected = selectedEntry?.file?.absolutePath == entry.file.absolutePath
            val row = TextView(this).apply {
                text = entry.fileName
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setPadding(padH, padV, padH, padV)
                setTextColor(getColor(if (isSelected) R.color.accent else R.color.text_primary))
                setBackgroundResource(if (isSelected) R.drawable.bg_button_primary else R.drawable.bg_glass_card)
                minimumHeight = Tokens.dpPx(context, 48f)
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = marginB
                }
                setOnClickListener { selectEntry(entry) }
            }
            listContainer.addView(row)
        }
    }

    private fun renderDetail() {
        val hasSelection = selectedEntry != null
        shareButton.isEnabled = hasSelection
        copyButton.isEnabled = hasSelection
        shareButton.alpha = if (hasSelection) 1f else 0.45f
        copyButton.alpha = if (hasSelection) 1f else 0.45f
        detailText.text = if (hasSelection) selectedContent else ""
    }

    private fun clearLogs() {
        val gen = ++activeGeneration
        AppExecutors.io.execute {
            logStore.clearAll()
            AppExecutors.runOnMain(Runnable {
                if (isDestroyed || isFinishing || gen != activeGeneration) return@Runnable
                entries = emptyList()
                selectedEntry = null
                selectedContent = ""
                renderList()
                renderDetail()
                Toast.makeText(this, R.string.cleared_toast, Toast.LENGTH_SHORT).show()
            })
        }
    }

    private fun copySelected() {
        if (selectedContent.isEmpty()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("Lumen Home Crash Log", selectedContent))
        Toast.makeText(this, R.string.copied_toast, Toast.LENGTH_SHORT).show()
    }

    private fun shareSelected() {
        val entry = selectedEntry ?: return
        val intent = try {
            val uri = FileProvider.getUriForFile(
                this,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                entry.file
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Lumen Home Crash Log - ${entry.fileName}")
                putExtra(Intent.EXTRA_TEXT, selectedContent.take(16_000))
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(entry.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (_: Throwable) {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Lumen Home Crash Log - ${entry.fileName}")
                putExtra(Intent.EXTRA_TEXT, selectedContent.take(16_000))
            }
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share_chooser_title)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_share_target, Toast.LENGTH_SHORT).show()
        }
    }
}
