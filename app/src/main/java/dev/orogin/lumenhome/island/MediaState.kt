package dev.orogin.lumenhome.island

import android.app.PendingIntent
import android.graphics.Bitmap

data class MediaState(
    val packageName: String,
    val title: String,
    val isPlaying: Boolean,
    val trackKey: String,
    val sessionActivity: PendingIntent?,
    val artist: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val positionUpdateTimeMs: Long = 0L,
    val playbackSpeed: Float = 0f
)

data class MediaArt(
    val trackKey: String,
    val bitmap: Bitmap?,
    val glowColor: Int
)

interface MediaStateProvider {
    val current: MediaState?
    fun start()
    fun stop()
}
