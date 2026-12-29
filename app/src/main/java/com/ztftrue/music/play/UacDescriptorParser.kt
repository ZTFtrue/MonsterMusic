package com.ztftrue.music.play

enum class UacVersion { UAC1, UAC2, UNKNOWN }

data class UacClockSource(
    val clockId: Int,
    val attributes: Int,
    val controls: Int
)

data class UacAudioStreamFormat(
    val uacVersion: UacVersion,
    val interfaceNumber: Int,
    val alternateSetting: Int,
    val channels: Int,
    val subframeBytes: Int,
    val bitResolution: Int,
    val sampleRates: List<Int>,
    val audioEndpointAddress: Int,
    val audioEndpointMaxPacketSize: Int,
    val audioEndpointAttributes: Int,
    val feedbackEndpointAddress: Int?,
    val clockSourceId: Int?
) {
    val is24BitPacked: Boolean get() = bitResolution == 24 && subframeBytes == 3
    val is24In32: Boolean get() = bitResolution == 24 && subframeBytes == 4
}

data class UacDeviceCapabilities(
    val uacVersion: UacVersion,
    val clockSources: List<UacClockSource>,
    val streams: List<UacAudioStreamFormat>
) {
    fun selectBestStream(targetRate: Int, targetChannels: Int, preferBitDepth: Int): UacAudioStreamFormat? {
        if (streams.isEmpty()) return null
        return streams.maxByOrNull { s ->
            var score = 0
            if (targetRate <= 0 || targetRate in s.sampleRates || s.uacVersion == UacVersion.UAC2) score += 100
            if (s.channels == targetChannels) score += 40
            if (s.bitResolution == preferBitDepth) score += 20
            score += s.bitResolution / 4
            score
        }
    }
}

object UacDescriptorParser {
    private const val DESC_INTERFACE = 0x04
    private const val DESC_ENDPOINT = 0x05
    private const val DESC_CS_INTERFACE = 0x24

    private const val USB_CLASS_AUDIO = 0x01
    private const val SUBCLASS_AUDIOCONTROL = 0x01
    private const val SUBCLASS_AUDIOSTREAMING = 0x02

    private const val AC_HEADER = 0x01
    private const val AC_CLOCK_SOURCE = 0x0A
    private const val AS_GENERAL = 0x01
    private const val AS_FORMAT_TYPE = 0x02

    fun parse(raw: ByteArray): UacDeviceCapabilities {
        var uacVersion = UacVersion.UNKNOWN
        val clocks = mutableListOf<UacClockSource>()
        val streams = mutableListOf<UacAudioStreamFormat>()

        var curIfClass = -1
        var curIfSubClass = -1
        var curIfNumber = -1
        var curAltSetting = 0

        var pendingChannels = 0
        var pendingSubframe = 0
        var pendingBits = 0
        var pendingRates = emptyList<Int>()
        var pendingClockId: Int? = null
        var pendingAudioEpAddr: Int? = null
        var pendingAudioEpMps = 0
        var pendingAudioEpAttr = 0
        var pendingFeedbackEp: Int? = null

        fun flushPendingStream() {
            val ep = pendingAudioEpAddr
            if (curIfClass == USB_CLASS_AUDIO && curIfSubClass == SUBCLASS_AUDIOSTREAMING &&
                ep != null && pendingChannels > 0 && pendingSubframe > 0) {
                streams += UacAudioStreamFormat(
                    uacVersion = uacVersion,
                    interfaceNumber = curIfNumber,
                    alternateSetting = curAltSetting,
                    channels = pendingChannels,
                    subframeBytes = pendingSubframe,
                    bitResolution = pendingBits,
                    sampleRates = pendingRates,
                    audioEndpointAddress = ep,
                    audioEndpointMaxPacketSize = pendingAudioEpMps,
                    audioEndpointAttributes = pendingAudioEpAttr,
                    feedbackEndpointAddress = pendingFeedbackEp,
                    clockSourceId = pendingClockId
                )
            }
            pendingChannels = 0
            pendingSubframe = 0
            pendingBits = 0
            pendingRates = emptyList()
            pendingAudioEpAddr = null
            pendingAudioEpMps = 0
            pendingAudioEpAttr = 0
            pendingFeedbackEp = null
        }

        var pos = 0
        while (pos + 2 <= raw.size) {
            val len = raw[pos].toInt() and 0xFF
            if (len < 2 || pos + len > raw.size) break
            val type = raw[pos + 1].toInt() and 0xFF

            when (type) {
                DESC_INTERFACE -> if (len >= 9) {
                    flushPendingStream()
                    curIfNumber = raw[pos + 2].toInt() and 0xFF
                    curAltSetting = raw[pos + 3].toInt() and 0xFF
                    curIfClass = raw[pos + 5].toInt() and 0xFF
                    curIfSubClass = raw[pos + 6].toInt() and 0xFF
                }
                DESC_CS_INTERFACE -> if (len >= 3 && curIfClass == USB_CLASS_AUDIO) {
                    val subtype = raw[pos + 2].toInt() and 0xFF
                    if (curIfSubClass == SUBCLASS_AUDIOCONTROL) {
                        if (subtype == AC_HEADER && len >= 5) {
                            val bcdAdc = ((raw[pos + 4].toInt() and 0xFF) shl 8) or (raw[pos + 3].toInt() and 0xFF)
                            uacVersion = when {
                                bcdAdc >= 0x0200 -> UacVersion.UAC2
                                bcdAdc >= 0x0100 -> UacVersion.UAC1
                                else -> UacVersion.UNKNOWN
                            }
                        } else if (subtype == AC_CLOCK_SOURCE && len >= 7) {
                            clocks += UacClockSource(
                                clockId = raw[pos + 3].toInt() and 0xFF,
                                attributes = raw[pos + 4].toInt() and 0xFF,
                                controls = raw[pos + 5].toInt() and 0xFF
                            )
                        }
                    } else if (curIfSubClass == SUBCLASS_AUDIOSTREAMING) {
                        if (subtype == AS_GENERAL && len >= 7) {
                            if (uacVersion == UacVersion.UAC2 && len >= 16) {
                                pendingChannels = raw[pos + 10].toInt() and 0xFF
                            }
                            pendingClockId = clocks.firstOrNull()?.clockId
                        } else if (subtype == AS_FORMAT_TYPE && len >= 6) {
                            val formatType = raw[pos + 3].toInt() and 0xFF
                            if (formatType == 1) {
                                if (uacVersion == UacVersion.UAC2 && len >= 6) {
                                    pendingSubframe = raw[pos + 4].toInt() and 0xFF
                                    pendingBits = raw[pos + 5].toInt() and 0xFF
                                    if (pendingChannels == 0) pendingChannels = 2
                                } else if (len >= 8) {
                                    pendingChannels = raw[pos + 4].toInt() and 0xFF
                                    pendingSubframe = raw[pos + 5].toInt() and 0xFF
                                    pendingBits = raw[pos + 6].toInt() and 0xFF
                                    val samFreqType = raw[pos + 7].toInt() and 0xFF
                                    if (samFreqType == 0 && len >= 14) {
                                        val minHz = read24(raw, pos + 8)
                                        val maxHz = read24(raw, pos + 11)
                                        pendingRates = listOf(44100, 48000, 88200, 96000, 176400, 192000)
                                            .filter { it in minHz..maxHz }
                                    } else if (samFreqType > 0) {
                                        val list = mutableListOf<Int>()
                                        for (i in 0 until samFreqType) {
                                            val off = pos + 8 + i * 3
                                            if (off + 3 <= pos + len) list += read24(raw, off)
                                        }
                                        pendingRates = list
                                    }
                                }
                            }
                        }
                    }
                }
                DESC_ENDPOINT -> if (len >= 7 && curIfClass == USB_CLASS_AUDIO && curIfSubClass == SUBCLASS_AUDIOSTREAMING) {
                    val epAddr = raw[pos + 2].toInt() and 0xFF
                    val epAttr = raw[pos + 3].toInt() and 0xFF
                    val mps = ((raw[pos + 5].toInt() and 0xFF) shl 8) or (raw[pos + 4].toInt() and 0xFF)
                    val isIso = (epAttr and 0x03) == 0x01
                    val isOut = (epAddr and 0x80) == 0x00
                    if (isIso && isOut) {
                        pendingAudioEpAddr = epAddr
                        pendingAudioEpMps = mps
                        pendingAudioEpAttr = epAttr
                    } else if (isIso && !isOut) {
                        // Async feedback endpoint (IN isochronous)
                        pendingFeedbackEp = epAddr
                    }
                }
            }
            pos += len
        }
        flushPendingStream()

        return UacDeviceCapabilities(uacVersion, clocks, streams)
    }

    private fun read24(raw: ByteArray, offset: Int): Int {
        return (raw[offset].toInt() and 0xFF) or
            ((raw[offset + 1].toInt() and 0xFF) shl 8) or
            ((raw[offset + 2].toInt() and 0xFF) shl 16)
    }
}
