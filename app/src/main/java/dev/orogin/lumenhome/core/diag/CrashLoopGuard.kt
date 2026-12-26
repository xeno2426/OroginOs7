package dev.orogin.lumenhome.core.diag

/**
 * Pure-Kotlin sliding-window tracker used to detect repeated startup crashes
 * so Phase 1's CrashLoopRecoveryActivity can offer a safe exit hatch.
 */
object CrashLoopGuard {

    const val DEFAULT_THRESHOLD = 3
    const val DEFAULT_WINDOW_MS = 60_000L
    private const val MAX_STORED_ENTRIES = 10

    fun recordCrash(existingCsv: String, nowMs: Long, windowMs: Long = DEFAULT_WINDOW_MS): String {
        val recent = parseAndPrune(existingCsv, nowMs, windowMs).toMutableList()
        recent.add(nowMs)
        val trimmed = if (recent.size > MAX_STORED_ENTRIES) {
            recent.subList(recent.size - MAX_STORED_ENTRIES, recent.size)
        } else {
            recent
        }
        return trimmed.joinToString(",")
    }

    fun recentCount(existingCsv: String, nowMs: Long, windowMs: Long = DEFAULT_WINDOW_MS): Int =
        parseAndPrune(existingCsv, nowMs, windowMs).size

    fun shouldEnterRecovery(
        existingCsv: String,
        nowMs: Long,
        threshold: Int = DEFAULT_THRESHOLD,
        windowMs: Long = DEFAULT_WINDOW_MS
    ): Boolean = recentCount(existingCsv, nowMs, windowMs) >= threshold

    internal fun parseAndPrune(
        existingCsv: String,
        nowMs: Long,
        windowMs: Long = DEFAULT_WINDOW_MS
    ): List<Long> {
        if (existingCsv.isBlank()) return emptyList()
        val cutoff = nowMs - windowMs
        return existingCsv
            .split(',')
            .mapNotNull { token -> token.trim().toLongOrNull() }
            .filter { ts -> ts in cutoff..nowMs }
            .sorted()
    }
}
