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
    private val onChanged: (MediaState?) -> Unit
) : MediaStateProvider {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val listenerComponent = ComponentName(appContext, IslandNotificationListener::class.java)
    private var manager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private var started = false

    override var current: MediaState? = null
        private set

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        runCatching { selectController(controllers) }
            .onFailure { publish(null) }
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
            publish(null)
        }
    }

    fun refreshSessions() {
        if (!started) return
        runCatching {
            val controllers = manager?.getActiveSessions(listenerComponent)
            selectController(controllers)
        }.onFailure {
            detachController()
            publish(null)
        }
    }

    override fun stop() {
        started = false
        detachController()
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        manager = null
    }

    private fun selectController(controllers: List<MediaController>?) {
        val list = controllers.orEmpty()
        val chosen = list.firstOrNull { isPlayingState(it.playbackState?.state) }
            ?: list.firstOrNull { isActiveState(it.playbackState?.state) }
        if (chosen?.sessionToken != activeController?.sessionToken) {
            detachController()
            activeController = chosen
            chosen?.let {
                runCatching { it.registerCallback(controllerCallback, handler) }
            }
        }
        refreshFromActive()
    }

    private fun detachController() {
        activeController?.let { controller ->
            runCatching { controller.unregisterCallback(controllerCallback) }
        }
        activeController = null
    }

    private fun refreshFromActive() {
        val controller = activeController
        if (controller == null) {
            publish(null)
            return
        }
        val state = runCatching { controller.playbackState?.state }.getOrNull()
        if (!isActiveState(state)) {
            publish(null)
            return
        }
        val pkg = runCatching { controller.packageName }.getOrNull().orEmpty()
        if (pkg.isEmpty()) {
            publish(null)
            return
        }
        val meta = runCatching { controller.metadata }.getOrNull()
        val rawTitle = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val title = rawTitle?.takeIf { it.isNotBlank() } ?: appLabel(pkg)
        val sessionActivity = runCatching { controller.sessionActivity }.getOrNull()
        val next = MediaState(
            packageName = pkg,
            title = title,
            isPlaying = isPlayingState(state),
            trackKey = "$pkg|$title",
            sessionActivity = sessionActivity
        )
        publish(next)
    }

    private fun appLabel(pkg: String): String = runCatching {
        val pm = appContext.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault("Media")

    private fun publish(next: MediaState?) {
        if (current?.packageName == next?.packageName &&
            current?.title == next?.title &&
            current?.isPlaying == next?.isPlaying &&
            current?.trackKey == next?.trackKey &&
            current?.sessionActivity == next?.sessionActivity
        ) return
        current = next
        onChanged(next)
    }

    private fun isPlayingState(state: Int?): Boolean =
        state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING

    private fun isActiveState(state: Int?): Boolean =
        isPlayingState(state) || state == PlaybackState.STATE_PAUSED || state == PlaybackState.STATE_CONNECTING
}
