package com.ztftrue.music.effects

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.EMPTY_BUFFER
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.play.AudioDataRepository
import com.ztftrue.music.utils.Utils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.pow

@UnstableApi
class EqualizerAudioProcessor : AudioProcessor {

    companion object {
        private const val TAG = "EqualizerProcessor"
        private const val BUFFER_HEADROOM = 4096
        private const val FILTER_TYPE_PEAK = 3

        private var isNativeLoaded = false

        init {
            try {
                System.loadLibrary("monster_audio")
                isNativeLoaded = true
            } catch (t: Throwable) {
                try {
                    Log.e(TAG, "Failed to load monster_audio library", t)
                } catch (_: Throwable) {
                    // Ignored in JVM unit test environments
                }
                isNativeLoaded = false
            }
        }
    }

    // Native Equalizer & PCM processing JNI
    private var nativeEqualizerHandle: Long = 0L

    private external fun initNativeEqualizer(channelCount: Int, bandCount: Int, sampleRate: Float): Long
    private external fun drainCapacityNative(handle: Long): Int
    private external fun drainNative(
        handle: Long, output: ByteBuffer, channels: Int, encoding: Int, active: Boolean, echo: Boolean,
        gapless: Boolean
    ): Int
    private external fun freeNativeEqualizer(handle: Long)
    private external fun resetNativeEqualizer(handle: Long)
    private external fun resetLimiterNative(handle: Long)
    private external fun getLimiterEnvelopeNative(handle: Long): Float
    private external fun configureBandNative(
        handle: Long,
        channel: Int,
        band: Int,
        type: Int,
        centerFreq: Float,
        sampleRate: Float,
        q: Float,
        gainDb: Float
    )
    private external fun setEchoParamsNative(
        handle: Long,
        delayTime: Float,
        decay: Float,
        feedback: Boolean,
        sampleRate: Float
    )
    private external fun hasPendingGainNative(handle: Long): Boolean
    private external fun processPcmDirectNative(
        handle: Long,
        inputBuffer: ByteBuffer,
        inputOffset: Int,
        outputBuffer: ByteBuffer,
        framesCount: Int,
        channelCount: Int,
        encoding: Int,
        eqActive: Boolean,
        echoActive: Boolean,
        fadePosition: Int,
        visArray: FloatArray?
    ): Int
    private external fun setEqualizerTypeNative(handle: Long, type: Int)
    private external fun setPreampNative(handle: Long, enabled: Boolean, gainDb: Float)
    private external fun setReplayGainNative(handle: Long, gainDb: Float)
    private external fun setBassBoostNative(handle: Long, enabled: Boolean, strength: Float)
    private external fun setVirtualizerNative(handle: Long, enabled: Boolean, strength: Float)
    private external fun setReverbNative(
        handle: Long,
        enabled: Boolean,
        roomSize: Float,
        damping: Float,
        mix: Float
    )
    private external fun setChorusNative(
        handle: Long,
        enabled: Boolean,
        rate: Float,
        depth: Float,
        mix: Float
    )
    private external fun setFlangerNative(
        handle: Long,
        enabled: Boolean,
        rate: Float,
        depth: Float,
        feedback: Float,
        mix: Float
    )
    private external fun setPolyphonyNative(
        handle: Long,
        enabled: Boolean,
        semitones: Int,
        detuneCents: Float,
        mix: Float
    )
    private external fun setDelayNative(
        handle: Long,
        enabled: Boolean,
        delayTime: Float,
        feedback: Float,
        mix: Float
    )

    // Native FFT JNI
    private var nativeFftHandle: Long = 0L
    private var equalizerType: Int = 0

    private external fun initNativeFft(size: Int): Long
    private external fun freeNativeFft(handle: Long)
    private external fun processNativeFft(
        handle: Long,
        inputArray: FloatArray,
        outputArray: FloatArray
    )
    private external fun processFftAndDownsampleNative(
        handle: Long,
        inputArray: FloatArray,
        outputArray: FloatArray,
        targetSize: Int,
        minDb: Float,
        needNormalize: Boolean,
        needPositive: Boolean,
        refValue: Float,
        tiltFactor: Float,
        sampleRate: Int
    )

    private var equalizerActive = false
    private var studio = Profile()
    @Volatile internal var loudness: IntegratedLoudness? = null
        private set
    internal val studioRate get() = currentSampleRate
    private external fun setPeakNative(handle: Long, db: Float, release: Float, force: Boolean, safe: Boolean)

    private fun applyPreamp() {
        if (nativeEqualizerHandle == 0L) return
        // Keep the same master gain across PEQ switches in safe mode.
        if (!studio.advanced && studio.protection == 2)
            setPreampNative(nativeEqualizerHandle, preampActive, preampGainDb.coerceIn(-6f, 3f))
        else if (studio.enabled) setPreampNative(nativeEqualizerHandle, true, studio.pre)
        else setPreampNative(nativeEqualizerHandle, preampActive, preampGainDb)
    }

    internal fun applyStudio(value: Profile) = lock.withLock {
        val previous = studio
        studio = value
        if (previous.meter != value.meter) resetMeter()
        if (nativeEqualizerHandle != 0L) {
            setPeakNative(nativeEqualizerHandle,value.peak,value.release,value.protection==2 || mixing,!value.advanced)
            if (value.advanced != previous.advanced) applyBass()
            val modeChanged = value.advanced != previous.advanced ||
                value.protection != previous.protection || value.enabled != previous.enabled
            val filtersChanged = modeChanged || value.bands != previous.bands ||
                value.channelLinked != previous.channelLinked || value.rightBands != previous.rightBands
            // Gain-only edits leave the filter bank and its history untouched.
            if (filtersChanged) {
                setEqualizerTypeNative(nativeEqualizerHandle, if (studio.enabled) 0 else equalizerType)
            }
            if (filtersChanged || value.pre != previous.pre) applyPreamp()
            if (filtersChanged) restoreBands()
        }
    }

    private fun resetMeter() {
        loudness = if (studio.meter && inputAudioFormat.sampleRate > 0)
            IntegratedLoudness(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else null
    }
    private var echoActive = false
    @Volatile
    private var visualizationAudioActive = false

    // Effect states
    private var preampActive = false
    private var preampGainDb = 0.0f

    private var bassBoostActive = false
    private var bassBoostStrength = 0.0f

    var virtualizerActive = false
        private set
    var virtualizerStrength = 0.0f
        private set

    private var reverbActive = false
    private var reverbRoomSize = 0.5f
    private var reverbDamping = 0.5f
    private var reverbMix = 0.3f

    private var chorusActive = false
    private var chorusRate = 1.5f
    private var chorusDepth = 0.5f
    private var chorusMix = 0.5f

    private var flangerActive = false
    private var flangerRate = 0.5f
    private var flangerDepth = 0.7f
    private var flangerFeedback = 0.5f
    private var flangerMix = 0.5f

    private var polyphonyActive = false
    private var polyphonySemitones = 0
    private var polyphonyDetune = 0.0f
    private var polyphonyMix = 0.5f

    private var delayActive = false
    private var delayEffectTime = 0.35f
    private var delayEffectFeedback = 0.4f
    private var delayEffectMix = 0.4f

    private var inputAudioFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var outputAudioFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET

    private var bufferContainer: ByteBuffer = EMPTY_BUFFER
    private var outputBuffer: ByteBuffer = EMPTY_BUFFER

    private var inputEnded = false
    private var echoDelay = 0.0f
    private var echoDecay = 0.0f
    private var isWithFeedBack: Boolean = false

    // EQ Configuration
    private val gainDBArray: IntArray = IntArray(Utils.bandsCenter.size) { 0 }
    private val gainDBAbsArray: FloatArray = FloatArray(Utils.bandsCenter.size) { 1.0f }
    private var Q = Utils.Q
    private var changeDb = false

    // Visualization
    private val fftSize = 512
    private var visPcmBuffer = FloatArray(4096)
    private val visTempArray = FloatArray(fftSize)
    private val visDownsampled = FloatArray(32)
    private var visualFrames = 0L
    internal var blockStart = 0L
        private set
    private var nextSpectrum = 0L
    private var visWritePos = 0
    private var directInputBuffer = EMPTY_BUFFER
    private var currentSampleRate: Int = 44100
    private var bypassFadeInTotal: Int = 0
    private var bypassFadeInPos: Int = 0

    @Volatile
    var bitPerfectMode: Boolean = false
    var gaplessMode: Boolean = true
    var trackEffectMode: Boolean = false
    private var replayGainDb: Float = 0.0f
    private var mixing = false
    @Volatile internal var gainDb = 0f
        private set
    internal fun mixing(active: Boolean) = lock.withLock {
        mixing = active
        if (nativeEqualizerHandle != 0L) {
            setReplayGainNative(nativeEqualizerHandle,if (active) 0f else replayGainDb)
            setPeakNative(nativeEqualizerHandle,studio.peak,studio.release,studio.protection==2 || active,!studio.advanced)
        }
    }
    private var replayGainActive: Boolean = false

    private val lock = ReentrantLock()

    private var pendingFormat: AudioProcessor.AudioFormat? = null
    private var tailBuffer = EMPTY_BUFFER
    private var tailReady = false

    // Media3 may configure the next format before draining the old one.
    // Commit only on flush, so EOS still uses the old handle and frame size.
    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val format = if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
                inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            inputAudioFormat
        } else AudioProcessor.AudioFormat.NOT_SET
        // Keep the valid format ready if the USB preference is revoked mid-stream.
        pendingFormat = format
        return if (bitPerfectMode) AudioProcessor.AudioFormat.NOT_SET else format
    }

    private fun activateFormat(inputAudioFormat: AudioProcessor.AudioFormat) {
        this.inputAudioFormat = inputAudioFormat
        this.outputAudioFormat = inputAudioFormat
        if (inputAudioFormat == AudioProcessor.AudioFormat.NOT_SET) {
            if (nativeEqualizerHandle != 0L) freeNativeEqualizer(nativeEqualizerHandle)
            nativeEqualizerHandle = 0L
            tailBuffer = EMPTY_BUFFER
            return
        }
        this.currentSampleRate = inputAudioFormat.sampleRate
        this.bypassFadeInTotal = (inputAudioFormat.sampleRate * 0.020f).toInt().coerceAtLeast(1)
        this.bypassFadeInPos = 0

        val frameSize = inputAudioFormat.bytesPerFrame
        val initialSize = inputAudioFormat.sampleRate * frameSize / 5
        if (bufferContainer.capacity() < initialSize) {
            bufferContainer = ByteBuffer.allocateDirect(initialSize).order(ByteOrder.nativeOrder())
        }

        val sampleRate = inputAudioFormat.sampleRate.toFloat()
        val channelCount = inputAudioFormat.channelCount

        if (isNativeLoaded) {
            if (nativeEqualizerHandle != 0L) {
                freeNativeEqualizer(nativeEqualizerHandle)
            }
            val allocChannels = maxOf(channelCount, 2)
            val allocBands = maxOf(Utils.bandsCenter.count(), 32)
            nativeEqualizerHandle = initNativeEqualizer(allocChannels, allocBands, sampleRate)
            val tailBytes = drainCapacityNative(nativeEqualizerHandle) * frameSize
            if (tailBuffer.capacity() < tailBytes) {
                tailBuffer = ByteBuffer.allocateDirect(tailBytes).order(ByteOrder.nativeOrder())
            }
            setEqualizerTypeNative(nativeEqualizerHandle, if (studio.enabled) 0 else equalizerType)
            setPeakNative(nativeEqualizerHandle,studio.peak,studio.release,studio.protection==2 || mixing,!studio.advanced)
            applyPreamp()
            setReplayGainNative(nativeEqualizerHandle, if (mixing) 0f else replayGainDb)
            setEchoParamsNative(nativeEqualizerHandle, echoDelay, echoDecay, isWithFeedBack, sampleRate)
            applyBass()
            setVirtualizerNative(nativeEqualizerHandle, virtualizerActive, virtualizerStrength)
            setReverbNative(nativeEqualizerHandle, reverbActive, reverbRoomSize, reverbDamping, reverbMix)
            setChorusNative(nativeEqualizerHandle, chorusActive, chorusRate, chorusDepth, chorusMix)
            setFlangerNative(nativeEqualizerHandle, flangerActive, flangerRate, flangerDepth, flangerFeedback, flangerMix)
            setPolyphonyNative(nativeEqualizerHandle, polyphonyActive, polyphonySemitones, polyphonyDetune, polyphonyMix)
            setDelayNative(nativeEqualizerHandle, delayActive, delayEffectTime, delayEffectFeedback, delayEffectMix)

            if (nativeFftHandle != 0L) {
                freeNativeFft(nativeFftHandle)
            }
            nativeFftHandle = initNativeFft(fftSize)
        }

        visWritePos = 0
        nextSpectrum = 0
        visTempArray.fill(0f)
        restoreBands()
    }

    override fun isActive(): Boolean {
        val active = !bitPerfectMode && (pendingFormat ?: outputAudioFormat) != AudioProcessor.AudioFormat.NOT_SET
        return active
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val rem = inputBuffer.remaining()
        blockStart = visualFrames
        processChunk(inputBuffer, rem)
        visualFrames += outputBuffer.remaining() / inputAudioFormat.bytesPerFrame
        if (inputBuffer.hasRemaining()) {
            inputBuffer.position(inputBuffer.limit())
        }
    }

    private fun processChunk(data: ByteBuffer, length: Int) {
        val resultBuffer = replaceOutputBuffer(length)

        if (bitPerfectMode) {
            resultBuffer.put(data)
            resultBuffer.flip()
            return
        }

        val channelCount = inputAudioFormat.channelCount
        val encoding = if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 1 else 0
        val bytesPerSample = if (encoding == 1) 4 else 2
        val sampleCountTotal = length / bytesPerSample
        val framesCount = sampleCountTotal / channelCount

        val visBuffer: FloatArray?
        val produced: Int
        lock.lock()
        try {
            loudness?.feed(data, encoding == 1)
            val activeNow = mixing || studio.protection==2 || studio.enabled || studio.peak != -1f || studio.rate != 0 || studio.mix != 0 || equalizerActive || echoActive || visualizationAudioActive || preampActive || replayGainActive ||
                    bassBoostActive || virtualizerActive || reverbActive || chorusActive || flangerActive || polyphonyActive || delayActive
            if (!activeNow && (nativeEqualizerHandle == 0L || !hasPendingGainNative(nativeEqualizerHandle))) {
                resultBuffer.put(data)
                resultBuffer.flip()
                applyBypassFadeIn(resultBuffer, length)
                return
            }

            if (changeDb) {
                // Do not wipe IIR/FFT filter buffers mid-stream; updating coefficients in place
                // avoids step discontinuities (audible pops/clicks) when switching tracks or presets.
                changeDb = false
            }

            // Process PCM directly in Native C
            if (visualizationAudioActive && visPcmBuffer.size < framesCount) {
                visPcmBuffer = FloatArray(framesCount)
            }
            visBuffer = if (visualizationAudioActive) visPcmBuffer else null
            val directInput = if (!data.isDirect) {
                if (directInputBuffer.capacity() < length) {
                    directInputBuffer = ByteBuffer.allocateDirect(length + BUFFER_HEADROOM).order(ByteOrder.nativeOrder())
                }
                directInputBuffer.clear()
                val pos = data.position()
                directInputBuffer.put(data)
                data.position(pos)
                directInputBuffer.flip()
                directInputBuffer
            } else {
                data
            }
            produced = if (nativeEqualizerHandle != 0L) {
                processPcmDirectNative(
                    nativeEqualizerHandle,
                    directInput,
                    directInput.position(),
                    resultBuffer,
                    framesCount,
                    channelCount,
                    encoding,
                    studio.enabled || equalizerActive,
                    echoActive,
                    bypassFadeInPos,
                    visBuffer
                )
            } else {
                resultBuffer.put(directInput)
                framesCount
            }
            bypassFadeInPos = (bypassFadeInPos + produced).coerceAtMost(bypassFadeInTotal)
        } finally {
            lock.unlock()
        }
        data.position(data.limit())

        resultBuffer.position(0)
        resultBuffer.limit(produced * inputAudioFormat.bytesPerFrame)

        // Process visualization
        if (visualizationAudioActive && visBuffer != null && produced > 0) {
            processVisualization(visBuffer, minOf(produced, visBuffer.size))
        }
    }

    private fun applyBypassFadeIn(buffer: ByteBuffer, byteLength: Int) {
        if (bypassFadeInPos >= bypassFadeInTotal || byteLength <= 0) return
        val channelCount = inputAudioFormat.channelCount
        if (channelCount <= 0) return
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerFrame = channelCount * (if (isFloat) 4 else 2)
        if (bytesPerFrame <= 0) return
        val frames = byteLength / bytesPerFrame
        val invTotal = 1.0f / bypassFadeInTotal.toFloat()
        for (f in 0 until frames) {
            if (bypassFadeInPos >= bypassFadeInTotal) break
            val ramp = bypassFadeInPos * invTotal
            val frameOffset = f * bytesPerFrame
            for (ch in 0 until channelCount) {
                if (isFloat) {
                    val idx = frameOffset + ch * 4
                    val v = buffer.getFloat(idx)
                    buffer.putFloat(idx, v * ramp)
                } else {
                    val idx = frameOffset + ch * 2
                    val v = buffer.getShort(idx)
                    buffer.putShort(idx, (v * ramp).toInt().toShort())
                }
            }
            bypassFadeInPos++
        }
    }

    private fun replaceOutputBuffer(count: Int): ByteBuffer {
        if (bufferContainer.capacity() < count) {
            val newSize = count + BUFFER_HEADROOM
            bufferContainer = ByteBuffer.allocateDirect(newSize).order(ByteOrder.nativeOrder())
        }
        bufferContainer.clear()
        outputBuffer = bufferContainer
        return outputBuffer
    }

    private fun processVisualization(samples: FloatArray, count: Int) {
        if (nativeFftHandle == 0L) return
        val hop = maxOf(fftSize, currentSampleRate / 25)
        if (nextSpectrum <= blockStart) {
            visWritePos = 0
            nextSpectrum = blockStart + fftSize
        }
        var offset = 0
        while (offset < count) {
            val until = (nextSpectrum - blockStart).toInt()
            val start = maxOf(offset, until - fftSize)
            if (start >= count) break
            offset = minOf(until, count)
            samples.copyInto(visTempArray, visWritePos, start, offset)
            visWritePos += offset - start
            if (offset < until) break
            visWritePos = 0
            processFftAndDownsampleNative(
                nativeFftHandle,
                visTempArray,
                visDownsampled,
                targetSize = 32,
                minDb = -48f,
                needNormalize = true,
                needPositive = false,
                refValue = 18f, // Calibrated dynamic range for real music signals
                tiltFactor = 1.2f, // Equal-loudness acoustic compensation across spectrum
                sampleRate = currentSampleRate
            )
            AudioDataRepository.enqueue(nextSpectrum - fftSize / 2, visDownsampled)
            nextSpectrum += hop
        }
    }

    override fun getOutput(): ByteBuffer {
        if (!outputBuffer.hasRemaining() && tailReady) {
            tailReady = false
            return tailBuffer
        }
        val ret = outputBuffer
        outputBuffer = EMPTY_BUFFER
        return ret
    }

    override fun isEnded(): Boolean {
        return inputEnded && !outputBuffer.hasRemaining() && !tailReady
    }

    @Deprecated("Deprecated in AudioProcessor")
    override fun flush() {
        lock.lock()
        try {
            val changed = pendingFormat?.let { it != inputAudioFormat } ?: false
            if (changed) activateFormat(checkNotNull(pendingFormat))
            pendingFormat = null
            nextSpectrum = 0
            visWritePos = 0
            resetMeter()
            val isNaturalGaplessTransition = !changed && gaplessMode && inputEnded && !trackEffectMode
            tailReady = false
            outputBuffer = EMPTY_BUFFER
            bufferContainer.clear()
            inputEnded = false
            if (isNaturalGaplessTransition) {
                bypassFadeInPos = bypassFadeInTotal
            } else {
                bypassFadeInPos = 0
                if (nativeEqualizerHandle != 0L) {
                    resetNativeEqualizer(nativeEqualizerHandle)
                    resetLimiterNative(nativeEqualizerHandle)
                }
            }
        } finally {
            lock.unlock()
        }
    }

    override fun queueEndOfStream() = lock.withLock {
        if (inputEnded) return@withLock
        inputEnded = true
        if (nativeEqualizerHandle != 0L && tailBuffer.capacity() > 0) {
            tailBuffer.clear()
            val frames = drainNative(
                nativeEqualizerHandle, tailBuffer, inputAudioFormat.channelCount,
                if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 1 else 0,
                studio.enabled || equalizerActive, echoActive,
                gaplessMode && !trackEffectMode && (pendingFormat == null || pendingFormat == inputAudioFormat)
            )
            tailBuffer.limit(frames * inputAudioFormat.bytesPerFrame)
            tailReady = frames > 0
            visualFrames += frames
        }
    }

    @Suppress("DEPRECATION")
    override fun reset() = lock.withLock {
        pendingFormat = null
        tailBuffer = EMPTY_BUFFER
        directInputBuffer = EMPTY_BUFFER
        flush()
        inputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
        outputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
        bufferContainer = EMPTY_BUFFER
        if (nativeEqualizerHandle != 0L) {
            freeNativeEqualizer(nativeEqualizerHandle)
            nativeEqualizerHandle = 0L
        }
        if (nativeFftHandle != 0L) {
            freeNativeFft(nativeFftHandle)
            nativeFftHandle = 0L
        }
    }

    fun isSetActive(): Boolean = equalizerActive

    fun isReplayGainActive(): Boolean = replayGainActive

    fun setEqualizerActive(active: Boolean) {
        if (equalizerActive != active) {
            lock.lock()
            try {
                equalizerActive = active
                if (active) {
                    restoreBands()
                }
            } finally {
                lock.unlock()
            }
        }
    }

    fun setEchoActive(active: Boolean) {
        lock.lock()
        try {
            echoActive = active
        } finally {
            lock.unlock()
        }
    }

    fun setVisualizationAudioActive(active: Boolean) {
        Log.d("VisDebug", "setVisualizationAudioActive: active=$active (was $visualizationAudioActive)")
        visualizationAudioActive = active
        if (!active) AudioDataRepository.clearVisualizationData()
    }

    fun setEqualizerType(type: Int) {
        lock.lock()
        try {
            equalizerType = type
            if (nativeEqualizerHandle != 0L) {
                setEqualizerTypeNative(nativeEqualizerHandle, if (studio.enabled) 0 else type)
            }
        } finally {
            lock.unlock()
        }
    }

    fun getEqualizerType(): Int = equalizerType

    fun setBand(index: Int, value: Int) {
        lock.lock()
        try {
            if (index in gainDBArray.indices) {
                gainDBArray[index] = value
                gainDBAbsArray[index] = 10.0.pow(value.toDouble() / 20.0).toFloat()
                configureBandFilter(index, value)
                changeDb = true
            }
        } finally {
            lock.unlock()
        }
    }

    fun flatBand(): Boolean {
        lock.lock()
        try {
            if (!isSetActive()) return false

            for (i in gainDBArray.indices) {
                gainDBArray[i] = 0
                gainDBAbsArray[i] = 1.0f
                configureBandFilter(i, 0)
            }

            changeDb = true
            return true
        } finally {
            lock.unlock()
        }
    }

    fun setQ(value: Float, needChange: Boolean = true) {
        lock.lock()
        try {
            this.Q = value
            if (needChange) {
                restoreBands()
                changeDb = true
            }
        } finally {
            lock.unlock()
        }
    }

    fun getBandLevels(): IntArray {
        lock.lock()
        try {
            return gainDBArray
        } finally {
            lock.unlock()
        }
    }

    fun setDelayTime(value: Float) {
        echoDelay = value
        updateNativeEcho()
    }

    fun setDecay(value: Float) {
        echoDecay = value
        updateNativeEcho()
    }

    fun setFeedBack(value: Boolean) {
        isWithFeedBack = value
        updateNativeEcho()
    }

    private fun updateNativeEcho() {
        lock.lock()
        try {
            if (nativeEqualizerHandle != 0L && outputAudioFormat.sampleRate > 0) {
                val sampleRate = outputAudioFormat.sampleRate.toFloat()
                setEchoParamsNative(nativeEqualizerHandle, echoDelay, echoDecay, isWithFeedBack, sampleRate)
            }
        } finally {
            lock.unlock()
        }
    }

    private fun restoreBands() {
        val totalBands = maxOf(gainDBArray.size, 32)
        if (studio.enabled) {
            val sr = outputAudioFormat.sampleRate.toFloat()
            if (sr <= 0f || nativeEqualizerHandle == 0L) return
            val leftTarget = if (studio.channelLinked || outputAudioFormat.channelCount > 2) -1 else 0
            for (i in 0 until totalBands) {
                val band = studio.bands.getOrNull(i)?.takeIf { it.on }
                configureBandNative(
                    nativeEqualizerHandle, leftTarget, i,
                    band?.type ?: FILTER_TYPE_PEAK, band?.hz ?: 1000f, sr, band?.q ?: 1f, band?.gain ?: 0f
                )
            }
            if (!studio.channelLinked) {
                val rList = studio.rightBands.ifEmpty { studio.bands }
                for (i in 0 until totalBands) {
                    val band = rList.getOrNull(i)?.takeIf { it.on }
                    configureBandNative(
                        nativeEqualizerHandle, 1, i,
                        band?.type ?: FILTER_TYPE_PEAK, band?.hz ?: 1000f, sr, band?.q ?: 1f, band?.gain ?: 0f
                    )
                }
            }
        } else {
            for (i in gainDBArray.indices) {
                configureBandFilter(i, gainDBArray[i])
            }
            if (outputAudioFormat.sampleRate > 0 && nativeEqualizerHandle != 0L) {
                val sr = outputAudioFormat.sampleRate.toFloat()
                for (i in gainDBArray.size until totalBands) {
                    configureBandNative(nativeEqualizerHandle, -1, i, FILTER_TYPE_PEAK, 0f, sr, 1f, 0f)
                }
            }
        }
    }

    private fun configureBandFilter(index: Int, value: Int) {
        // Cache graphic EQ edits, but never broadcast them over split PEQ.
        if (studio.enabled) return
        if (outputAudioFormat.sampleRate > 0 && nativeEqualizerHandle != 0L) {
            configureBandNative(nativeEqualizerHandle, -1, index, FILTER_TYPE_PEAK,
                Utils.bandsCenter[index], outputAudioFormat.sampleRate.toFloat(), Q,
                if (studio.advanced) value.toFloat() else value.coerceIn(-6,6).toFloat())
        }
    }

    private fun applyBass() {
        // Keep the original slope through 50%, then taper to a +9 dB shelf.
        val level = bassBoostStrength.coerceIn(0f, 1f)
        val strength = if (studio.advanced || level <= .5f) level else .5f + .2f * (level - .5f)
        setBassBoostNative(nativeEqualizerHandle, bassBoostActive, strength)
    }

    fun setBassBoost(enabled: Boolean, strength: Float) {
        lock.lock()
        try {
            bassBoostActive = enabled
            bassBoostStrength = strength
            if (nativeEqualizerHandle != 0L) {
                applyBass()
            }
        } finally {
            lock.unlock()
        }
    }

    fun setVirtualizer(enabled: Boolean, strength: Float) {
        lock.lock()
        try {
            virtualizerActive = enabled
            virtualizerStrength = strength
            if (nativeEqualizerHandle != 0L) {
                setVirtualizerNative(nativeEqualizerHandle, enabled, strength)
            }
        } finally {
            lock.unlock()
        }
    }

    fun setSpatialAudio(enabled: Boolean, strength: Float) = setVirtualizer(enabled, strength)
    fun setSpatialEnabled(enabled: Boolean) = setVirtualizer(enabled, virtualizerStrength)
    fun setSpatialStrength(strength: Int) = setVirtualizer(virtualizerActive, strength / 1000f)

    fun setReverb(enabled: Boolean, roomSize: Float, damping: Float, mix: Float) {
        lock.lock()
        try {
            reverbActive = enabled
            reverbRoomSize = roomSize
            reverbDamping = damping
            reverbMix = mix
            if (nativeEqualizerHandle != 0L) {
                setReverbNative(nativeEqualizerHandle, enabled, roomSize, damping, mix)
            }
        } finally {
            lock.unlock()
        }
    }

    fun setChorus(enabled: Boolean, rate: Float, depth: Float, mix: Float) {
        lock.lock()
        try {
            chorusActive = enabled
            chorusRate = rate
            chorusDepth = depth
            chorusMix = mix
            if (nativeEqualizerHandle != 0L) {
                setChorusNative(nativeEqualizerHandle, enabled, rate, depth, mix)
            }
        } finally {
            lock.unlock()
        }
    }

    fun setFlanger(enabled: Boolean, rate: Float, depth: Float, feedback: Float, mix: Float) {
        lock.lock()
        try {
            flangerActive = enabled
            flangerRate = rate
            flangerDepth = depth
            flangerFeedback = feedback
            flangerMix = mix
            if (nativeEqualizerHandle != 0L) {
                setFlangerNative(nativeEqualizerHandle, enabled, rate, depth, feedback, mix)
            }
        } finally {
            lock.unlock()
        }
    }

    fun setPolyphony(enabled: Boolean, semitones: Int, detuneCents: Float, mix: Float) {
        lock.lock()
        try {
            polyphonyActive = enabled
            polyphonySemitones = semitones
            polyphonyDetune = detuneCents
            polyphonyMix = mix
            if (nativeEqualizerHandle != 0L) {
                setPolyphonyNative(nativeEqualizerHandle, enabled, semitones, detuneCents, mix)
            }
        } finally {
            lock.unlock()
        }
    }

    fun setDelay(enabled: Boolean, delayTime: Float, feedback: Float, mix: Float) {
        lock.lock()
        try {
            delayActive = enabled
            delayEffectTime = delayTime
            delayEffectFeedback = feedback
            delayEffectMix = mix
            if (nativeEqualizerHandle != 0L) {
                setDelayNative(nativeEqualizerHandle, enabled, delayTime, feedback, mix)
            }
        } finally {
            lock.unlock()
        }
    }

    fun setPreamp(enabled: Boolean, gainDb: Float) {
        lock.lock()
        try {
            preampActive = enabled
            preampGainDb = gainDb.coerceIn(-15.0f, 15.0f)
            if (nativeEqualizerHandle != 0L) {
                applyPreamp()
            }
        } finally {
            lock.unlock()
        }
    }

    fun setReplayGain(gainDb: Float) {
        lock.lock()
        try {
            replayGainDb = if (gainDb.isFinite()) gainDb.coerceIn(-24.0f, 15.0f) else 0f
            this.gainDb = replayGainDb
            replayGainActive = kotlin.math.abs(replayGainDb) > 0.01f
            if (nativeEqualizerHandle != 0L) {
                setReplayGainNative(nativeEqualizerHandle, if (mixing) 0f else replayGainDb)
            }
        } finally {
            lock.unlock()
        }
    }

    fun resetLimiter() {
        lock.lock()
        try {
            if (nativeEqualizerHandle != 0L) {
                resetLimiterNative(nativeEqualizerHandle)
            }
        } finally {
            lock.unlock()
        }
    }

    fun getLimiterEnvelope(): Float {
        lock.lock()
        try {
            if (nativeEqualizerHandle != 0L) {
                return getLimiterEnvelopeNative(nativeEqualizerHandle)
            }
            return 1.0f
        } finally {
            lock.unlock()
        }
    }
}