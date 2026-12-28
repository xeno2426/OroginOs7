package dev.orogin.lumenhome.island

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import dev.orogin.lumenhome.core.concurrent.AppExecutors
import kotlin.math.max
import kotlin.math.roundToInt

/** Tracks active media sessions via MediaSessionManager without reading notification content. */
class MediaTracker(
    private val context: Context,
    private val onChanged: (MediaState?) -> Unit,
    private val onReason: (String) -> Unit = {},
    private val onArtChanged: (MediaArt?) -> Unit = {}
) : MediaStateProvider {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val listenerComponent = ComponentName(appContext, IslandNotificationListener::class.java)
    private var manager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private var started = false
    private var rescanning = false
    private var pendingStopReason: String? = null

    @Volatile
    private var cachedArt: MediaArt? = null
    private var artGeneration = 0
    private var artInFlightKey: String? = null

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
        override fun onMetadataChanged(metadata: MediaMetadata?) = refreshFromActive(metadataUpdated = true)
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

    fun skipToPrevious() {
        runCatching { activeController?.transportControls?.skipToPrevious() }
    }

    fun skipToNext() {
        runCatching { activeController?.transportControls?.skipToNext() }
    }

    fun togglePlayPause() {
        runCatching {
            val controller = activeController ?: return
            val playing = IslandMath.isPlayingPlaybackState(controller.playbackState?.state)
            if (playing) {
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
        }
    }

    fun currentArtFor(trackKey: String): MediaArt? =
        cachedArt?.takeIf { it.trackKey == trackKey }

    override fun stop() {
        started = false
        cancelGrace()
        detachController()
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        manager = null
        clearArtCache()
    }

    private fun clearArtCache() {
        // Drop references only; never call recycle() on bitmaps a view may still be drawing.
        artGeneration++
        artInFlightKey = null
        cachedArt = null
        onArtChanged(null)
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

    private fun refreshFromActive(metadataUpdated: Boolean = false) {
        val controller = activeController
        if (controller == null) {
            handleInactive("controller_null")
            return
        }
        val playback = runCatching { controller.playbackState }.getOrNull()
        val state = playback?.state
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
        val rawArtist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val artist = rawArtist?.trim().orEmpty()
        val durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        val sessionActivity = runCatching { controller.sessionActivity }.getOrNull()
        val trackKey = "$pkg|$title"
        val next = MediaState(
            packageName = pkg,
            title = title,
            isPlaying = IslandMath.isPlayingPlaybackState(state),
            trackKey = trackKey,
            sessionActivity = sessionActivity,
            artist = artist,
            durationMs = durationMs,
            positionMs = playback?.position?.coerceAtLeast(0L) ?: 0L,
            positionUpdateTimeMs = playback?.lastPositionUpdateTime ?: 0L,
            playbackSpeed = playback?.playbackSpeed ?: 0f
        )
        publish(next, null)
        ensureArtLoaded(controller, trackKey, force = metadataUpdated && cachedArt?.bitmap == null)
    }

    private fun ensureArtLoaded(controller: MediaController, trackKey: String, force: Boolean) {
        val existing = cachedArt
        if (!force && existing?.trackKey == trackKey) return
        if (artInFlightKey == trackKey && !force) return

        if (existing != null && existing.trackKey != trackKey) {
            cachedArt = null
            onArtChanged(MediaArt(trackKey, null, IslandMath.DEFAULT_GLOW_COLOR))
        }
        val gen = ++artGeneration
        artInFlightKey = trackKey
        AppExecutors.io.execute {
            val loaded = runCatching { loadArtOffThread(controller, trackKey) }.getOrNull()
                ?: MediaArt(trackKey, null, IslandMath.DEFAULT_GLOW_COLOR)
            AppExecutors.runOnMain {
                if (gen != artGeneration) return@runOnMain
                artInFlightKey = null
                if (!started || current?.trackKey != trackKey) return@runOnMain
                // Drop previous art reference without calling recycle().
                cachedArt = loaded
                onArtChanged(loaded)
            }
        }
    }

    private fun loadArtOffThread(controller: MediaController, trackKey: String): MediaArt {
        val meta = runCatching { controller.metadata }.getOrNull()
            ?: return MediaArt(trackKey, null, IslandMath.DEFAULT_GLOW_COLOR)
        val raw = runCatching {
            meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }.getOrNull() ?: decodeArtUri(meta)
            ?: return MediaArt(trackKey, null, IslandMath.DEFAULT_GLOW_COLOR)

        val scaled = downscale(raw, ART_MAX_PX)
        val glow = sampleGlowColor(scaled)
        return MediaArt(trackKey, scaled, glow)
    }

    private fun decodeArtUri(meta: MediaMetadata): Bitmap? {
        val uriStr = meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            ?: return null
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            val maxDim = max(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > ART_MAX_PX * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun downscale(source: Bitmap, maxPx: Int): Bitmap {
        val maxDim = max(source.width, source.height)
        if (maxDim <= maxPx || source.width <= 0 || source.height <= 0) {
            return if (source.config == Bitmap.Config.HARDWARE) {
                source.copy(Bitmap.Config.ARGB_8888, false) ?: source
            } else {
                source
            }
        }
        val scale = maxPx.toFloat() / maxDim.toFloat()
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        val readable = if (source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: return source
        } else {
            source
        }
        // Never recycle source or intermediate bitmaps that could still be referenced elsewhere.
        return Bitmap.createScaledBitmap(readable, w, h, true)
    }

    private fun sampleGlowColor(bitmap: Bitmap): Int = runCatching {
        val sampleSide = 24
        val tiny = if (bitmap.width > sampleSide || bitmap.height > sampleSide) {
            Bitmap.createScaledBitmap(bitmap, sampleSide, sampleSide, true)
        } else {
            bitmap
        }
        val pixels = IntArray(tiny.width * tiny.height)
        tiny.getPixels(pixels, 0, tiny.width, 0, 0, tiny.width, tiny.height)
        IslandMath.pickGlowColor(pixels)
    }.getOrDefault(IslandMath.DEFAULT_GLOW_COLOR)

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
        if (next == null) {
            if (reason != null) onReason(reason)
            if (current != null || cachedArt != null) clearArtCache()
        }
        if (current == next) return
        current = next
        onChanged(next)
    }

    companion object {
        private const val STOP_GRACE_MS = 1_500L
        private const val ART_MAX_PX = 160
    }
}
