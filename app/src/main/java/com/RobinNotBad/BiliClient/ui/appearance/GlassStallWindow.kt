package com.RobinNotBad.BiliClient.ui.appearance

/** Require an entire window of *observed*, uninterrupted, interactive main-loop silence.
 * If the whole process/device sleeps, a late sampler cannot turn one observation into an ANR. */
internal class GlassStallWindow {
    private var since: Long? = null
    private var last = 0L

    fun sample(elapsedMs: Long, missingAndInteractive: Boolean): Boolean {
        if (!missingAndInteractive) {
            since = null
            return false
        }
        if (since == null || elapsedMs - last !in 0..MAX_GAP_MS) since = elapsedMs
        last = elapsedMs
        return elapsedMs - since!! >= STALL_MS
    }

    companion object {
        const val POLL_MS = 2_000L
        private const val MAX_GAP_MS = 3_500L
        private const val STALL_MS = 8_000L
    }
}

/**
 * Short-frame sampling for liquid glass: consecutive frames slower than [jankThresholdMs]
 * trip the same fallback as the long-stall probe. Counts only actual rendered frames
 * (FrameMetrics), so it never requests extra vsyncs.
 */
internal class GlassJankWindow(
    private val jankThresholdMs: Long = 32L,
    private val tripFrames: Int = 45
) {
    private var consecutive = 0

    fun sampleFrame(durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        if (durationMs > jankThresholdMs) {
            consecutive++
        } else {
            consecutive = 0
        }
        return consecutive >= tripFrames
    }

    fun reset() {
        consecutive = 0
    }
}
