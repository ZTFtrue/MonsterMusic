package com.ztftrue.music.play

import android.media.AudioDeviceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputRemovalGuardTest {
    @Test fun onlyTheActiveExternalOutputStopsPlaybackOnce() {
        for (type in listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_USB_HEADSET
        )) {
            val guard = OutputRemovalGuard()
            guard.route(42, type, 0)
            assertFalse(guard.removed(41, 500))
            assertTrue(guard.removed(42, 10000))
            assertFalse(guard.removed(42, 10001))
        }
    }

    @Test fun speakerFallbackCanPrecedeDeviceRemoval() {
        val guard = OutputRemovalGuard()
        guard.route(42, AudioDeviceInfo.TYPE_USB_DEVICE, 0)
        guard.route(3, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 200)
        guard.route(3, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 400)
        assertTrue(guard.removed(42, 600))
        assertFalse(guard.removed(3, 700))
    }

    @Test fun unrelatedDisconnectAfterSwitchDoesNotInterruptPlayback() {
        val guard = OutputRemovalGuard()
        guard.route(42, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 0)
        guard.route(43, AudioDeviceInfo.TYPE_USB_HEADSET, 100)
        assertFalse(guard.removed(42, 120))
        guard.route(3, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 200)
        assertFalse(guard.removed(43, 3000))
    }
}
