package com.ztftrue.music.play

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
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
        assertTrue(interactivePcm(config(96000), false))
        assertFalse(interactivePcm(config(192000), false))
        assertFalse(interactivePcm(config(channels = AudioFormat.CHANNEL_OUT_5POINT1), false))
        assertFalse(interactivePcm(config(encoding = AudioFormat.ENCODING_AC3), false))
        assertFalse(interactivePcm(config(tunneling = true), false))
        assertFalse(interactivePcm(config(offload = true), false))
    }

    @Test fun localQueueOnlyForSupportedStereoFrames() {
        assertTrue(localStereoFormat(96000, AudioFormat.ENCODING_PCM_FLOAT, 8))
        assertTrue(localStereoFormat(44100, AudioFormat.ENCODING_PCM_16BIT, 4))
        assertFalse(localStereoFormat(48000, AudioFormat.ENCODING_PCM_FLOAT, 4))
        assertFalse(localStereoFormat(192000, AudioFormat.ENCODING_PCM_FLOAT, 8))
        assertFalse(localStereoFormat(48000, AudioFormat.ENCODING_PCM_16BIT, 12))
    }

    @Test fun localStartCapsAt100msAndKeepsLowerDeviceThresholds() {
        assertEquals(4410, localStartFrames(52920, 44100))
        assertEquals(9600, localStartFrames(115200, 96000))
        assertEquals(1920, localStartFrames(1920, 48000))
        assertEquals(0, localStartFrames(0, 44100))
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
