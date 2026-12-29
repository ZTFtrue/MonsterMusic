package com.ztftrue.music.play

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink

/** Keep Media3's session, format and attributes. Only change local PCM scheduling. */
@UnstableApi
internal class InteractiveOutput(private val manager: AudioManager) {
    private var conservative = false

    private var pending: AudioTrack? = null
    private var originalFrames = 0
    private val handler by lazy { Looper.myLooper()?.let { Handler(it) } }
    private val restore = Runnable {
        val track = pending ?: return@Runnable
        pending = null
        try {
            if (track.state == AudioTrack.STATE_INITIALIZED) track.setBufferSizeInFrames(originalFrames)
        } catch (_: IllegalStateException) {
            // The output may already be released after a route change.
        }
    }

    private fun cancelRestore() {
        if (pending != null) handler?.removeCallbacks(restore)
        pending = null
    }

    fun checkUnderruns(track: AudioTrack?) {
        if (track == null || conservative) return
        try {
            if (track.state == AudioTrack.STATE_INITIALIZED && track.underrunCount > 0) conservative = true
        } catch (_: IllegalStateException) {
            // Media3 releases the previous output asynchronously.
        }
    }

    private fun eligible(config: AudioSink.AudioTrackConfig, direct: Boolean): Boolean {
        if (conservative || !interactivePcm(config, direct)) return false
        return try {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { requiresStandardOutput(it.type) }
        } catch (_: RuntimeException) {
            false
        }
    }

    fun configure(track: AudioTrack, config: AudioSink.AudioTrackConfig, direct: Boolean) {
        cancelRestore()
        if (!eligible(config, direct)) return
        // Retain the allocated capacity so the system can grow the effective
        // queue on a route change. Avoid decoding several discarded seconds.
        val rate = track.sampleRate
        try {
            // Limit speculative DSP work during a burst of seeks. Once playback
            // settles, restore the route's own queue depth on the playback thread.
            originalFrames = track.bufferSizeInFrames
            val frames = track.setBufferSizeInFrames(minOf(rate, originalFrames))
            if (frames in 1 until originalFrames) {
                pending = track
                if (handler?.postDelayed(restore, 3500L) != true) restore.run()
            }
            if (frames <= 0) conservative = true
            else if (Build.VERSION.SDK_INT >= 31) {
                track.setStartThresholdInFrames(minOf(frames, rate / 5))
            }
        } catch (_: RuntimeException) {
            conservative = true
        }
    }
}

@UnstableApi
internal fun interactivePcm(config: AudioSink.AudioTrackConfig, direct: Boolean) =
    !direct && !config.offload && !config.tunneling &&
        config.channelConfig == AudioFormat.CHANNEL_OUT_STEREO &&
        (config.encoding == AudioFormat.ENCODING_PCM_FLOAT || config.encoding == AudioFormat.ENCODING_PCM_16BIT) &&
        config.sampleRate in 44100..48000

internal fun requiresStandardOutput(type: Int): Boolean = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC,
    AudioDeviceInfo.TYPE_HDMI_EARC, AudioDeviceInfo.TYPE_BLE_BROADCAST -> true
    else -> false
}
