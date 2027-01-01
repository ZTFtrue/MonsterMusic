package com.ztftrue.music.play

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import com.ztftrue.music.utils.SharedPreferencesUtils

class HeadsetConnectionCallback(private val browser: Player?, private val context: Context) :
    AudioDeviceCallback() {
    private val handler = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(AudioManager::class.java)
    private var closed = false
    private val output = OutputRemovalGuard()

    internal fun routedTo(device: AudioDeviceInfo?) {
        if (!closed && device != null && device.isSink) {
            output.route(device.id, device.type, android.os.SystemClock.uptimeMillis())
        }
    }

    private var pendingId: Int? = null
    private val play = Runnable {
        val id = pendingId ?: return@Runnable
        pendingId = null
        if (!closed && SharedPreferencesUtils.getAutoPlayEnable(context) &&
            browser?.playWhenReady == false &&
            browser.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.id == id && it.isHeadset() }
        ) browser.play()
    }

    private fun AudioDeviceInfo.isHeadset() = isSink && when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET -> true
        else -> false
    }

    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
        if (closed || browser?.playWhenReady != false ||
            !SharedPreferencesUtils.getAutoPlayEnable(context)) return
        val device = addedDevices.firstOrNull { it.isHeadset() } ?: return
        cancel()
        pendingId = device.id
        handler.postDelayed(play, SharedPreferencesUtils.getAutoPlayWaitTime(context))
    }

    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
        if (closed) return
        for (device in removedDevices) {
            if (!device.isSink) continue
            if (pendingId == device.id) cancel()
            if (output.removed(device.id, android.os.SystemClock.uptimeMillis())) {
                cancel()
                // Transient focus loss suppresses playback but leaves playWhenReady set.
                if (browser?.playWhenReady == true) browser.pause()
            }
        }
    }

    fun cancel() {
        handler.removeCallbacks(play)
        pendingId = null
    }

    fun close() {
        closed = true
        cancel()
    }
}

// Audio routing can switch to the speaker before the device removal callback.
// A null route while paused does not mean the last output was disconnected.
internal class OutputRemovalGuard {
    private var current: Int? = null
    private var previous: Int? = null
    private var switchedAt = 0L

    fun route(id: Int, type: Int, now: Long) {
        val next = when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> id
            else -> null
        }
        if (next == current) return
        previous = if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
            type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE) current else null
        switchedAt = now
        current = next
    }

    fun removed(id: Int, now: Long): Boolean {
        if (id != current && !(id == previous && now - switchedAt in 0L..1500L)) return false
        current = null
        previous = null
        return true
    }
}
