package dev.orogin.lumenhome

import android.app.Application
import android.content.ComponentCallbacks2
import dev.orogin.lumenhome.core.diag.CrashHandler
import dev.orogin.lumenhome.core.diag.CrashLogStore
import dev.orogin.lumenhome.core.prefs.PrefsStore

class LumenApp : Application() {

    lateinit var prefsStore: PrefsStore
        private set

    lateinit var crashLogStore: CrashLogStore
        private set

    override fun onCreate() {
        super.onCreate()
        prefsStore = PrefsStore(this)
        crashLogStore = CrashLogStore(this)
        CrashHandler.install(prefsStore, crashLogStore)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            // Phase 1+ caches (icon LRU, glass blur cache) will hook eviction here.
        }
    }
}
