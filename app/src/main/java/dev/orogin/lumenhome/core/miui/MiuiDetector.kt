package dev.orogin.lumenhome.core.miui

import android.annotation.SuppressLint
import android.os.Build

/**
 * Best-effort MIUI detection without hidden-API failures.
 */
object MiuiDetector {

    data class Info(
        val isMiui: Boolean,
        val versionName: String,
        val incremental: String,
        val displayLabel: String
    )

    @Volatile
    private var cached: Info? = null

    fun info(): Info {
        cached?.let { return it }
        val versionName = readSystemProperty("ro.miui.ui.version.name")
        val incremental = readSystemProperty("ro.build.version.incremental")
        val resolved = buildInfo(versionName, incremental, Build.MANUFACTURER.orEmpty())
        cached = resolved
        return resolved
    }

    internal fun buildInfo(versionName: String, incremental: String, manufacturer: String): Info {
        val trimmedVersion = versionName.trim()
        val trimmedInc = incremental.trim()
        val looksXiaomi = manufacturer.equals("Xiaomi", ignoreCase = true) ||
            manufacturer.equals("Redmi", ignoreCase = true) ||
            manufacturer.equals("POCO", ignoreCase = true)
        val isMiui = trimmedVersion.isNotEmpty()
        val label = when {
            isMiui && trimmedInc.isNotEmpty() -> "MIUI ${prettyVersion(trimmedVersion)} ($trimmedInc)"
            isMiui -> "MIUI ${prettyVersion(trimmedVersion)}"
            looksXiaomi -> "Xiaomi/Redmi (MIUI property unavailable)"
            else -> "Non-MIUI"
        }
        return Info(
            isMiui = isMiui,
            versionName = trimmedVersion,
            incremental = trimmedInc,
            displayLabel = label
        )
    }

    private fun prettyVersion(raw: String): String {
        val digits = raw.removePrefix("V").removePrefix("v")
        return when {
            digits == "125" -> "12.5"
            digits.length == 2 -> digits
            digits.length == 3 && digits.endsWith("0") -> digits.substring(0, 2)
            else -> raw
        }
    }

    @SuppressLint("PrivateApi")
    private fun readSystemProperty(key: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val getter = clazz.getMethod("get", String::class.java, String::class.java)
            (getter.invoke(null, key, "") as? String).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }
}
