package com.ztftrue.music.play

import android.media.AudioTrack
import android.media.VolumeShaper
import android.os.Looper
import android.os.SystemClock

/**
 * Runs on the Media3 playback thread. A renderer stop precedes most seeks,
 * so an EOS fade in the PCM processor cannot reach the samples already queued.
 * The shaper multiplies the track gain without changing player or system volume.
 */
internal class OutputTransition {
    private var owner: AudioTrack? = null
    private var shape: VolumeShaper? = null
    private var faded = false

    fun beforeStop(track: AudioTrack?, direct: Boolean, refill: (() -> Boolean)? = null) {
        if (owner !== track) clear()
        if (direct || track == null || faded || Looper.myLooper() == Looper.getMainLooper()) return
        var feeding = false
        try {
            if (track.state != AudioTrack.STATE_INITIALIZED ||
                track.playState != AudioTrack.PLAYSTATE_PLAYING ||
                track.playbackHeadPosition == 0) return
            val curve = shape ?: track.createVolumeShaper(configuration).also {
                owner = track
                shape = it
            }
            // A short editor queue can drain before the hardware envelope ends.
            // Feed only on pause, never while flushing or replacing a track.
            var hasReserve = true
            if (refill != null) {
                feeding = true
                hasReserve = refill()
                feeding = false
            }
            curve.apply(VolumeShaper.Operation.PLAY)
            faded = true
            // A paused or disconnected mixer may stop advancing the envelope.
            // Deep-buffer routes may need several 40 ms mixer periods. Only
            // wait on a stop, never in the PCM processing loop.
            val start = SystemClock.elapsedRealtime()
            val head = track.playbackHeadPosition
            var lastHead = head
            SystemClock.sleep(FADE_MS)
            while (curve.volume > .001f) {
                // A suspended route cannot advance a shaper. Do not keep the
                // playback thread blocked or resume with a stale gain envelope.
                if (SystemClock.elapsedRealtime() - start >= 80L &&
                    track.playbackHeadPosition == head) {
                    clear()
                    return
                }
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) break
                if (refill != null && hasReserve) {
                    val current = track.playbackHeadPosition
                    if (current != lastHead) {
                        lastHead = current
                        feeding = true
                        hasReserve = refill()
                        feeding = false
                    }
                }
                // Once decoded PCM runs out, leave one mixer period in the
                // short queue instead of waiting for a stale volume report.
                val budget = if (hasReserve) MAX_WAIT_MS else SPLIT_OUTPUT_MS - 42L
                val remaining = budget - (SystemClock.elapsedRealtime() - start)
                if (remaining <= 0) break
                SystemClock.sleep(minOf(remaining, 8L))
            }
        } catch (error: RuntimeException) {
            if (feeding) throw error
            // Some routes do not implement shapers or are already released.
            clear()
        }
    }

    fun beforePlay(track: AudioTrack?) {
        if (owner !== track) clear()
        if (!faded) return
        try {
            shape?.apply(VolumeShaper.Operation.REVERSE)
            faded = false
        } catch (_: RuntimeException) {
            clear()
        }
    }

    fun clear() {
        val previous = shape
        shape = null
        owner = null
        faded = false
        try {
            previous?.close()
        } catch (_: RuntimeException) {
            // AudioTrack may have been released asynchronously by Media3.
        }
    }

    private companion object {
        const val FADE_MS = 16L
        const val MAX_WAIT_MS = 144L
        val configuration: VolumeShaper.Configuration by lazy {
            VolumeShaper.Configuration.Builder()
                .setDuration(FADE_MS)
                .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_CUBIC_MONOTONIC)
                .setCurve(floatArrayOf(0f, .5f, 1f), floatArrayOf(1f, .5f, 0f))
                .build()
        }
    }
}
