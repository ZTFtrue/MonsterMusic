package com.ztftrue.music.play

import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.common.Timeline
import com.ztftrue.music.effects.Studio
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ToInt16PcmAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.*
import com.ztftrue.music.effects.EqualizerAudioProcessor
import java.nio.ByteBuffer

// DefaultAudioSink omits its user processor chain on float output. Run DSP once,
// before that split. Keep the original input unconsumed until the sink accepts
// our output, including when AudioTrack only writes a fraction of a buffer.
@UnstableApi
@Suppress("DEPRECATION")
internal open class PcmSink(
    sink: AudioSink,
    private val dsp: EqualizerAudioProcessor,
    private val bypassRequested: () -> Boolean = { false },
    private val allowFade: () -> Boolean = { true },
    private val nextGain: (String?) -> Float = { 0f }
) : ForwardingAudioSink(sink) {
    private val floats = ToFloatPcmAudioProcessor()
    private val shorts = ToInt16PcmAudioProcessor()
    private var converter: AudioProcessor? = null
    private var pending: AudioSink.AudioSinkConfig? = null
    private var input = AudioProcessor.AudioFormat.NOT_SET
    private var output = AudioProcessor.AudioFormat.NOT_SET
    private var buffer = AudioProcessor.EMPTY_BUFFER
    private var stamp = 0L
    private var nextStamp = 0L
    private var delayed = 0L
    private var ended = false
    private var switching = false
    private var rate: RateConverter? = null
    private var flushedRate = false
    private var sourceFloat = false
    private var remainder = 0L
    private var mixer: SharedAudioMixer? = null
    private var offset: Long? = null
    private var boundary = false
    private var received = false
    private var current: AudioSink.AudioSinkConfig? = null
    private var settings = Studio.profile.value
    private var direct = false
    private var allowed = true
    private var skipUs = 0L
    private fun bypass() = direct
    private fun directRequested() = bypassRequested() || Studio.profile.value.protection == 0
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        if (offset != null && offset != outputStreamOffsetUs && received) boundary = true
        offset = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }
    private fun changed(): Boolean {
        val p = Studio.profile.value
        return direct != directRequested() || settings.rate != p.rate || settings.mix != p.mix ||
            settings.fade != p.fade || (settings.fade > 0 && allowed != allowFade())
    }
    private fun submit(samples: ByteBuffer) {
        val mixed = mixer?.push(samples) ?: samples
        if (mixed.hasRemaining()) dsp.queueInput(mixed)
    }
    private fun accountOverlap() {
        val skipped = mixer?.takeSkip() ?: 0
        if (skipped > 0) {
            delayed -= skipped
            skipUs = skipped*1000000L/output.sampleRate
        }
    }
    private fun syncOverlap() {
        if (skipUs != 0L) {
            super.handleDiscontinuity()
            nextStamp += skipUs
            skipUs = 0
        }
    }
    private fun resetTiming() {
        stamp = 0L
        nextStamp = 0L
        delayed = 0L
        remainder = 0L
        skipUs = 0L
    }

    private fun resetRate() {
        rate?.reset()
        flushedRate = false
    }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        if (output != AudioProcessor.AudioFormat.NOT_SET && (!ended || buffer.hasRemaining())) pending = audioSinkConfig
        else activate(audioSinkConfig)
    }

    private fun period(config: AudioSink.AudioSinkConfig): Timeline.Period? {
        val id = config.mediaPeriodId ?: return null
        val index = config.timeline.getIndexOfPeriod(id.periodUid)
        return if (index == C.INDEX_UNSET) null else config.timeline.getPeriod(index,Timeline.Period())
    }

    private fun tooShort(config: AudioSink.AudioSinkConfig): Boolean {
        val duration = period(config)?.durationUs ?: return false
        return duration in 0L until settings.fade*2000000L
    }

    private fun activate(config: AudioSink.AudioSinkConfig) {
        current = config
        received = false
        boundary = false
        settings = Studio.profile.value
        direct = directRequested()
        allowed = allowFade()
        mixer = null
        switching = false
        pending = null
        ended = false
        resetTiming()
        rate?.release()
        rate = null
        resetRate()
        val format = config.format
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) {
            output = AudioProcessor.AudioFormat.NOT_SET
            setSplitSupport(false)
            super.configure(config)
            return
        }
        input = AudioProcessor.AudioFormat(format.sampleRate, format.channelCount, format.pcmEncoding)
        val fade = if (!direct && allowed && !tooShort(config) && format.encoderDelay == 0 && format.encoderPadding == 0 &&
            input.channelCount in 1..2 && input.sampleRate in 8000..192000) settings.fade else 0
        val profile = Studio.profile.value
        val deviceRates = OutputRateStrategy.diagnostics.value.deviceSupportedRates
        val resolution = OutputRateStrategy.resolveTargetRate(
            sourceRate = input.sampleRate,
            mode = profile.rate,
            deviceSupportedRates = deviceRates,
            sinkSupportsRate = { candidate ->
                val testFmt = format.buildUpon().setSampleRate(candidate).build()
                super.supportsFormat(testFmt)
            }
        )
        val target = resolution.appliedOutputRate
        val mix = if (config.outputChannelMapping == null && input.channelCount in listOf(6,8)) profile.mix else 0
        val sinkSupportsRaw = super.supportsFormat(format)
        val canRawPassthrough = direct && target == input.sampleRate && mix == 0 && fade == 0 &&
            !profile.enabled && !dsp.isSetActive() && !dsp.isReplayGainActive() && sinkSupportsRaw

        var passthroughFallbackReason: String? = resolution.fallbackReason
        if (canRawPassthrough) {
            converter = null
            output = input
            sourceFloat = (input.encoding == C.ENCODING_PCM_FLOAT)
        } else {
            if (direct && PcmPassthrough.isRawIntegerPcm(input.encoding) && !sinkSupportsRaw) {
                passthroughFallbackReason = "Output sink does not support raw ${input.encoding} integer passthrough; using high-precision Float/PCM16"
            }
            val processor = if (fade > 0 || Util.isEncodingHighResolutionPcm(input.encoding)) floats else shorts
            val converted = processor.configure(input)
            processor.flush()
            converter = processor.takeIf { it.isActive }
            output = if (converter == null) input else converted
            sourceFloat = output.encoding == C.ENCODING_PCM_FLOAT
        }

        if (!canRawPassthrough && input.sampleRate in 8000..192000 && (target != input.sampleRate || mix != 0)) {
            val stage = RateConverter(input.sampleRate,target,input.channelCount,mix)
            rate = stage
            output = AudioProcessor.AudioFormat(target,stage.outChannels,C.ENCODING_PCM_FLOAT)
        }
        if (fade > 0 && !canRawPassthrough) mixer = SharedAudioMixer(output.channelCount,fade*output.sampleRate).apply { start(dsp.gainDb) }
        dsp.mixing(mixer != null)
        dsp.bitPerfectMode = canRawPassthrough || bypass()
        dsp.configure(output)
        dsp.flush()

        OutputRateStrategy.updateDiagnostics {
            it.copy(
                sourceRate = input.sampleRate,
                requestedMode = profile.rate,
                requestedRate = resolution.requestedRate,
                appliedOutputRate = output.sampleRate,
                verifiedDeviceRate = resolution.verifiedDeviceRate,
                fallbackReason = passthroughFallbackReason,
                passthroughActive = canRawPassthrough,
                passthroughEncoding = output.encoding
            )
        }
        fun scale(n: Int) = ((n.toLong()*output.sampleRate + input.sampleRate/2)/input.sampleRate).toInt()
        val actual = format.buildUpon().setPcmEncoding(output.encoding)
            .setChannelCount(output.channelCount).setSampleRate(output.sampleRate)
            .setEncoderDelay(scale(format.encoderDelay)).setEncoderPadding(scale(format.encoderPadding)).build()
        setSplitSupport(supportsSplitPcm(
            input.sampleRate, input.channelCount, input.bytesPerFrame,
            direct, mixer != null, rate != null
        ))
        super.configure(AudioSink.AudioSinkConfig.Builder(actual)
            .setTimeline(config.timeline).setMediaPeriodId(config.mediaPeriodId)
            .setOutputChannelMapping(config.outputChannelMapping)
            .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride).build())
    }

    private fun write(): Boolean = !buffer.hasRemaining() || super.handleBuffer(buffer, stamp, 1)

    private fun finish(): Boolean {
        if (!write()) return false
        if (!ended && output != AudioProcessor.AudioFormat.NOT_SET) {
            if (!flushedRate && rate != null) {
                flushedRate = true
                val tail = rate!!.process(null,sourceFloat)
                if (tail.hasRemaining()) {
                    submit(tail)
                    accountOverlap()
                    buffer = dsp.output
                    stamp = nextStamp
                    nextStamp += buffer.remaining()/output.bytesPerFrame*1000000L/output.sampleRate
                    if (!write()) return false
                }
            }
            while (mixer?.pending == true) {
                syncOverlap()
                dsp.queueInput(mixer!!.drain())
                buffer = dsp.output
                stamp = nextStamp
                nextStamp += buffer.remaining()/output.bytesPerFrame*1000000L/output.sampleRate
                if (!write()) return false
            }
            syncOverlap()
            ended = true
            dsp.queueEndOfStream()
            stamp = nextStamp
            buffer = dsp.output
        }
        return write()
    }

    private val decoded = DecodedQueue()
    private var supportsSplit = false
    protected open fun onSplitSupportChanged(supported: Boolean) {}

    private fun setSplitSupport(supported: Boolean) {
        if (supportsSplit == supported) return
        supportsSplit = supported
        onSplitSupportChanged(supported)
    }

    protected open fun shortBlocks() = false
    protected open fun splitEnabled() = false
    private var backedUp = false
    private var filling = true
    private val refill = RefillClock()

    private var pauseWriteError: Exception? = null

    // The playback thread cannot perform its scheduled refill while it waits
    // for the fade. Submit already decoded PCM now, up to normal backpressure.
    // pause() cannot report sink errors, so deliver them through render().
    internal fun refillBeforeFade(): Boolean {
        if (!splitEnabled() || decoded.empty || pauseWriteError != null) return false
        try {
            pumpDecoded(beforeFade = true)
        } catch (error: AudioSink.WriteException) {
            pauseWriteError = error
        } catch (error: AudioSink.InitializationException) {
            pauseWriteError = error
        }
        return !decoded.empty && pauseWriteError == null
    }

    // A partial write must retry the same DSP block without processing it twice.
    internal fun pumpDecoded(beforeFade: Boolean = false): Boolean {
        pauseWriteError?.let {
            pauseWriteError = null
            throw it
        }
        if (decoded.empty) return false
        val nowUs = android.os.SystemClock.elapsedRealtimeNanos() / 1000L
        // Codec availability notifications can arrive well before the next write.
        if (!beforeFade && !filling && splitEnabled() && refill.delayUs(nowUs) > 5_000L) return true
        val pendingBytes = buffer.remaining()
        var advanced = false
        backedUp = false
        while (!decoded.empty) {
            val block = decoded.front
            val end = block.limit()
            val offset = block.position() / input.bytesPerFrame
            block.limit(minOf(end, block.position() + input.sampleRate / 50 * input.bytesPerFrame))
            val consumed = try {
                processBlock(block, decoded.timeUs + offset * 1000000L / input.sampleRate, 1)
            } finally {
                block.limit(end)
            }
            if (!consumed) {
                backedUp = true
                break
            }
            advanced = true
            if (!block.hasRemaining()) decoded.pop()
        }
        if (backedUp) {
            // A retry of the same DSP output may accept no bytes. Such a retry
            // must not grant the device another full queue's worth of time.
            val progressed = advanced || buffer.remaining() < pendingBytes
            val completed = android.os.SystemClock.elapsedRealtimeNanos() / 1000L
            refill.retry(nowUs, progressed, completed)
            if (progressed && splitEnabled()) observeWrite(completed)
        } else {
            refill.drained()
        }
        if (decoded.empty && !splitEnabled()) decoded.reset()
        // A full FIFO means the renderer already holds the next packet for
        // retry. Drain to that packet so its first frames can go straight to DSP.
        if (decoded.empty) filling = true
        return !decoded.empty && !filling
    }

    private fun observeWrite(nowUs: Long) {
        val accepted = dsp.blockStart + buffer.position() / output.bytesPerFrame
        refill.observeFull(nowUs, accepted, output.sampleRate)
    }

    internal fun writeDelayUs(defaultUs: Long): Long =
        if (decoded.empty) defaultUs
        else if (!splitEnabled()) 50_000L
        else refill.delayUs(android.os.SystemClock.elapsedRealtimeNanos() / 1000L)

    // Keep the codec buffer until every slice is accepted. A partial write
    // must retry the exact slice even if the editor closes in the meantime.
    private var sliceStart = -1

    private fun writeSlices(data: ByteBuffer, timeUs: Long): Boolean {
        if (sliceStart < 0) sliceStart = data.position()
        val end = data.limit()
        val chunk = (input.sampleRate / 100) * input.bytesPerFrame
        while (data.hasRemaining()) {
            val offset = (data.position() - sliceStart) / input.bytesPerFrame
            data.limit(minOf(end, data.position() + chunk))
            try {
                if (!processBlock(data, timeUs + offset * 1_000_000L / input.sampleRate, 1, queued = true)) {
                    return false
                }
            } finally {
                data.limit(end)
            }
        }
        sliceStart = -1
        return true
    }

    override fun handleBuffer(data: ByteBuffer, timeUs: Long, count: Int): Boolean {
        if (sliceStart >= 0 || (shortBlocks() && (rate != null || mixer != null) &&
                !direct && decoded.empty && !buffer.hasRemaining() && pending == null &&
                !switching && !ended && !boundary && !changed() && count == 1 &&
                input.sampleRate >= 8000 && input.channelCount == 2 && input.bytesPerFrame in 4..8 &&
                data.remaining() > input.sampleRate / 100 * input.bytesPerFrame)) {
            return writeSlices(data, timeUs)
        }
        val eligible = supportsSplit && splitEnabled() && pending == null && !switching &&
            !ended && !boundary && !changed() && data.hasRemaining() && count == 1
        if (!eligible || decoded.empty && buffer.hasRemaining()) {
            if (!decoded.empty) return false
            return processBlock(data, timeUs, count)
        }
        val limit = input.sampleRate * input.bytesPerFrame * 7 / 10
        if (data.remaining() > minOf(limit, 65536)) {
            return decoded.empty && processBlock(data, timeUs, count)
        }
        // The codec still owns this buffer. Process available frames synchronously,
        // copying only the tail that must outlive this call. Never retain its address.
        var queuedTimeUs = timeUs
        if (decoded.empty && data.isDirect && data.order() == java.nio.ByteOrder.nativeOrder()) {
            val start = data.position()
            val end = data.limit()
            val chunk = input.sampleRate / 50 * input.bytesPerFrame
            while (data.hasRemaining()) {
                data.limit(minOf(end, data.position() + chunk))
                val accepted = try {
                    processBlock(data, queuedTimeUs, count, queued = true)
                } finally {
                    data.limit(end)
                }
                if (!accepted) {
                    backedUp = true
                    val completed = android.os.SystemClock.elapsedRealtimeNanos() / 1000L
                    refill.blocked(completed)
                    observeWrite(completed)
                    break
                }
                queuedTimeUs = timeUs + (data.position() - start) / input.bytesPerFrame * 1000000L / input.sampleRate
            }
            if (!data.hasRemaining()) return true
        }
        if (!decoded.offer(data, queuedTimeUs, limit)) {
            filling = false
            return false
        }
        if (!backedUp) pumpDecoded()
        return true
    }

    private fun processBlock(data: ByteBuffer, timeUs: Long, count: Int, queued: Boolean = !decoded.empty): Boolean {
        if (!queued && !buffer.hasRemaining() && !switching && changed() && pending == null) pending = current
        pending?.takeIf { !queued }?.let { config ->
            val old = current?.format
            val new = config.format
            if (!switching && mixer != null && !changed() && !ended && !tooShort(config) &&
                old?.sampleRate == new.sampleRate && old.channelCount == new.channelCount &&
                old.pcmEncoding == new.pcmEncoding && new.encoderDelay == 0 && new.encoderPadding == 0 &&
                current?.outputChannelMapping == config.outputChannelMapping) {
                boundary = boundary || received && current?.mediaPeriodId != config.mediaPeriodId
                pending = null
                current = config
            } else {
                switching = true
                // A seek can be followed by a second configure before any PCM.
                // Draining that empty stream would mark it as a natural EOS and
                // cause the processor to skip the new track's fade-in.
                if (received && !finish()) return false
                activate(config)
            }
        }
        if (output == AudioProcessor.AudioFormat.NOT_SET) return super.handleBuffer(data, timeUs, count)
        if (!buffer.hasRemaining() && data.hasRemaining()) {
            if (boundary) {
                mixer?.let { mix ->
                    val config = current!!
                    val path = period(config)?.let {
                        config.timeline.getWindow(it.windowIndex,Timeline.Window())
                            .mediaItem.mediaMetadata.extras?.getString("PATH")
                    }
                    mix.boundary(nextGain(path))
                }
                boundary = false
            }
            received = true
            syncOverlap()
            val frames = data.remaining() / input.bytesPerFrame
            stamp = timeUs - delayed * 1000000L / output.sampleRate
            val start = data.position()
            val pcm = converter?.let { it.queueInput(data); it.output } ?: data
            val samples = rate?.process(pcm,sourceFloat) ?: pcm
            if (samples.hasRemaining()) submit(samples)
            data.position(start)
            buffer = dsp.output
            val produced = buffer.remaining() / output.bytesPerFrame
            remainder += frames.toLong()*output.sampleRate
            delayed += remainder/input.sampleRate - produced
            remainder %= input.sampleRate
            accountOverlap()
            nextStamp = stamp + produced * 1000000L / output.sampleRate
        }
        if (!write()) return false
        data.position(data.limit())
        return true
    }

    override fun playToEndOfStream() {
        if (decoded.empty && finish()) super.playToEndOfStream()
    }

    override fun hasPendingData() = !decoded.empty || delayed > 0 && !ended || buffer.hasRemaining() || super.hasPendingData()
    override fun isEnded() = !hasPendingData() && super.isEnded()

    override fun flush() {
        sliceStart = -1
        pauseWriteError = null
        decoded.reset()
        refill.reset()
        backedUp = false
        filling = true
        switching = false
        received = false
        boundary = false
        mixer?.reset()
        mixer?.start(dsp.gainDb)
        super.flush()
        AudioDataRepository.clearVisualizationData()
        buffer = AudioProcessor.EMPTY_BUFFER
        resetTiming()
        ended = false
        resetRate()
        converter?.flush()
        dsp.flush()
        pending?.let { activate(it) }
    }

    override fun reset() {
        sliceStart = -1
        pauseWriteError = null
        setSplitSupport(false)
        decoded.reset()
        refill.reset()
        backedUp = false
        filling = true
        switching = false
        received = false
        boundary = false
        ended = false
        pending = null
        buffer = AudioProcessor.EMPTY_BUFFER
        current = null
        offset = null
        mixer = null
        output = AudioProcessor.AudioFormat.NOT_SET
        resetTiming()
        rate?.release()
        rate = null
        converter = null
        floats.reset()
        shorts.reset()
        dsp.reset()
        super.reset()
    }
}
