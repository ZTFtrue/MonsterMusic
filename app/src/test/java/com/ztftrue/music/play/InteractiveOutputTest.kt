package com.ztftrue.music.play

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class InteractiveOutputTest {
    private fun config(
        rate: Int = 48000,
        encoding: Int = AudioFormat.ENCODING_PCM_FLOAT,
        channels: Int = AudioFormat.CHANNEL_OUT_STEREO,
        tunneling: Boolean = false,
        offload: Boolean = false
    ) = AudioSink.AudioTrackConfig(encoding, rate, channels, tunneling, offload, 384000)

    @Test fun restrictFastOutputToProcessedStereoPcm() {
        assertTrue(interactivePcm(config(), false))
        assertTrue(interactivePcm(config(44100, AudioFormat.ENCODING_PCM_16BIT), false))
        assertFalse(interactivePcm(config(), true))
        assertFalse(interactivePcm(config(96000), false))
        assertFalse(interactivePcm(config(channels = AudioFormat.CHANNEL_OUT_5POINT1), false))
        assertFalse(interactivePcm(config(encoding = AudioFormat.ENCODING_AC3), false))
        assertFalse(interactivePcm(config(tunneling = true), false))
        assertFalse(interactivePcm(config(offload = true), false))
    }

    @Test fun preserveExternalRouting() {
        assertFalse(requiresStandardOutput(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertFalse(requiresStandardOutput(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertTrue(requiresStandardOutput(AudioDeviceInfo.TYPE_USB_DEVICE))
        assertTrue(requiresStandardOutput(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertTrue(requiresStandardOutput(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertTrue(requiresStandardOutput(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertTrue(requiresStandardOutput(AudioDeviceInfo.TYPE_HDMI))
    }
}
