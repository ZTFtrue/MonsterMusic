package com.ztftrue.music.play

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs

enum class OutputDeviceKind {
    SPEAKER,
    WIRED_HEADSET,
    BLUETOOTH,
    USB_DAC,
    OTHER
}

data class OutputDeviceSummary(
    val name: String,
    val kind: OutputDeviceKind,
    val supportedRates: List<Int>,
    val supportedEncodings: List<Int>
)

data class RateResolution(
    val sourceRate: Int,
    val requestedMode: Int,
    val requestedRate: Int,
    val appliedOutputRate: Int,
    val verifiedDeviceRate: Int?,
    val fallbackReason: String?
)

data class AudioRouteDiagnostics(
    val sourceRate: Int = 0,
    val requestedMode: Int = 0,
    val requestedRate: Int = 0,
    val appliedOutputRate: Int = 0,
    val verifiedDeviceRate: Int? = null,
    val deviceName: String = "Unknown",
    val deviceKind: OutputDeviceKind = OutputDeviceKind.OTHER,
    val deviceSupportedRates: List<Int> = emptyList(),
    val fallbackReason: String? = null,
    val passthroughActive: Boolean = false,
    val passthroughEncoding: Int = 0,
    val backendName: String = "AudioTrack"
)

internal object OutputRateStrategy {
    const val RATE_SYSTEM_DEFAULT = 0
    const val RATE_MATCH_SOURCE = -1
    const val RATE_MATCH_DEVICE = -2

    val FIXED_RATES = listOf(44100, 48000, 88200, 96000, 176400, 192000)
    val ALL_MODES = listOf(RATE_SYSTEM_DEFAULT, RATE_MATCH_SOURCE, RATE_MATCH_DEVICE) + FIXED_RATES

    val diagnostics = MutableStateFlow(AudioRouteDiagnostics())

    fun classifyDevice(device: AudioDeviceInfo?): OutputDeviceKind {
        if (device == null) return OutputDeviceKind.OTHER
        return when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> OutputDeviceKind.SPEAKER
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> OutputDeviceKind.WIRED_HEADSET
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID -> OutputDeviceKind.BLUETOOTH
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputDeviceKind.USB_DAC
            else -> OutputDeviceKind.OTHER
        }
    }

    fun inspectActiveOutputDevice(context: Context): OutputDeviceSummary {
        return try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val active: AudioDeviceInfo? = if (Build.VERSION.SDK_INT >= 33) {
                runCatching {
                    manager.getAudioDevicesForAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
                    ).firstOrNull()
                }.getOrNull()
            } else {
                null
            } ?: manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.isSink }

            if (active == null) {
                OutputDeviceSummary("Default", OutputDeviceKind.OTHER, emptyList(), emptyList())
            } else {
                OutputDeviceSummary(
                    name = active.productName?.toString()?.ifBlank { "Device" } ?: "Device",
                    kind = classifyDevice(active),
                    supportedRates = active.sampleRates.filter { it > 0 }.distinct().sorted(),
                    supportedEncodings = active.encodings.toList()
                )
            }
        } catch (_: Throwable) {
            OutputDeviceSummary("Default", OutputDeviceKind.OTHER, emptyList(), emptyList())
        }
    }

    private fun is44kFamily(rate: Int): Boolean = rate % 11025 == 0

    fun pickBestFromFamily(targetRate: Int, supportedRates: List<Int>): Int? {
        if (supportedRates.isEmpty()) return null
        if (targetRate in supportedRates) return targetRate
        val want44 = is44kFamily(targetRate)
        val sameFamily = supportedRates.filter { is44kFamily(it) == want44 }
        val pool = sameFamily.ifEmpty { supportedRates }
        return pool.minByOrNull { abs(it - targetRate) }
    }

    fun resolveTargetRate(
        sourceRate: Int,
        mode: Int,
        deviceSupportedRates: List<Int>,
        sinkSupportsRate: (Int) -> Boolean = { true }
    ): RateResolution {
        if (sourceRate <= 0) {
            return RateResolution(sourceRate, mode, sourceRate, 48000, null, "Invalid source rate")
        }

        val requestedRate = when (mode) {
            RATE_SYSTEM_DEFAULT -> sourceRate
            RATE_MATCH_SOURCE -> sourceRate
            RATE_MATCH_DEVICE -> {
                if (deviceSupportedRates.isEmpty()) sourceRate
                else pickBestFromFamily(sourceRate, deviceSupportedRates) ?: sourceRate
            }
            else -> mode
        }

        if (mode == RATE_SYSTEM_DEFAULT) {
            return RateResolution(
                sourceRate = sourceRate,
                requestedMode = mode,
                requestedRate = requestedRate,
                appliedOutputRate = sourceRate,
                verifiedDeviceRate = null,
                fallbackReason = null
            )
        }

        val deviceAllows = deviceSupportedRates.isEmpty() || (requestedRate in deviceSupportedRates)
        val sinkAllows = sinkSupportsRate(requestedRate)
        if (deviceAllows && sinkAllows) {
            return RateResolution(
                sourceRate = sourceRate,
                requestedMode = mode,
                requestedRate = requestedRate,
                appliedOutputRate = requestedRate,
                verifiedDeviceRate = null,
                fallbackReason = null
            )
        }

        val candidate = pickBestFromFamily(requestedRate, deviceSupportedRates)
            ?.takeIf { sinkSupportsRate(it) }
            ?: listOf(sourceRate, 48000, 44100).firstOrNull {
                (deviceSupportedRates.isEmpty() || it in deviceSupportedRates) && sinkSupportsRate(it)
            }
            ?: 48000

        val reason = when {
            !deviceAllows -> "Device does not report $requestedRate Hz; fell back to $candidate Hz"
            else -> "AudioSink rejected $requestedRate Hz; fell back to $candidate Hz"
        }

        return RateResolution(
            sourceRate = sourceRate,
            requestedMode = mode,
            requestedRate = requestedRate,
            appliedOutputRate = candidate,
            verifiedDeviceRate = null,
            fallbackReason = reason
        )
    }

    fun updateDiagnostics(update: (AudioRouteDiagnostics) -> AudioRouteDiagnostics) {
        diagnostics.value = update(diagnostics.value)
    }
}
