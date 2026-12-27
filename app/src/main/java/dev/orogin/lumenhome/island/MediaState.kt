package dev.orogin.lumenhome.island

import android.app.PendingIntent

data class MediaState(
    val packageName: String,
    val title: String,
    val isPlaying: Boolean,
    val trackKey: String,
    val sessionActivity: PendingIntent?
)

interface MediaStateProvider {
    val current: MediaState?
    fun start()
    fun stop()
}
