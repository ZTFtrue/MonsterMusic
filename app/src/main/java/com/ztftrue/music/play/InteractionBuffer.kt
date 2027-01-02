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
        lowLatencyEditor.value = true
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
    private var unavailableOutput = false
    private var failed = false
    private var lastCount = 0
    private var lastSignal = -1000L
    private var protection = 0
    private var recoveries = 0
    private var recoveryHead = 0
    private val recover = Runnable {
        val out = track ?: return@Runnable
        if (out.state != AudioTrack.STATE_INITIALIZED) return@Runnable
        // Count only time actually played. A paused track cannot prove stability.
        if (protection in 1..2 && out.underrunCount == lastCount &&
            (out.playbackHeadPosition - recoveryHead).toLong() >= out.sampleRate * 10L) {
            protection--
            recoveries++
        }
        update()
        scheduleRecovery()
    }

    private fun scheduleRecovery() {
        handler.removeCallbacks(recover)
        val out = track ?: return
        if (failed || protection !in 1..2 || recoveries >= 2 || !editing ||
            out.playState != AudioTrack.PLAYSTATE_PLAYING) return
        recoveryHead = out.playbackHeadPosition
        handler.postDelayed(recover, 15_000L)
    }
    private var reduced = false
    private var lastEdit = -1000L
    private var rapid = false
    private var appliedMs = 0
    private val endDrag = Runnable {
        rapid = false
        update()
    }
    private val settle = Runnable { seeking = false; update() }

    fun attach(output: AudioTrack?, unavailable: Boolean = false) {
        if (Build.VERSION.SDK_INT < 31) return
        unavailableOutput = unavailable
        if (output === track) {
            update()
            return
        }
        scheduled = 0
        track = output
        reduced = false
        appliedMs = 0
        handler.removeCallbacks(recover)
        failed = false
        lastCount = 0
        lastSignal = -1000L
        protection = 0
        recoveries = 0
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
    private var supportsSplit = false

    fun splitSupportChanged(supported: Boolean) {
        if (supportsSplit == supported) return
        supportsSplit = supported
        update()
    }

    private var playbackSpeed = 1f
    private val normalSpeed get() = playbackSpeed == 1f
    val shortBlocks get() = scheduled == UNSPLIT_EDITOR_MS
    @Volatile private var scheduled = 0

    fun speedChanged(speed: Float) {
        playbackSpeed = speed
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
        scheduleRecovery()
    }

    fun seek() {
        handler.removeCallbacks(settle)
        handler.postDelayed(settle, 900)
        if (!seeking) {
            seeking = true
            update()
        }
    }

    private fun recordUnderrun(count: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        // Media3 and AudioTrack can report the same incident independently.
        if (now - lastSignal >= 500L) {
            protection = (protection + (count - lastCount).coerceIn(1, 3)).coerceAtMost(3)
            lastSignal = now
            scheduleRecovery()
        }
        lastCount = count
    }

    fun underrun() {
        val out = track ?: return
        recordUnderrun(out.underrunCount)
        update()
    }

    fun playbackChanged(playing: Boolean) {
        update()
        if (playing) scheduleRecovery() else handler.removeCallbacks(recover)
    }

    fun update() {
        val out = track
        if (out == null || Build.VERSION.SDK_INT < 31 || out.state != AudioTrack.STATE_INITIALIZED) {
            scheduled = 0
            previewStatus.value = if (unavailableOutput) PreviewStatus.EXTERNAL else PreviewStatus.WAITING
            return
        }
        try {
            val device = out.routedDevice
            val count = out.underrunCount
            if (count > lastCount) recordUnderrun(count)
            val status = when {
                failed -> PreviewStatus.REJECTED
                device == null -> PreviewStatus.WAITING
                requiresStandardOutput(device.type) -> PreviewStatus.EXTERNAL
                !editing && !seeking -> PreviewStatus.OFF
                protection > 0 -> PreviewStatus.RECOVERY
                seeking -> PreviewStatus.SEEK
                !normalSpeed -> PreviewStatus.SPEED
                !lowLatencyEditor.value -> PreviewStatus.OFF
                supportsSplit -> PreviewStatus.SPLIT
                else -> PreviewStatus.STANDARD
            }
            val ms = when (status) {
                PreviewStatus.RECOVERY -> if (!normalSpeed || seeking) 0 else recoveryBufferMs(protection)
                PreviewStatus.SEEK -> if (normalSpeed) 400 else 0
                PreviewStatus.SPEED -> speedBufferMs(playbackSpeed, standby)
                PreviewStatus.SPLIT -> SPLIT_OUTPUT_MS
                PreviewStatus.STANDARD -> UNSPLIT_EDITOR_MS
                PreviewStatus.OFF -> when {
                    !editing -> 0
                    standby -> EDITOR_STANDBY_MS
                    rapid -> 100
                    else -> editorMs(out.sampleRate)
                }
                else -> 0
            }
            val current = out.bufferSizeInFrames
            if (!reduced) original = current
            val target = if (ms == 0) original else out.sampleRate * ms / 1000
            if (current != target || ms != appliedMs) scheduled = 0
            val result = applyEditorBuffer(original, current, target, ms > 0,
                { out.setBufferSizeInFrames(it) }, { out.bufferSizeInFrames })
            if (result != BufferResult.APPLIED) {
                failed = true
                scheduled = 0
                appliedMs = 0
                reduced = result == BufferResult.RESTORE_FAILED
                previewStatus.value = if (reduced) PreviewStatus.RESTORE_FAILED else PreviewStatus.REJECTED
                return
            }
            reduced = target < original
            appliedMs = ms
            scheduled = ms
            previewStatus.value = status
        } catch (_: IllegalStateException) {
            attach(null)
        }
    }

    fun close() {
        handler.removeCallbacks(recover)
        previewStatus.value = PreviewStatus.WAITING
        handler.removeCallbacks(settle)
        handler.removeCallbacks(idle)
        handler.removeCallbacks(endDrag)
        scheduled = 0
        track = null
    }
}

internal enum class BufferResult { APPLIED, RESTORED, RESTORE_FAILED }

internal inline fun applyEditorBuffer(
    original: Int, current: Int, target: Int, shortening: Boolean,
    set: (Int) -> Int, read: () -> Int
): BufferResult {
    if (target in 1..original && (!shortening || target < original) &&
        (current == target || (set(target) == target && read() == target))) return BufferResult.APPLIED
    // A rejected request may still have changed the physical queue.
    if (read() != original) set(original)
    return if (read() == original) BufferResult.RESTORED else BufferResult.RESTORE_FAILED
}

private fun editorMs(rate: Int) = if (rate <= 48000) 240 else 400

internal const val EDITOR_STANDBY_MS = 820
internal const val SPLIT_OUTPUT_MS = 90
internal const val UNSPLIT_EDITOR_MS = 96

// Media3 1.11.2 MediaCodecAudioRenderer and DecoderAudioRenderer both
// return half the buffered duration on backpressure. Leave at least 110 ms
// to refill, with a 700 ms upper bound for the editor only.
internal fun editorWriteDelayUs(defaultUs: Long): Long {
    if (defaultUs !in 110_001L..600_000L) return defaultUs
    return minOf(700_000L, defaultUs * 2 - 110_000L)
}

internal enum class PreviewStatus {
    OFF, WAITING, EXTERNAL, RECOVERY, SEEK, SPEED, SPLIT, STANDARD, REJECTED, RESTORE_FAILED
}
internal val previewStatus = MutableStateFlow(PreviewStatus.WAITING)

internal fun recoveryBufferMs(level: Int) = when (level) {
    1 -> 240
    2 -> 400
    else -> 0
}

internal fun speedBufferMs(speed: Float, standby: Boolean): Int =
    if (standby || speed !in 0.1f..2f) 0 else kotlin.math.ceil(200f * speed.coerceAtLeast(1f)).toInt()
