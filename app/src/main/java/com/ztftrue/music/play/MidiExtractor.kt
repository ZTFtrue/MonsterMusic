package com.ztftrue.music.play

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import com.ztftrue.music.utils.SharedPreferencesUtils
import java.io.ByteArrayOutputStream
import java.io.File

@UnstableApi
class MidiExtractor(private val context: Context) : Extractor {

    private var extractorOutput: ExtractorOutput? = null
    private var trackOutput: TrackOutput? = null
    private var nativeHandle: Long = 0L
    private var totalFrames: Long = 0L
    private var currentFrame: Long = 0L
    private var isInitialized = false
    private var currentSf2Path: String? = null

    private val renderFrames = 1024
    private val pcmByteBuffer = ByteArray(renderFrames * MidiNative.CHANNELS * 2)
    private val scratchBytes = ParsableByteArray(pcmByteBuffer)

    override fun sniff(input: ExtractorInput): Boolean {
        val header = ByteArray(4)
        input.peekFully(header, 0, 4)
        return header[0] == 'M'.code.toByte() &&
                header[1] == 'T'.code.toByte() &&
                header[2] == 'h'.code.toByte() &&
                header[3] == 'd'.code.toByte()
    }

    override fun init(output: ExtractorOutput) {
        extractorOutput = output
        trackOutput = output.track(0, C.TRACK_TYPE_AUDIO)
        output.endTracks()
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val out = trackOutput ?: return Extractor.RESULT_END_OF_INPUT
        val extOut = extractorOutput ?: return Extractor.RESULT_END_OF_INPUT

        if (!isInitialized) {
            val midiBytes = readAllBytes(input)
            if (midiBytes.isEmpty()) {
                return Extractor.RESULT_END_OF_INPUT
            }
            val sf2Path = SharedPreferencesUtils.getSoundFontPath(context)
                ?.takeIf { it.isNotBlank() && File(it).exists() }
            currentSf2Path = sf2Path
            nativeHandle = MidiNative.nativeCreate(midiBytes, sf2Path)
            if (nativeHandle == 0L) {
                return Extractor.RESULT_END_OF_INPUT
            }
            totalFrames = MidiNative.nativeGetTotalFrames(nativeHandle)
            currentFrame = 0L

            val format = Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setChannelCount(MidiNative.CHANNELS)
                .setSampleRate(MidiNative.SAMPLE_RATE)
                .setPcmEncoding(C.ENCODING_PCM_16BIT)
                .setAverageBitrate(MidiNative.SAMPLE_RATE * MidiNative.CHANNELS * 16)
                .build()
            out.format(format)

            val durationUs = (totalFrames * C.MICROS_PER_SECOND) / MidiNative.SAMPLE_RATE
            extOut.seekMap(object : SeekMap {
                override fun isSeekable(): Boolean = true
                override fun getDurationUs(): Long = durationUs
                override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
                    val clampedTimeUs = timeUs.coerceIn(0L, durationUs)
                    val frame = (clampedTimeUs * MidiNative.SAMPLE_RATE) / C.MICROS_PER_SECOND
                    return SeekMap.SeekPoints(SeekPoint(clampedTimeUs, frame * 4L))
                }
            })
            isInitialized = true
        } else {
            // Hot-reload SoundFont if user changed it in Settings during playback
            val latestSf2 = SharedPreferencesUtils.getSoundFontPath(context)
                ?.takeIf { it.isNotBlank() && File(it).exists() }
            if (latestSf2 != currentSf2Path && nativeHandle != 0L) {
                currentSf2Path = latestSf2
                MidiNative.nativeReloadSf2(nativeHandle, latestSf2)
            }
        }

        if (nativeHandle == 0L) {
            return Extractor.RESULT_END_OF_INPUT
        }

        val bytesWritten = MidiNative.nativeRender(nativeHandle, pcmByteBuffer, renderFrames)
        if (bytesWritten <= 0) {
            return Extractor.RESULT_END_OF_INPUT
        }

        val framesRendered = bytesWritten / 4
        val ptsUs = (currentFrame * C.MICROS_PER_SECOND) / MidiNative.SAMPLE_RATE
        scratchBytes.reset(pcmByteBuffer, bytesWritten)
        out.sampleData(scratchBytes, bytesWritten)
        out.sampleMetadata(ptsUs, C.BUFFER_FLAG_KEY_FRAME, bytesWritten, 0, null)
        currentFrame += framesRendered

        return Extractor.RESULT_CONTINUE
    }

    override fun seek(position: Long, timeUs: Long) {
        if (nativeHandle != 0L) {
            val targetFrame = ((timeUs.coerceAtLeast(0L)) * MidiNative.SAMPLE_RATE) / C.MICROS_PER_SECOND
            MidiNative.nativeSeek(nativeHandle, targetFrame)
            currentFrame = targetFrame.coerceAtMost(totalFrames)
        }
    }

    override fun release() {
        if (nativeHandle != 0L) {
            MidiNative.nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
        isInitialized = false
    }

    private fun readAllBytes(input: ExtractorInput): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        val maxSize = 16 * 1024 * 1024
        var total = 0
        while (total < maxSize) {
            val read = input.read(buf, 0, buf.size)
            if (read == C.RESULT_END_OF_INPUT) break
            baos.write(buf, 0, read)
            total += read
        }
        return baos.toByteArray()
    }
}
