package dev.orogin.lumenhome.core.diag

/**
 * Rolling frame-interval statistics. Pure Kotlin so it can be unit tested.
 *
 * All timestamps come from the Choreographer (System.nanoTime timebase). Never
 * mix them with SystemClock.elapsedRealtimeNanos, which also counts deep sleep.
 * [onFrame] allocates nothing.
 */
class FrameStats(private val capacity: Int = 60, private val windowNs: Long = 500_000_000L) {

    var fps = 0
        private set
    var avgTenths = 0
        private set
    var maxTenths = 0
        private set
    var sampleCount = 0
        private set

    private val samples = IntArray(capacity)
    private var cursor = 0
    private var lastFrameNs = 0L
    private var windowStartNs = 0L
    private var frames = 0
    private var sumTenths = 0
    private var peakTenths = 0

    /** Call when monitoring restarts so a paused gap is not counted as a frame. */
    fun restart() {
        lastFrameNs = 0L
        windowStartNs = 0L
        frames = 0
        sumTenths = 0
        peakTenths = 0
    }

    /** Sample [index] in tenths of a millisecond, oldest first. */
    fun sample(index: Int): Int = samples[(cursor - sampleCount + index + capacity) % capacity]

    fun onFrame(frameTimeNs: Long) {
        if (lastFrameNs == 0L) {
            lastFrameNs = frameTimeNs
            windowStartNs = frameTimeNs
            return
        }
        val deltaNs = frameTimeNs - lastFrameNs
        lastFrameNs = frameTimeNs
        if (deltaNs in 1L..2_000_000_000L) {
            val tenths = ((deltaNs + 50_000L) / 100_000L).toInt()
            samples[cursor] = tenths
            cursor = (cursor + 1) % capacity
            if (sampleCount < capacity) sampleCount++
            frames++
            sumTenths += tenths
            if (tenths > peakTenths) peakTenths = tenths
        }
        val elapsedNs = frameTimeNs - windowStartNs
        if (elapsedNs >= windowNs && frames > 0) {
            fps = ((frames * 1_000_000_000L + elapsedNs / 2L) / elapsedNs).toInt()
            avgTenths = sumTenths / frames
            maxTenths = peakTenths
            windowStartNs = frameTimeNs
            frames = 0
            sumTenths = 0
            peakTenths = 0
        }
    }
}
