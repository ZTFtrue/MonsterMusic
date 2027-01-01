package com.ztftrue.music.play

import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.MutableStateFlow

internal val activeEditors = MutableStateFlow(0)
internal val lowLatencyEditor = MutableStateFlow(false)
internal val editorActivity = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

internal fun notifyAudioEdit() {
    if (activeEditors.value > 0) editorActivity.tryEmit(Unit)
}

// Observe down before the slider crosses touch slop, without consuming the gesture.
internal fun Modifier.prepareAudioEdit() = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        notifyAudioEdit()
    }
}

@androidx.media3.common.util.UnstableApi
@Composable
internal fun MonitorAudioEdits() {
    LifecycleResumeEffect(Unit) {
        activeEditors.value++
        onPauseOrDispose {
            activeEditors.value--
            if (activeEditors.value == 0) lowLatencyEditor.value = false
            com.ztftrue.music.effects.Studio.flushEdits()
        }
    }
}

// Main thread only. Shrink future writes without flushing already rendered audio.
internal class InteractionBuffer {
    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var original = 0
    private var editing = false
    private var seeking = false
    private var blocked = false
    private var reduced = false
    private var lastEdit = -1000L
    private var rapid = false
    private var appliedMs = 0
    private val endDrag = Runnable {
        rapid = false
        update()
    }
    private val settle = Runnable { seeking = false; update() }

    fun attach(output: AudioTrack?) {
        if (Build.VERSION.SDK_INT < 31 || output === track) return
        scheduled = 0
        track = output
        reduced = false
        appliedMs = 0
        blocked = false
        original = 0
        update()
    }

    // Standby belongs only to a resumed editor. Leaving the page restores
    // the original device queue immediately, even if the timer has fired.
    private val idle = Runnable {
        standby = true
        update()
    }
    private var standby = false
    val splitEnabled get() = scheduled == SPLIT_OUTPUT_MS
    private var normalSpeed = true
    @Volatile private var scheduled = 0

    fun speedChanged(speed: Float) {
        normalSpeed = speed == 1f
        update()
    }

    // Read on the playback thread. No polling or extra audio thread.
    fun nextWriteUs(defaultUs: Long): Long =
        if (scheduled == EDITOR_STANDBY_MS) editorWriteDelayUs(defaultUs) else defaultUs

    fun parameterChanged() {
        val now = android.os.SystemClock.uptimeMillis()
        val dragging = now - lastEdit <= 120L
        lastEdit = now
        edit(true)
        if (dragging) {
            handler.removeCallbacks(endDrag)
            handler.postDelayed(endDrag, 350L)
            if (!rapid) {
                rapid = true
                update()
            }
        }
    }

    fun edit(active: Boolean) {
        val wasIdle = standby
        if (!active || !lowLatencyEditor.value) scheduled = 0
        standby = false
        if (!active) {
            handler.removeCallbacks(endDrag)
            lastEdit = -1000L
            rapid = false
        }
        handler.removeCallbacks(idle)
        if (active) handler.postDelayed(idle, 4000L)
        if (!wasIdle && editing == active) return
        editing = active
        update()
    }

    fun seek() {
        handler.removeCallbacks(settle)
        handler.postDelayed(settle, 900)
        if (!seeking) {
            seeking = true
            update()
        }
    }

    fun underrun() {
        blocked = true
        update()
    }

    fun update() {
        scheduled = 0
        val out = track ?: return
        if (Build.VERSION.SDK_INT < 31) return
        try {
            if (out.state != AudioTrack.STATE_INITIALIZED) return
            val device = out.routedDevice
            if (device == null && (editing || seeking) && !blocked) return
            if (out.underrunCount > 0) blocked = true
            val shorten = !blocked && (editing || seeking) &&
                device != null && !requiresStandardOutput(device.type)
            val ms = when {
                !shorten -> 0
                seeking -> 400
                lowLatencyEditor.value && normalSpeed -> SPLIT_OUTPUT_MS
                standby -> if (normalSpeed) EDITOR_STANDBY_MS else 0
                rapid -> 100
                out.sampleRate <= 48000 -> 240
                else -> 400
            }
            scheduled = if (ms == appliedMs && ms > 0 &&
                out.bufferSizeInFrames == out.sampleRate * ms / 1000) ms else 0
            if (ms == appliedMs) return
            if (!reduced) original = out.bufferSizeInFrames
            val target = if (ms != 0) minOf(original, out.sampleRate * ms / 1000) else original
            val actual = out.setBufferSizeInFrames(target)
            if (actual > 0) {
                reduced = actual < original
                appliedMs = if (reduced) ms else 0
                scheduled = if (reduced && actual == target) ms else 0
                if (ms != 0 && !reduced) blocked = true
            } else {
                blocked = true
            }
        } catch (_: IllegalStateException) {
            // A replaced track can be released asynchronously.
            scheduled = 0
            track = null
        }
    }

    fun close() {
        handler.removeCallbacks(settle)
        handler.removeCallbacks(idle)
        handler.removeCallbacks(endDrag)
        scheduled = 0
        track = null
    }
}

internal const val EDITOR_STANDBY_MS = 820
internal const val SPLIT_OUTPUT_MS = 90

// Media3 1.11.2 MediaCodecAudioRenderer and DecoderAudioRenderer both
// return half the buffered duration on backpressure. Leave at least 110 ms
// to refill, with a 700 ms upper bound for the editor only.
internal fun editorWriteDelayUs(defaultUs: Long): Long {
    if (defaultUs !in 110_001L..600_000L) return defaultUs
    return minOf(700_000L, defaultUs * 2 - 110_000L)
}
