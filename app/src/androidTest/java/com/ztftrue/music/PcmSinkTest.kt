package com.ztftrue.music

import androidx.media3.common.*
import androidx.media3.common.audio.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import com.ztftrue.music.effects.*
import com.ztftrue.music.play.PcmSink
import java.lang.reflect.Proxy
import java.nio.*
import org.junit.Test
import kotlin.math.*

@UnstableApi
class PcmSinkTest {
    @Test fun directPrefixAndQueuedTailMatchAfterCodecReuse() {
        fun render(stall: Boolean, fade: Boolean = false): ByteArray {
            val result = ByteBuffer.allocate(4096 * 8)
            var calls = 0
            val target = Proxy.newProxyInstance(
                AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)
            ) { _, method, args ->
                when (method.name) {
                    "handleBuffer" -> {
                        val data = args[0] as ByteBuffer
                        if (stall && ++calls == 2) {
                            repeat(32) { result.put(data.get()) }
                            false
                        } else {
                            result.put(data)
                            true
                        }
                    }
                    "supportsFormat", "isEnded" -> true
                    "hasPendingData" -> false
                    else -> null
                }
            } as AudioSink
            val dsp = EqualizerAudioProcessor().apply { setPreamp(true, -6f) }
            val sink = object : PcmSink(target, dsp, allowFade = { false }) {
                override fun splitEnabled() = true
            }
            try {
                sink.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder()
                    .setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_FLOAT)
                    .setSampleRate(48000).setChannelCount(2).build()).build())
                val source = ByteBuffer.allocateDirect(result.capacity() + 16).order(ByteOrder.nativeOrder())
                source.position(16)
                repeat(8192) { source.putFloat((sin(it * .04) * .25).toFloat()) }
                source.position(16)
                check(sink.handleBuffer(source, 0L, 1) && !source.hasRemaining())
                source.clear()
                while (source.hasRemaining()) source.putFloat(Float.NaN)
                if (fade) {
                    sink.refillBeforeFade()
                    sink.refillBeforeFade()
                    sink.pause()
                    sink.play()
                }
                sink.pumpDecoded()
                sink.playToEndOfStream()
                check(result.position() == result.capacity() && sink.isEnded)
                return result.array()
            } finally {
                sink.reset()
            }
        }
        val reference = render(false)
        check(reference.contentEquals(render(true)))
        check(reference.contentEquals(render(true, fade = true)))
    }
    @Test fun decodedBacklogSurvivesPauseAndDrainsBeforeEnd() {
        val stamps = mutableListOf<Long>()
        var writable = false
        var finished = false
        val target = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)
        ) { _, method, args ->
            when (method.name) {
                "handleBuffer" -> {
                    val pcm = args[0] as ByteBuffer
                    if (writable) {
                        stamps.add(args[1] as Long)
                        pcm.position(pcm.limit())
                    }
                    writable
                }
                "supportsFormat" -> true
                "hasPendingData" -> false
                "playToEndOfStream" -> { finished = true; null }
                else -> null
            }
        } as AudioSink
        val sink = object : PcmSink(target, EqualizerAudioProcessor(), allowFade = { false }) {
            override fun splitEnabled() = true
        }
        val config = AudioSink.AudioSinkConfig.Builder(Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_FLOAT)
            .setSampleRate(48000).setChannelCount(2).build()).build()
        fun send(time: Long) {
            val data = ByteBuffer.allocateDirect(1920 * 8).order(ByteOrder.nativeOrder())
            check(sink.handleBuffer(data, time, 1) && !data.hasRemaining())
        }
        try {
            sink.configure(config)
            send(7000000)
            sink.flush()
            send(1000000)
            send(1040000)
            sink.pause()
            sink.play()
            sink.playToEndOfStream()
            check(!finished && sink.hasPendingData())
            writable = true
            sink.pumpDecoded()
            sink.playToEndOfStream()
            check(finished && stamps.first() == 1000000L && stamps.size >= 4)
            check(stamps.zipWithNext().all { (a, b) -> b > a && b - a <= 20001L })
        } finally {
            sink.reset()
        }
    }

    @Test fun pauseKeepsPartialWriteAndSeekDropsItsTimestamp() {
        val stamps = mutableListOf<Long>()
        val target = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)
        ) { _, method, args ->
            when (method.name) {
                "handleBuffer" -> {
                    stamps.add(args[1] as Long)
                    val pcm = args[0] as ByteBuffer
                    pcm.position(minOf(pcm.limit(), pcm.position() + 256))
                    !pcm.hasRemaining()
                }
                "supportsFormat" -> true
                else -> null
            }
        } as AudioSink
        val sink = PcmSink(target, EqualizerAudioProcessor(), allowFade = { false })
        val config = AudioSink.AudioSinkConfig.Builder(Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_FLOAT)
            .setSampleRate(48000).setChannelCount(2).build()).build()
        fun block() = ByteBuffer.allocateDirect(16384).order(ByteOrder.nativeOrder())
        sink.configure(config)
        val first = block()
        check(!sink.handleBuffer(first, 7_000_000L, 1))
        sink.pause()
        sink.play()
        check(!sink.handleBuffer(first, 7_000_000L, 1))
        check(stamps == listOf(7_000_000L, 7_000_000L))
        sink.flush()
        val next = block()
        check(!sink.handleBuffer(next, 500_000L, 1))
        check(stamps.last() == 500_000L)
        sink.reset()
    }

    @Test fun seekThenConfigureRetainsFadeIn() {
        val output = ArrayList<Float>()
        val target = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)
        ) { _, method, args ->
            when (method.name) {
                "handleBuffer" -> {
                    val pcm = args[0] as ByteBuffer
                    while (pcm.hasRemaining()) output.add(pcm.float)
                    true
                }
                "supportsFormat", "isEnded" -> true
                "hasPendingData" -> false
                else -> null
            }
        } as AudioSink
        val dsp = EqualizerAudioProcessor().apply { gaplessMode = true }
        val sink = PcmSink(target, dsp, allowFade = { false })
        val config = AudioSink.AudioSinkConfig.Builder(Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_FLOAT)
            .setSampleRate(48000).setChannelCount(2).build()).build()
        fun submit() {
            val data = ByteBuffer.allocateDirect(4096 * 4).order(ByteOrder.nativeOrder())
            repeat(4096) { data.putFloat(.25f) }
            data.flip()
            check(sink.handleBuffer(data, 0, 1))
        }
        try {
            sink.configure(config)
            submit()
            sink.flush()
            output.clear()
            sink.configure(config)
            submit()
            check(output.size > 1920 && output[0] == 0f && output[1] == 0f)
            check(output.last() > .05f)
        } finally {
            sink.reset()
        }
    }

    @Test fun lowLevelAndBackpressure() {
        for (encoding in listOf(C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT)) {
            val source = ByteBuffer.allocateDirect(4096 * 4).order(ByteOrder.nativeOrder())
            repeat(4096) {
                val x = sin(2 * PI * it / 48) * 10.0.pow(-110.0 / 20)
                when (encoding) {
                    C.ENCODING_PCM_24BIT -> {
                        val n = (x * 8388608).roundToInt()
                        source.put(n.toByte()).put((n shr 8).toByte()).put((n shr 16).toByte())
                    }
                    C.ENCODING_PCM_32BIT -> source.putInt((x * 2147483648.0).roundToInt())
                    else -> source.putFloat(x.toFloat())
                }
            }
            source.flip()
            val old = ToInt16PcmAudioProcessor()
            old.configure(AudioProcessor.AudioFormat(48000,1,encoding))
            old.flush()
            old.queueInput(source.duplicate().order(source.order()))
            val previous = old.output
            var before = 0.0
            previous.position(previous.limit() - 2400 * 2)
            while (previous.hasRemaining()) before += (previous.short / 32768.0).pow(2)
            val values = ArrayList<Float>()
            val target = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
                when (method.name) {
                    "configure" -> {
                        check((args[0] as AudioSink.AudioSinkConfig).format.pcmEncoding == C.ENCODING_PCM_FLOAT)
                        null
                    }
                    "handleBuffer" -> {
                        val buf = args[0] as ByteBuffer
                        repeat(min(37,buf.remaining()/4)) { values.add(buf.float) }
                        !buf.hasRemaining()
                    }
                    "supportsFormat" -> true
                    "hasPendingData" -> false
                    "isEnded" -> true
                    else -> null
                }
            } as AudioSink
            val sink = PcmSink(target, EqualizerAudioProcessor())
            sink.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(encoding).setSampleRate(48000).setChannelCount(1).build()).build())
            var attempts = 0
            while (!sink.handleBuffer(source,0,1)) check(++attempts < 200 && source.position() == 0)
            sink.playToEndOfStream()
            check(values.size == 4096 && sink.isEnded)
            val rms = sqrt(values.takeLast(2400).sumOf { it.toDouble().pow(2) } / 2400)
            android.util.Log.i("PcmCompare","encoding=$encoding beforeRms=${sqrt(before/2400)} afterRms=$rms frames=${values.size}")
            check(rms in 2.1e-6..2.4e-6)
            // Force lookahead, drain it through repeated short writes, and check gain.
            val active = EqualizerAudioProcessor().apply { setPreamp(true, -6f) }
            sink.reset()
            val limited = PcmSink(target, active)
            limited.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(encoding).setSampleRate(48000).setChannelCount(1).build()).build())
            values.clear()
            source.rewind()
            attempts = 0
            while (!limited.handleBuffer(source,0,1)) check(++attempts < 200)
            do {
                limited.playToEndOfStream()
                check(++attempts < 250)
            } while (!limited.isEnded)
            check(values.size == 4096) { "drained ${values.size}" }
            val gain = sqrt(values.takeLast(2400).sumOf { it.toDouble().pow(2) } / 2400) / rms
            android.util.Log.i("PcmCompare","active gain=$gain frames=${values.size}")
            check(gain in 0.47..0.54) { "gain=$gain" }
            limited.reset()
        }
    }

    @Test fun mixedFramesAndCeiling() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val old = Studio.profile.value
        val profile = Profile(fade=1)
        val samples = ArrayList<Float>()
        val target = Proxy.newProxyInstance(AudioSink::class.java.classLoader,arrayOf(AudioSink::class.java)) { _,m,args ->
            when (m.name) {
                "handleBuffer" -> {
                    val b = args[0] as ByteBuffer
                    repeat(min(511,b.remaining()/4)) { samples.add(b.float) }
                    !b.hasRemaining()
                }
                "supportsFormat" -> true
                "hasPendingData" -> false
                "isEnded" -> true
                else -> null
            }
        } as AudioSink
        val dsp = EqualizerAudioProcessor()
        val sink = PcmSink(target,dsp)
        try {
            Studio.update(context,profile)
            dsp.applyStudio(profile)
            sink.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(C.ENCODING_PCM_FLOAT).setSampleRate(48000).setChannelCount(1).build()).build())
            repeat(2) { track ->
                sink.setOutputStreamOffsetUs(track*2000000L)
                repeat(100) { block ->
                    val b = ByteBuffer.allocateDirect(960*4).order(ByteOrder.nativeOrder())
                    repeat(960) { i ->
                        val amp = if (block in 70..74 && track==0) 2.0 else if (track==0) .25 else -.25
                        b.putFloat((amp*sin(2*PI*i/48)).toFloat())
                    }
                    b.flip()
                    var retries = 0
                    while (!sink.handleBuffer(b,track*2000000L+block*20000L,1)) check(++retries<10)
                }
            }
            repeat(500) { if (!sink.isEnded) sink.playToEndOfStream() }
            val peak = samples.maxOf { abs(it) }
            android.util.Log.i("PcmCompare","mixed frames=${samples.size} samplePeak=$peak")
            check(sink.isEnded && samples.size==144000)
            check(peak in 0.7f..0.892f)
            check(abs(samples[48012]-.25f)<.002 && abs(samples[132012]+.25f)<.002)
        } finally {
            sink.reset()
            Studio.update(context,old)
        }
    }
}
