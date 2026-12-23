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
    private external fun processPcmDirectNative(
        handle: Long,
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        framesCount: Int,
        channelCount: Int,
        encoding: Int,
        eqActive: Boolean,
        echoActive: Boolean,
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
    private val halfFftSize = fftSize / 2
    private val visRingBufferLen = 4096
    private var visRingBuffer = FloatArray(visRingBufferLen)
    private var visWritePos = 0
    private var visPcmBuffer = FloatArray(visRingBufferLen)
    private var visTempArray = FloatArray(fftSize)
    private var nativeFftMagnitudes = FloatArray(halfFftSize)
    private var visDownsampled = FloatArray(32)
    private var lastVisProcessTimeNs = 0L
    private val minVisIntervalNs = 8_000_000L // ~125 FPS throttle for responsive high refresh rate screens
    private var directInputBuffer = EMPTY_BUFFER
    private var currentSampleRate: Int = 44100
    private var bypassFadeInTotal: Int = 0
    private var bypassFadeInPos: Int = 0

    var bitPerfectMode: Boolean = false
    var gaplessMode: Boolean = true
    var trackEffectMode: Boolean = false
    private var replayGainDb: Float = 0.0f
    private var replayGainActive: Boolean = false

    private val lock = ReentrantLock()

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (bitPerfectMode) {
            this.inputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
            this.outputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }

        this.inputAudioFormat = inputAudioFormat
        this.outputAudioFormat = inputAudioFormat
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
            nativeEqualizerHandle = initNativeEqualizer(allocChannels, Utils.bandsCenter.count(), sampleRate)
            setEqualizerTypeNative(nativeEqualizerHandle, equalizerType)
            setPreampNative(nativeEqualizerHandle, preampActive, preampGainDb)
            setReplayGainNative(nativeEqualizerHandle, replayGainDb)
            setEchoParamsNative(nativeEqualizerHandle, echoDelay, echoDecay, isWithFeedBack, sampleRate)
            setBassBoostNative(nativeEqualizerHandle, bassBoostActive, bassBoostStrength)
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

        visTempArray = FloatArray(fftSize)
        visRingBuffer = FloatArray(visRingBufferLen)
        visPcmBuffer = FloatArray(visRingBufferLen)
        nativeFftMagnitudes = FloatArray(halfFftSize)

        restoreBands()
        return outputAudioFormat
    }

    override fun isActive(): Boolean {
        val active = !bitPerfectMode && outputAudioFormat != AudioProcessor.AudioFormat.NOT_SET
        return active
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val rem = inputBuffer.remaining()
        processChunk(inputBuffer, rem)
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

        val needsProcessing = equalizerActive || echoActive || visualizationAudioActive || preampActive ||
                bassBoostActive || virtualizerActive || reverbActive || chorusActive || flangerActive || polyphonyActive || delayActive

        if (!needsProcessing) {
            resultBuffer.put(data)
            resultBuffer.flip()
            applyBypassFadeIn(resultBuffer, length)
            return
        }

        val channelCount = inputAudioFormat.channelCount
        val encoding = if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 1 else 0
        val bytesPerSample = if (encoding == 1) 4 else 2
        val sampleCountTotal = length / bytesPerSample
        val framesCount = sampleCountTotal / channelCount

        val visBuffer: FloatArray?
        val visCount: Int
        lock.lock()
        try {
            val activeNow = equalizerActive || echoActive || visualizationAudioActive || preampActive || replayGainActive ||
                    bassBoostActive || virtualizerActive || reverbActive || chorusActive || flangerActive || polyphonyActive || delayActive
            if (!activeNow) {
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
            } else if (data.position() != 0) {
                data.slice().order(ByteOrder.nativeOrder())
            } else {
                data
            }
            visCount = if (nativeEqualizerHandle != 0L) {
                processPcmDirectNative(
                    nativeEqualizerHandle,
                    directInput,
                    resultBuffer,
                    framesCount,
                    channelCount,
                    encoding,
                    equalizerActive,
                    echoActive,
                    visBuffer
                )
            } else {
                resultBuffer.put(directInput)
                0
            }
            bypassFadeInPos = (bypassFadeInPos + framesCount).coerceAtMost(bypassFadeInTotal)
        } finally {
            lock.unlock()
        }
        data.position(data.limit())

        resultBuffer.position(0)
        resultBuffer.limit(length)

        // Process visualization
        if (visualizationAudioActive && visBuffer != null && visCount > 0) {
            processVisualization(visBuffer, visCount)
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
        for (i in 0 until count) {
            visRingBuffer[visWritePos] = samples[i]
            visWritePos = (visWritePos + 1) and (visRingBufferLen - 1)
        }

        val nowNs = System.nanoTime()
        if (nowNs - lastVisProcessTimeNs < minVisIntervalNs) {
            return
        }
        lastVisProcessTimeNs = nowNs

        var readPos = (visWritePos - fftSize)
        if (readPos < 0) readPos += visRingBufferLen
        for (i in 0 until fftSize) {
            visTempArray[i] = visRingBuffer[readPos]
            readPos = (readPos + 1) and (visRingBufferLen - 1)
        }

        if (nativeFftHandle != 0L) {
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
            AudioDataRepository.postVisualizationData(visDownsampled)
        }
    }

    override fun getOutput(): ByteBuffer {
        val ret = outputBuffer
        outputBuffer = EMPTY_BUFFER
        return ret
    }

    override fun isEnded(): Boolean {
        return inputEnded && !outputBuffer.hasRemaining()
    }

    @Deprecated("Deprecated in AudioProcessor")
    override fun flush() {
        lock.lock()
        try {
            val isNaturalGaplessTransition = gaplessMode && inputEnded && !trackEffectMode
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

    override fun queueEndOfStream() {
        inputEnded = true
    }

    @Suppress("DEPRECATION")
    override fun reset() {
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
    }

    fun setEqualizerType(type: Int) {
        lock.lock()
        try {
            equalizerType = type
            if (nativeEqualizerHandle != 0L) {
                setEqualizerTypeNative(nativeEqualizerHandle, type)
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
        for (i in gainDBArray.indices) {
            configureBandFilter(i, gainDBArray[i])
        }
    }

    private fun configureBandFilter(index: Int, value: Int) {
        if (outputAudioFormat.sampleRate > 0 && nativeEqualizerHandle != 0L) {
            val freq = Utils.bandsCenter[index]
            val rate = outputAudioFormat.sampleRate.toFloat()
            configureBandNative(
                nativeEqualizerHandle,
                -1,
                index,
                FILTER_TYPE_PEAK,
                freq,
                rate,
                Q,
                value.toFloat()
            )
        }
    }

    fun setBassBoost(enabled: Boolean, strength: Float) {
        lock.lock()
        try {
            bassBoostActive = enabled
            bassBoostStrength = strength
            if (nativeEqualizerHandle != 0L) {
                setBassBoostNative(nativeEqualizerHandle, enabled, strength)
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
                setPreampNative(nativeEqualizerHandle, preampActive, preampGainDb)
            }
        } finally {
            lock.unlock()
        }
    }

    fun setReplayGain(gainDb: Float) {
        lock.lock()
        try {
            replayGainDb = gainDb.coerceIn(-24.0f, 15.0f)
            replayGainActive = kotlin.math.abs(replayGainDb) > 0.01f
            if (nativeEqualizerHandle != 0L) {
                setReplayGainNative(nativeEqualizerHandle, replayGainDb)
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