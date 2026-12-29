package com.ztftrue.music.play.manager

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.ztftrue.music.utils.SharedPreferencesUtils

@UnstableApi
class UsbDacManager(
    private val context: Context,
    private val effectManager: AudioEffectManager
) {
    companion object {
        private const val TAG = "UsbDacManager"

        fun isUsbAudioOutputDevice(device: AudioDeviceInfo?): Boolean {
            if (device == null || !device.isSink) return false
            return device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        }
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var exoPlayer: ExoPlayer? = null

    // Track state
    @Volatile var isEnabled: Boolean = SharedPreferencesUtils.getBitPerfectUsbEnabled(context)
        private set
    var connectedUsbDevice: AudioDeviceInfo? = null
        private set
    var isBitPerfectActive: Boolean = false
        private set
    var statusDescription: String = ""
        private set

    private var currentFormat: Format? = null
    private var lastPreferredDevice: AudioDeviceInfo? = null

    // Callback when status changes (for MediaSession and UI updates)
    var onStatusChanged: ((UsbDacStatus) -> Unit)? = null

    data class UsbDacStatus(
        val isEnabled: Boolean,
        val isBitPerfectActive: Boolean,
        val dacName: String?,
        val statusText: String,
        val supportedSampleRates: List<Int>
    )

    private val platformAudioAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val usbDevice = addedDevices?.firstOrNull { isUsbAudioOutputDevice(it) }
            if (usbDevice != null) {
                Log.i(TAG, "USB audio device attached: ${usbDevice.productName} (id=${usbDevice.id}, type=${usbDevice.type})")
                connectedUsbDevice = usbDevice
                applyConfiguration()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val removed = removedDevices?.any { it.id == connectedUsbDevice?.id } == true
            if (removed) {
                Log.i(TAG, "USB audio device detached: ${connectedUsbDevice?.productName}")
                connectedUsbDevice = findConnectedUsbDac()
                applyConfiguration()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private var mixerAttributesListener: AudioManager.OnPreferredMixerAttributesChangedListener? = null
    private var requestedFormat: AudioFormat? = null

    fun init(player: ExoPlayer) {
        this.exoPlayer = player
        this.connectedUsbDevice = findConnectedUsbDac()

        try {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to register AudioDeviceCallback", t)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val listener = AudioManager.OnPreferredMixerAttributesChangedListener { attributes, device, mixerAttributes ->
                    if (attributes.usage == AudioAttributes.USAGE_MEDIA && device.id == connectedUsbDevice?.id) {
                        Log.i(TAG, "Preferred mixer attributes changed on HAL: behavior=${mixerAttributes?.mixerBehavior}")
                        if (requestedFormat != null && (mixerAttributes?.format != requestedFormat ||
                            mixerAttributes?.mixerBehavior != AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT)) {
                            requestedFormat = null
                            effectManager.setBitPerfectMode(false)
                            isBitPerfectActive = false
                            statusDescription = "USB (DSP)"
                        }
                        notifyStatusUpdate()
                    }
                }
                mixerAttributesListener = listener
                audioManager.addOnPreferredMixerAttributesChangedListener(context.mainExecutor, listener)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to register OnPreferredMixerAttributesChangedListener", t)
            }
        }

        if (connectedUsbDevice != null) {
            Log.i(TAG, "Initial USB DAC found: ${connectedUsbDevice?.productName}")
            applyConfiguration()
        }
    }

    fun setBitPerfectEnabled(enabled: Boolean) {
        if (this.isEnabled == enabled) return
        this.isEnabled = enabled
        SharedPreferencesUtils.saveBitPerfectUsbEnabled(context, enabled)
        Log.i(TAG, "Bit-perfect USB passthrough enabled state set to: $enabled")
        applyConfiguration()
    }

    fun onPlaybackSettingsChanged() {
        if (isEnabled && connectedUsbDevice != null) applyConfiguration()
    }

    fun onAudioSinkConfigured(format: Format) {
        this.currentFormat = format
        if (isEnabled && connectedUsbDevice != null) {
            applyConfiguration()
        }
    }

    fun getStatus(): UsbDacStatus {
        val rates = connectedUsbDevice?.sampleRates?.toList() ?: emptyList()
        return UsbDacStatus(
            isEnabled = isEnabled,
            isBitPerfectActive = isBitPerfectActive,
            dacName = connectedUsbDevice?.productName?.toString(),
            statusText = statusDescription,
            supportedSampleRates = rates
        )
    }

    private fun findConnectedUsbDac(): AudioDeviceInfo? {
        return try {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.firstOrNull { isUsbAudioOutputDevice(it) }
        } catch (t: Throwable) {
            Log.e(TAG, "Error getting audio devices", t)
            null
        }
    }

    private var actualRoute: Int? = null

    fun onActualRoute(device: AudioDeviceInfo) {
        actualRoute = device.id
        onPlaybackSettingsChanged()
    }

    private fun applyConfiguration() {
        val dac = connectedUsbDevice
        val player = exoPlayer

        if (!isEnabled || dac == null) {
            // Disabled or DAC detached: clear bit-perfect and restore normal routing
            clearBitPerfect(dac)
            return
        }

        val format = currentFormat
        if (format == null) {
            // DAC connected and enabled, but no stream format configured yet
            statusDescription = "${dac.productName} (Ready)"
            effectManager.setBitPerfectMode(false)
            notifyStatusUpdate()
            return
        }

        val encoding = when (format.pcmEncoding) {
            C.ENCODING_PCM_16BIT -> AudioFormat.ENCODING_PCM_16BIT
            C.ENCODING_PCM_FLOAT -> AudioFormat.ENCODING_PCM_FLOAT
            else -> AudioFormat.ENCODING_INVALID
        }
        val mask = when (format.channelCount) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            2 -> AudioFormat.CHANNEL_OUT_STEREO
            else -> AudioFormat.CHANNEL_INVALID
        }
        player?.setPreferredAudioDevice(dac)
        if (actualRoute != null && actualRoute != dac.id) {
            requestedFormat = null
            isBitPerfectActive = false
            effectManager.setBitPerfectMode(false)
            statusDescription = "Non-USB route (DSP)"
            notifyStatusUpdate()
            return
        }
        // A mixer preference cannot prove the actual AudioTrack route or the bits at the DAC.
        isBitPerfectActive = false
        requestedFormat = null
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                lastPreferredDevice?.takeIf { it.id != dac.id }?.let {
                    audioManager.clearPreferredMixerAttributes(platformAudioAttributes, it)
                    lastPreferredDevice = null
                }
                val profile = com.ztftrue.music.effects.Studio.profile.value
                val match = audioManager.getSupportedMixerAttributes(dac).firstOrNull {
                    encoding != AudioFormat.ENCODING_INVALID && mask != AudioFormat.CHANNEL_INVALID &&
                        it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                        it.format.sampleRate == format.sampleRate && it.format.channelMask == mask &&
                        it.format.encoding == encoding
                }
                if (profile.rate == 0 && profile.mix == 0 && match != null && player?.volume == 1f &&
                    player.playbackParameters == androidx.media3.common.PlaybackParameters.DEFAULT &&
                    audioManager.setPreferredMixerAttributes(platformAudioAttributes, dac, match)) {
                    lastPreferredDevice = dac
                    val readback = audioManager.getPreferredMixerAttributes(platformAudioAttributes, dac)
                    if (readback == match) requestedFormat = match.format
                }
                if (requestedFormat == null) {
                    lastPreferredDevice?.let { audioManager.clearPreferredMixerAttributes(platformAudioAttributes, it) }
                    lastPreferredDevice = null
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Cannot verify mixer preference", e)
            }
        }
        effectManager.setBitPerfectMode(requestedFormat != null)
        statusDescription = if (requestedFormat != null)
            "${format.sampleRate} Hz USB (Bit-Perfect requested, unverified)" else "USB (DSP)"
        notifyStatusUpdate()
    }

    private fun clearBitPerfect(dac: AudioDeviceInfo?) {
        requestedFormat = null
        val targetDevice = lastPreferredDevice ?: dac
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && targetDevice != null) {
            try {
                audioManager.clearPreferredMixerAttributes(platformAudioAttributes, targetDevice)
                Log.i(TAG, "Cleared preferred mixer attributes for ${targetDevice.productName}")
            } catch (t: Throwable) {
                Log.w(TAG, "Error clearing preferred mixer attributes", t)
            }
        }
        lastPreferredDevice = null
        exoPlayer?.setPreferredAudioDevice(null)
        effectManager.setBitPerfectMode(false)
        isBitPerfectActive = false
        statusDescription = if (connectedUsbDevice != null) {
            "${connectedUsbDevice?.productName} (Passthrough Disabled)"
        } else {
            ""
        }
        notifyStatusUpdate()
    }

    private fun notifyStatusUpdate() {
        mainHandler.post {
            onStatusChanged?.invoke(getStatus())
        }
    }

    fun release() {
        try {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (_: Throwable) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mixerAttributesListener?.let {
                try {
                    audioManager.removeOnPreferredMixerAttributesChangedListener(it)
                } catch (_: Throwable) {}
            }
        }

        clearBitPerfect(connectedUsbDevice)
        exoPlayer = null
    }
}
