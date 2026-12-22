package com.ztftrue.music.utils

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import java.io.File
import kotlin.math.log10

data class ReplayGainInfo(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
)

object ReplayGainReader {

    fun computeGainDb(
        filePath: String?,
        mode: Int,
        preampDb: Float
    ): Float {
        if (mode == SharedPreferencesUtils.REPLAYGAIN_MODE_OFF || filePath.isNullOrBlank()) {
            return 0.0f
        }
        val info = readReplayGainInfo(filePath) ?: return 0.0f
        val rawGain: Float?
        val rawPeak: Float?
        if (mode == SharedPreferencesUtils.REPLAYGAIN_MODE_ALBUM) {
            rawGain = info.albumGainDb ?: info.trackGainDb
            rawPeak = if (info.albumGainDb != null) info.albumPeak else info.trackPeak
        } else {
            rawGain = info.trackGainDb ?: info.albumGainDb
            rawPeak = if (info.trackGainDb != null) info.trackPeak else info.albumPeak
        }
        if (rawGain == null) return 0.0f

        var gainDb = rawGain + preampDb
        if (rawPeak != null && rawPeak > 0.0f) {
            val maxSafeGainDb = -20.0f * log10(rawPeak)
            if (gainDb > maxSafeGainDb) {
                gainDb = maxSafeGainDb
            }
        }
        return gainDb.coerceIn(-24.0f, 15.0f)
    }

    fun readReplayGainInfo(filePath: String): ReplayGainInfo? {
        return try {
            val file = File(filePath)
            if (!file.exists() || !file.isFile || !file.canRead()) return null
            val audioFile = AudioFileIO.read(file)
            val tag: Tag = audioFile.tag ?: return null

            var trackGain: Float? = null
            var trackPeak: Float? = null
            var albumGain: Float? = null
            var albumPeak: Float? = null

            when (tag) {
                is FlacTag -> {
                    val vc = tag.vorbisCommentTag
                    if (vc != null) {
                        trackGain = parseGainDb(vc.getFirst("REPLAYGAIN_TRACK_GAIN"))
                            ?: parseR128GainDb(vc.getFirst("R128_TRACK_GAIN"))
                        trackPeak = parsePeak(vc.getFirst("REPLAYGAIN_TRACK_PEAK"))
                        albumGain = parseGainDb(vc.getFirst("REPLAYGAIN_ALBUM_GAIN"))
                            ?: parseR128GainDb(vc.getFirst("R128_ALBUM_GAIN"))
                        albumPeak = parsePeak(vc.getFirst("REPLAYGAIN_ALBUM_PEAK"))
                    }
                }
                is VorbisCommentTag -> {
                    trackGain = parseGainDb(tag.getFirst("REPLAYGAIN_TRACK_GAIN"))
                        ?: parseR128GainDb(tag.getFirst("R128_TRACK_GAIN"))
                    trackPeak = parsePeak(tag.getFirst("REPLAYGAIN_TRACK_PEAK"))
                    albumGain = parseGainDb(tag.getFirst("REPLAYGAIN_ALBUM_GAIN"))
                        ?: parseR128GainDb(tag.getFirst("R128_ALBUM_GAIN"))
                    albumPeak = parsePeak(tag.getFirst("REPLAYGAIN_ALBUM_PEAK"))
                }
                is AbstractID3v2Tag -> {
                    val frames = tag.getFields("TXXX")
                    for (field in frames) {
                        val body = (field as? org.jaudiotagger.tag.id3.AbstractID3v2Frame)?.body as? FrameBodyTXXX
                            ?: continue
                        val desc = body.description?.trim()?.lowercase() ?: continue
                        val value = body.text ?: continue
                        when (desc) {
                            "replaygain_track_gain" -> if (trackGain == null) trackGain = parseGainDb(value)
                            "replaygain_track_peak" -> if (trackPeak == null) trackPeak = parsePeak(value)
                            "replaygain_album_gain" -> if (albumGain == null) albumGain = parseGainDb(value)
                            "replaygain_album_peak" -> if (albumPeak == null) albumPeak = parsePeak(value)
                        }
                    }
                }
                is Mp4Tag -> {
                    trackGain = parseGainDb(getMp4Freeform(tag, "replaygain_track_gain"))
                    trackPeak = parsePeak(getMp4Freeform(tag, "replaygain_track_peak"))
                    albumGain = parseGainDb(getMp4Freeform(tag, "replaygain_album_gain"))
                    albumPeak = parsePeak(getMp4Freeform(tag, "replaygain_album_peak"))
                }
            }

            if (trackGain == null && albumGain == null && trackPeak == null && albumPeak == null) {
                // Generic fallback via FieldKey if supported
                val genericGain = parseGainDb(runCatching { tag.getFirst(FieldKey.CUSTOM1) }.getOrNull())
                if (genericGain != null) {
                    trackGain = genericGain
                } else {
                    return null
                }
            }
            ReplayGainInfo(
                trackGainDb = trackGain,
                trackPeak = trackPeak,
                albumGainDb = albumGain,
                albumPeak = albumPeak
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun getMp4Freeform(tag: Mp4Tag, key: String): String? {
        return runCatching {
            val fields = tag.getFields("----:com.apple.iTunes:$key")
                .ifEmpty { tag.getFields("----:com.apple.iTunes:${key.uppercase()}") }
            fields.firstOrNull()?.toString()
        }.getOrNull()
    }

    private fun parseGainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace("dB", "", ignoreCase = true)
            .replace("db", "", ignoreCase = true)
            .trim()
        return cleaned.toFloatOrNull()?.takeIf { it.isFinite() }
    }

    private fun parseR128GainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val q78 = raw.trim().toIntOrNull() ?: return null
        // R128_*_GAIN is stored in Q7.8 format relative to -23 LUFS; +5 dB aligns to -18 LUFS ReplayGain
        return (q78 / 256.0f) + 5.0f
    }

    private fun parsePeak(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        return raw.trim().toFloatOrNull()?.takeIf { it.isFinite() && it > 0.0f }
    }
}
