package dev.orogin.lumenhome.island

import android.graphics.Bitmap
import java.lang.ref.WeakReference

/**
 * Lightweight in-process bridge telling the Island overlay whether HomeActivity is
 * in the foreground and sharing Home's already-cached blurred wallpaper bitmap.
 * Never triggers blurring or decoding, and holds only a WeakReference to the bitmap.
 */
object IslandBackdrop {
    @Volatile
    var isHomeForeground: Boolean = false
        private set

    @Volatile
    private var blurRef: WeakReference<Bitmap>? = null

    private var listener: (() -> Unit)? = null

    fun setHomeForeground(foreground: Boolean) {
        if (isHomeForeground == foreground) return
        isHomeForeground = foreground
        listener?.invoke()
    }

    fun updateBlur(bitmap: Bitmap?) {
        val current = blurRef?.get()
        if (current === bitmap) return
        blurRef = bitmap?.let { WeakReference(it) }
        listener?.invoke()
    }

    fun getBlur(): Bitmap? {
        val bmp = blurRef?.get() ?: return null
        return if (bmp.isRecycled) null else bmp
    }

    fun setListener(callback: (() -> Unit)?) {
        listener = callback
    }
}
