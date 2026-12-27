package dev.orogin.lumenhome.island

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper

/** Tracks active media sessions via MediaSessionManager without reading notification content. */
class MediaTracker(
    private val context: Context,
    private val onChanged: (MediaState?) -> Unit,
    private val onReason: (String) -> Unit = {}
) : MediaStateProvider {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val listenerComponent = ComponentName(appContext, IslandNotificationListener::class.java)
    private var manager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private var started = false
    private var rescanning = false
    private var pendingStopReason: String? = null

    override var current: MediaState? = null
        private set

    private val stopGrace = Runnable {
        val reason = pendingStopReason ?: "media_stopped"
        pendingStopReason = null
        if (started) {
            // One last active-session check before hiding in case a session handoff completed.
            if (!tryAttachBestSession()) {
                publish(null, reason)
            }
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        runCatching { selectController(controllers, "sessions_empty") }
            .onFailure {
                cancelGrace()
                publish(null, "media_err:${it.javaClass.simpleName}")
            }
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refreshFromActive()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refreshFromActive()
        override fun onSessionDestroyed() = refreshSessions()
    }

    override fun start() {
        if (started) {
            refreshSessions()
            return
        }
        started = true
        runCatching {
            val msm = appContext.getSystemService(MediaSessionManager::class.java)
            manager = msm
            msm?.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, handler)
            refreshSessions()
        }.onFailure {
            stop()
            publish(null, "media_start_err:${it.javaClass.simpleName}")
        }
    }

    fun refreshSessions() {
        if (!started) return
        runCatching {
            val controllers = manager?.getActiveSessions(listenerComponent)
            selectController(controllers, "sessions_empty")
        }.onFailure {
            cancelGrace()
            detachController()
            publish(null, "media_err:${it.javaClass.simpleName}")
        }
    }

    override fun stop() {
        started = false
        cancelGrace()
        detachController()
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        manager = null
    }

    private fun tryAttachBestSession(): Boolean {
        if (rescanning || !started) return false
        rescanning = true
        return try {
            val controllers = runCatching { manager?.getActiveSessions(listenerComponent) }.getOrNull().orEmpty()
            val chosen = pickBest(controllers)
            if (chosen != null) {
                if (chosen.sessionToken != activeController?.sessionToken) {
                    detachController()
                    activeController = chosen
                    runCatching { chosen.registerCallback(controllerCallback, handler) }
                }
                refreshFromActive()
                current != null
            } else {
                false
            }
        } finally {
            rescanning = false
        }
    }

    private fun selectController(controllers: List<MediaController>?, emptyReason: String) {
        val chosen = pickBest(controllers.orEmpty())
        if (chosen == null) {
            handleInactive(emptyReason)
            return
        }
        cancelGrace()
        if (chosen.sessionToken != activeController?.sessionToken) {
            detachController()
            activeController = chosen
            runCatching { chosen.registerCallback(controllerCallback, handler) }
        }
        refreshFromActive()
    }

    private fun pickBest(list: List<MediaController>): MediaController? =
        list.firstOrNull { IslandMath.isPlayingPlaybackState(runCatching { it.playbackState?.state }.getOrNull()) }
            ?: list.firstOrNull { IslandMath.isActivePlaybackState(runCatching { it.playbackState?.state }.getOrNull()) }

    private fun detachController() {
        activeController?.let { controller ->
            runCatching { controller.unregisterCallback(controllerCallback) }
        }
        activeController = null
    }

    private fun refreshFromActive() {
        val controller = activeController
        if (controller == null) {
            handleInactive("controller_null")
            return
        }
        val state = runCatching { controller.playbackState?.state }.getOrNull()
        if (!IslandMath.isActivePlaybackState(state)) {
            if (!rescanning && tryAttachBestSession()) return
            handleInactive("media_state:${state ?: "null"}")
            return
        }
        val pkg = runCatching { controller.packageName }.getOrNull().orEmpty()
        if (pkg.isEmpty()) {
            handleInactive("pkg_empty")
            return
        }
        cancelGrace()
        val meta = runCatching { controller.metadata }.getOrNull()
        val rawTitle = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val title = rawTitle?.takeIf { it.isNotBlank() } ?: appLabel(pkg)
        val sessionActivity = runCatching { controller.sessionActivity }.getOrNull()
        val next = MediaState(
            packageName = pkg,
            title = title,
            isPlaying = IslandMath.isPlayingPlaybackState(state),
            trackKey = "$pkg|$title",
            sessionActivity = sessionActivity
        )
        publish(next, null)
    }

    private fun handleInactive(reason: String) {
        if (current?.isPlaying == true) {
            if (pendingStopReason == null) {
                pendingStopReason = reason
                handler.postDelayed(stopGrace, STOP_GRACE_MS)
            } else {
                pendingStopReason = reason
            }
            return
        }
        cancelGrace()
        detachController()
        publish(null, reason)
    }

    private fun cancelGrace() {
        pendingStopReason = null
        handler.removeCallbacks(stopGrace)
    }

    private fun appLabel(pkg: String): String = runCatching {
        val pm = appContext.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault("Media")

    private fun publish(next: MediaState?, reason: String?) {
        if (next == null && reason != null) onReason(reason)
        if (current?.packageName == next?.packageName &&
            current?.title == next?.title &&
            current?.isPlaying == next?.isPlaying &&
            current?.trackKey == next?.trackKey &&
            current?.sessionActivity == next?.sessionActivity
        ) return
        current = next
        onChanged(next)
    }

    companion object {
        private const val STOP_GRACE_MS = 1_500L
    }
}
