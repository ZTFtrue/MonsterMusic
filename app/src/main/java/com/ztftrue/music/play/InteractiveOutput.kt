package com.ztftrue.music.play

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink

/** Keep Media3's session, format and attributes. Only change local PCM scheduling. */
@UnstableApi
internal class InteractiveOutput(private val manager: AudioManager) {
    private var conservative = false
    private var fallback: AudioTrack? = null

    fun checkUnderruns(track: AudioTrack?) {
        if (track == null) return
        try {
            if (track.state != AudioTrack.STATE_INITIALIZED) return
            if (track.underrunCount > 0) conservative = true
            else if (track === fallback && track.playbackHeadPosition >= track.sampleRate * 30) {
                // Only re-enable custom sizing on a future track after stable playback.
                conservative = false
                fallback = null
            }
        } catch (_: IllegalStateException) {
            // Media3 releases the previous output asynchronously.
        }
    }

    private fun localRoute(): Boolean {
        return try {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { requiresStandardOutput(it.type) }
        } catch (_: RuntimeException) {
            false
        }
    }

    fun bufferScale(rate: Int, encoding: Int, frameBytes: Int, direct: Boolean): Double {
        if (Build.VERSION.SDK_INT < 31 || conservative || direct ||
            !localStereoFormat(rate, encoding, frameBytes) || !localRoute()) return 1.0
        // Media3's default PCM target is 500 ms. Allow 1.2 s for batched
        // writes while keeping the start threshold independent of capacity.
        return 2.4
    }

    fun configure(track: AudioTrack, config: AudioSink.AudioTrackConfig, direct: Boolean): Boolean {
        fallback = null
        if (Build.VERSION.SDK_INT < 31 || !interactivePcm(config, direct) || !localRoute()) return false
        if (conservative) {
            fallback = track
            return false
        }
        try {
            val threshold = localStartFrames(track.startThresholdInFrames, track.sampleRate)
            if (threshold > 0) track.setStartThresholdInFrames(threshold)
            return true
        } catch (_: RuntimeException) {
            conservative = true
            return false
        }
    }
}

internal fun localStartFrames(deviceFrames: Int, rate: Int): Int =
    minOf(deviceFrames, rate / 10)

@UnstableApi
internal fun interactivePcm(config: AudioSink.AudioTrackConfig, direct: Boolean) =
    !direct && !config.offload && !config.tunneling &&
        config.channelConfig == AudioFormat.CHANNEL_OUT_STEREO &&
        (config.encoding == AudioFormat.ENCODING_PCM_FLOAT || config.encoding == AudioFormat.ENCODING_PCM_16BIT) &&
        config.sampleRate in 44100..96000

internal fun localStereoFormat(rate: Int, encoding: Int, frameBytes: Int): Boolean =
    rate in 44100..96000 &&
        ((encoding == AudioFormat.ENCODING_PCM_FLOAT && frameBytes == 8) ||
            (encoding == AudioFormat.ENCODING_PCM_16BIT && frameBytes == 4))

internal fun requiresStandardOutput(type: Int): Boolean = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC,
    AudioDeviceInfo.TYPE_HDMI_EARC, AudioDeviceInfo.TYPE_BLE_BROADCAST -> true
    else -> false
}
