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
        if (closed || browser?.playWhenReady != false) return
        val device = addedDevices.firstOrNull { it.isHeadset() } ?: return
        cancel()
        pendingId = device.id
        handler.postDelayed(play, SharedPreferencesUtils.getAutoPlayWaitTime(context))
    }

    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
        if (removedDevices.any { it.id == pendingId }) cancel()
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
