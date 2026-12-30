package com.ztftrue.music.play

/** READY alone does not prove that the audio clock started advancing. */
internal class StallRetry {
    private var lastRetryMs: Long? = null

    fun reset() { lastRetryMs = null }

    fun allow(positionMs: Long): Boolean {
        val previous = lastRetryMs
        if (previous != null && positionMs - previous < 15_000L) return false
        lastRetryMs = positionMs
        return true
    }
}

// Sample only during uninterrupted playback. Any movement starts a new interval.
internal class ResumeClock(private var position: Long) {
    private var unchanged = 0

    fun frozen(now: Long): Boolean {
        unchanged = if (now == position && now >= 0) unchanged + 1 else 0
        position = now
        return unchanged >= 2
    }
}

// Keep the last synchronized frame/time pair when Media3 extrapolates past a stall.
// A track replacement, counter reset or unsupported clock invalidates the pair.
internal class OutputClock {
    companion object {
        fun matchesSpeed(requested: Float, actual: Float) =
            requested > 0f && kotlin.math.abs(requested - actual) < 0.001f
    }

    private var generation = -1L
    private var sampleRate = 0
    private var owner: Any? = null
    private var anchorMs = 0L
    private var anchorFrame = 0L
    private var lastFrame = 0L
    private var stationary = 0

    private var refresh = false

    fun refreshIfMoving() { refresh = true }

    fun sample(track: Any?, frame: Long, rate: Int, positionMs: Long, route: Long = 0): Long? {
        val align = refresh && frame > lastFrame
        refresh = false
        if (track == null || frame <= 0 || rate <= 0 || positionMs < 0) {
            owner = null
            return null
        }
        if (owner !== track || route != generation || rate != sampleRate ||
            frame < lastFrame || positionMs < anchorMs) {
            generation = route
            sampleRate = rate
            owner = track
            anchorMs = positionMs
            anchorFrame = frame
            stationary = 0
            lastFrame = frame
            return null
        }
        val expected = anchorMs + (frame - anchorFrame) * 1000L / rate
        stationary = if (frame == lastFrame) stationary + 1 else 0
        lastFrame = frame
        if (stationary == 0 && (align || positionMs - expected in 1L..100L)) {
            anchorMs = positionMs
            anchorFrame = frame
        }
        return if (stationary >= 3) minOf(expected, positionMs) else null
    }
}
