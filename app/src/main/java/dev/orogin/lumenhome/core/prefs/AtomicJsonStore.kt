package dev.orogin.lumenhome.core.prefs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Crash-safe UTF-8 file writer using temp-file + fsync + rename so power loss
 * or abrupt process kills do not leave truncated JSON state behind.
 */
object AtomicJsonStore {

    fun writeUtf8(target: File, content: String) {
        val parent = target.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw IOException("Failed to create directory: ${parent.absolutePath}")
        }
        val tmp = File(parent, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(content.toByteArray(StandardCharsets.UTF_8))
            out.flush()
            try {
                out.fd.sync()
            } catch (_: IOException) {
                // Best effort on filesystems that reject fsync.
            }
        }
        if (!tmp.renameTo(target)) {
            if (target.exists() && !target.delete()) {
                tmp.delete()
                throw IOException("Failed to replace file: ${target.absolutePath}")
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("Failed to move temp file into: ${target.absolutePath}")
            }
        }
    }

    fun readUtf8(target: File): String? {
        if (!target.isFile) return null
        return try {
            target.readText(StandardCharsets.UTF_8)
        } catch (_: IOException) {
            null
        }
    }
}
