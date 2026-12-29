package com.ztftrue.music.play

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

enum class UsbOutputTier {
    SYSTEM_USB_AUDIO,
    SYSTEM_BIT_PERFECT_REQUEST,
    EXCLUSIVE_UAC_NATIVE,
    VERIFIED_RAW_PCM_PASSTHROUGH
}

class UsbUacDriver(private val context: Context) {
    companion object {
        private const val TAG = "UsbUacDriver"
        const val ACTION_USB_PERMISSION = "com.ztftrue.music.USB_UAC_PERMISSION"
        private var nativeLoaded = false

        init {
            nativeLoaded = try {
                System.loadLibrary("monster_audio")
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private external fun nativeOpenStream(
        fd: Int,
        endpointAddr: Int,
        maxPacketSize: Int,
        sampleRate: Int,
        channels: Int,
        bitDepth: Int,
        subframeBytes: Int
    ): Long

    private external fun nativeSubmitIsoPacket(handle: Long, pcmData: ByteArray, byteLen: Int): Int
    private external fun nativeCloseStream(handle: Long)

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private var connection: UsbDeviceConnection? = null
    private var claimedInterface: UsbInterface? = null
    private var streamHandle: Long = 0L
    private var registered = false

    @Volatile var currentTier: UsbOutputTier = UsbOutputTier.SYSTEM_USB_AUDIO
        private set
    @Volatile var lastError: String? = null
        private set
    @Volatile var activeCapabilities: UacDeviceCapabilities? = null
        private set

    private var onPermissionCallback: ((Boolean) -> Unit)? = null

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != ACTION_USB_PERMISSION) return
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            onPermissionCallback?.invoke(granted)
            onPermissionCallback = null
        }
    }

    fun register() {
        if (registered) return
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(context, permissionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
    }

    fun unregister() {
        releaseStream()
        if (registered) {
            runCatching { context.unregisterReceiver(permissionReceiver) }
            registered = false
        }
    }

    fun findAudioUsbDevice(): UsbDevice? {
        val list = usbManager?.deviceList?.values ?: return null
        return list.firstOrNull { dev ->
            (0 until dev.interfaceCount).any { idx -> dev.getInterface(idx).interfaceClass == 1 }
        }
    }

    fun requestPermission(device: UsbDevice, onResult: (Boolean) -> Unit) {
        val mgr = usbManager ?: return onResult(false)
        if (mgr.hasPermission(device)) {
            onResult(true)
            return
        }
        onPermissionCallback = onResult
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERMISSION), flags)
        mgr.requestPermission(device, pi)
    }

    fun openExclusiveStream(
        device: UsbDevice,
        targetRate: Int,
        channels: Int,
        preferBitDepth: Int
    ): Boolean {
        releaseStream()
        val mgr = usbManager ?: run {
            lastError = "UsbManager unavailable"
            return false
        }
        if (!mgr.hasPermission(device)) {
            lastError = "USB permission denied"
            return false
        }
        val conn = mgr.openDevice(device) ?: run {
            lastError = "Failed to open USB device"
            return false
        }
        val rawDesc = conn.rawDescriptors
        if (rawDesc == null || rawDesc.isEmpty()) {
            conn.close()
            lastError = "Empty USB descriptors"
            return false
        }
        val caps = UacDescriptorParser.parse(rawDesc)
        activeCapabilities = caps
        val chosen = caps.selectBestStream(targetRate, channels, preferBitDepth) ?: run {
            conn.close()
            lastError = "No AudioStreaming UAC interface found"
            return false
        }

        val usbIf = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .firstOrNull { it.id == chosen.interfaceNumber && it.alternateSetting == chosen.alternateSetting }
            ?: run {
                conn.close()
                lastError = "Matching USB alternate setting not found"
                return false
            }

        if (!conn.claimInterface(usbIf, true)) {
            conn.close()
            lastError = "Failed to claim USB interface exclusively"
            return false
        }
        conn.setInterface(usbIf)

        if (!nativeLoaded) {
            conn.releaseInterface(usbIf)
            conn.close()
            lastError = "Native UAC engine unavailable"
            return false
        }

        val handle = nativeOpenStream(
            fd = conn.fileDescriptor,
            endpointAddr = chosen.audioEndpointAddress,
            maxPacketSize = chosen.audioEndpointMaxPacketSize,
            sampleRate = targetRate,
            channels = chosen.channels,
            bitDepth = chosen.bitResolution,
            subframeBytes = chosen.subframeBytes
        )
        if (handle == 0L) {
            conn.releaseInterface(usbIf)
            conn.close()
            lastError = "Failed to allocate native UAC URB stream"
            return false
        }

        connection = conn
        claimedInterface = usbIf
        streamHandle = handle
        currentTier = UsbOutputTier.EXCLUSIVE_UAC_NATIVE
        lastError = null
        Log.i(TAG, "Opened exclusive UAC stream (${caps.uacVersion}, ${chosen.bitResolution}-bit/${chosen.subframeBytes}B)")
        return true
    }

    fun writePcmPacket(bytes: ByteArray, length: Int): Boolean {
        if (streamHandle == 0L) return false
        val rc = nativeSubmitIsoPacket(streamHandle, bytes, length)
        if (rc < 0) {
            lastError = "USB URB transfer error ($rc), falling back to system output"
            releaseStream()
            return false
        }
        currentTier = UsbOutputTier.VERIFIED_RAW_PCM_PASSTHROUGH
        return true
    }

    fun releaseStream() {
        if (streamHandle != 0L) {
            nativeCloseStream(streamHandle)
            streamHandle = 0L
        }
        claimedInterface?.let { intf ->
            runCatching { connection?.releaseInterface(intf) }
        }
        claimedInterface = null
        runCatching { connection?.close() }
        connection = null
        currentTier = UsbOutputTier.SYSTEM_USB_AUDIO
    }
}
