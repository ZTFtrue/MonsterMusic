package com.ztftrue.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.effects.*
import java.nio.*
import kotlin.math.*
import org.junit.Test

@UnstableApi
class StudioAudioTest {
    @Test fun stackedEqLevels() {
        val defaults = com.ztftrue.music.play.manager.AudioEffectManager.createDefaultAuxr()
        for (mode in 0..3) {
            val dsp = EqualizerAudioProcessor()
            val studio = Profile(enabled=mode==3, bands=listOf(Band(hz=80f,gain=3f))).guarded()
            dsp.applyStudio(studio)
            dsp.setBassBoost(true, defaults.bassBoostStrength/1000f)
            dsp.setVirtualizer(true, defaults.virtualizerStrength/1000f)
            dsp.setPolyphony(true, defaults.polyphonySemitones,0f,defaults.polyphonyMix)
            dsp.setEqualizerActive(mode!=0)
            if (mode>=2) dsp.setBand(1,3)
            dsp.configure(AudioProcessor.AudioFormat(48000,2,C.ENCODING_PCM_FLOAT))
            dsp.flush()
            try {
                val pcm = ByteBuffer.allocateDirect(2400*8).order(ByteOrder.nativeOrder())
                var peak = 0.0
                var quiet = 0.0
                var lo = Double.MAX_VALUE
                var hi = 0.0
                repeat(60) { k ->
                    if (k>=20 && k%4==0) {
                        if (mode==3) dsp.applyStudio(studio.copy(enabled=k%8==0))
                        else dsp.setEqualizerActive(mode!=0 && k%8==0)
                    }
                    pcm.clear()
                    val level = if (k<20) .2 else .48
                    repeat(2400) {
                        val mid = level*sin(2*PI*it/600)
                        val side = level*sin(2*PI*it/48)
                        pcm.putFloat((mid+side).toFloat()).putFloat((mid-side).toFloat())
                    }
                    pcm.flip()
                    dsp.queueInput(pcm)
                    val out = dsp.output.order(ByteOrder.nativeOrder())
                    val samples = out.remaining()/4
                    var sum = 0.0
                    while (out.hasRemaining()) {
                        val x = out.float.toDouble()
                        peak = max(peak,abs(x))
                        sum += x*x
                    }
                    if (k==19) quiet = 10*log10(sum/samples)
                    if (k>=32) {
                        lo=min(lo,sum/samples)
                        hi=max(hi,sum/samples)
                    }
                }
                val range = 10*log10(hi/lo)
                android.util.Log.i("StudioSafety","stack mode=$mode rms=$quiet peak=$peak range=$range")
                check(quiet.isFinite() && peak<=.851 && range<5)
                if (mode == 1) check(range < .01) // Flat EQ must match bypass.
            } finally { dsp.reset() }
        }
    }

    @Test fun audibleDefaults() {
        val defaults = com.ztftrue.music.play.manager.AudioEffectManager.createDefaultAuxr()
        check(!defaults.bassBoostEnabled && !defaults.virtualizerEnabled && !defaults.polyphonyEnabled)
        for (legacy in listOf(true, false)) {
            val settings = if (legacy) defaults.copy(bassBoostStrength=0, virtualizerStrength=0,
                polyphonySemitones=0, polyphonyMix=.5f) else defaults
            // Centered bass and an anti-phase carrier isolate mid and side gain.
            for (mode in 0..3) {
                val dsp = EqualizerAudioProcessor()
                dsp.applyStudio(Profile().guarded())
                dsp.configure(AudioProcessor.AudioFormat(48000,2,C.ENCODING_PCM_FLOAT))
                dsp.flush()
                try {
                    var peak = 0.0
                    var step = 0.0
                    var last = 0.0
                    var low = Double.MAX_VALUE
                    var high = 0.0
                    var a = 0.0
                    var b = 0.0
                    var n = 0
                    var energy = 0.0
                    var power = 0.0
                    val hz = listOf(80,1000,500,1000)[mode]
                    val pcm = ByteBuffer.allocateDirect(2400*8).order(ByteOrder.nativeOrder())
                    repeat(60) { k ->
                        if (k==0 || mode==3 && k%4==0) {
                            val on = k%8==0
                            if (mode==0 || mode==3) dsp.setBassBoost(on,settings.bassBoostStrength/1000f)
                            if (mode==1 || mode==3) dsp.setVirtualizer(on,settings.virtualizerStrength/1000f)
                            if (mode>=2) dsp.setPolyphony(on,settings.polyphonySemitones,0f,settings.polyphonyMix)
                        }
                        pcm.clear()
                        val level = if (mode==3) .48 else .2
                        repeat(2400) {
                            val mid = level*sin(2*PI*it/600)
                            val side = level*sin(2*PI*it/48)
                            pcm.putFloat((mid+side).toFloat()).putFloat((mid-side).toFloat())
                        }
                        pcm.flip()
                        dsp.queueInput(pcm)
                        val out = dsp.output.order(ByteOrder.nativeOrder())
                        while (out.hasRemaining()) {
                            val l = out.float.toDouble()
                            val r = out.float.toDouble()
                            peak = max(peak,max(abs(l),abs(r)))
                            step = max(step,abs(l-last))
                            last=l
                            if (k<10) continue
                            val x = if (mode==0) (l+r)/2 else (l-r)/2
                            val phase = 2*PI*hz*n/48000
                            power += x*x
                            a += x*cos(phase)
                            b += x*sin(phase)
                            n++
                            energy += (l*l+r*r)/2
                            if (n%2400==0) {
                                low=min(low,energy)
                                high=max(high,energy)
                                energy=0.0
                            }
                        }
                    }
                    val db = 20*log10(max(1e-9,2*hypot(a,b)/n/.2))
                    val range = 10*log10(high/low)
                    // Only the unmodulated mid/side probes have a single expected tone.
                    if (mode < 2) {
                        val residual = 10*log10(max(1e-15,1-2*(a*a+b*b)/(n*power)))
                        android.util.Log.i("StudioSafety","residual legacy=$legacy mode=$mode db=$residual")
                        check(residual < -65)
                    }
                    android.util.Log.i("StudioSafety","defaults legacy=$legacy mode=$mode db=$db peak=$peak step=$step range=$range")
                    check(n>0 && peak<=.851 && step<.16 && range<4)
                    if (!legacy) when(mode) {
                        0,1 -> check(db in 1.0..5.0)
                        2 -> check(db in -9.3..-8.9)
                    }
                } finally { dsp.reset() }
            }
        }
    }
    @Test fun defaultDelayStereoTaps() = checkStereoTaps(.4f, -3.6f..-3.4f)
    @Test fun equalDelayStereoTaps() = checkStereoTaps(.5f, -0.01f..0.01f)

    private fun checkStereoTaps(mix: Float, expected: ClosedFloatingPointRange<Float>) {
        val dsp = EqualizerAudioProcessor()
        dsp.applyStudio(Profile().guarded())
        dsp.configure(AudioProcessor.AudioFormat(48000,2,C.ENCODING_PCM_FLOAT))
        dsp.flush()
        try {
            dsp.setDelay(true,.35f,.4f,mix)
            val pcm = ByteBuffer.allocateDirect(42000*8).order(ByteOrder.nativeOrder())
            pcm.putFloat(4800*8,.25f)
            pcm.putFloat(4800*8+4,.25f)
            dsp.queueInput(pcm)
            val out = dsp.output.order(ByteOrder.nativeOrder())
            val dry = (0 until out.remaining()/8).first { out.getFloat(it*8) > .1f }
            val first = out.getFloat((dry+16800)*8)
            val right = out.getFloat((dry+17760)*8+4)
            val second = out.getFloat((dry+33600)*8)
            val db = 20*log10(first/out.getFloat(dry*8))
            android.util.Log.i("StudioSafety","Delay first=$first right=$right ratio=$db dB repeat=${second/first}")
            check(db in expected && abs(right-first)<.0001f && abs(second/first-.4f)<.001f)
        } finally { dsp.reset() }
    }

    @Test fun toggleEqWithStackedEffects() {
        val dsp = EqualizerAudioProcessor()
        val safe = Profile(bands=listOf(Band(hz=1000f,gain=6f))).guarded()
        dsp.applyStudio(safe)
        dsp.setEqualizerActive(true)
        dsp.setBand(4,13)
        dsp.setBassBoost(true,1f)
        dsp.setVirtualizer(true,1f)
        dsp.setReverb(true,.8f,.5f,1f)
        dsp.setChorus(true,1f,.7f,1f)
        dsp.setDelay(true,.12f,.7f,1f)
        dsp.configure(AudioProcessor.AudioFormat(48000,2,C.ENCODING_PCM_FLOAT))
        dsp.flush()
        var peak = 0f
        var jump = 0f
        var prev = 0f
        try {
            repeat(400) { k ->
                if (k%2==0) dsp.applyStudio(safe.copy(enabled=k%4==0))
                if (k%50==0) dsp.setEqualizerType((k/50)%2)
                val b = ByteBuffer.allocateDirect(480*8).order(ByteOrder.nativeOrder())
                repeat(480) {
                    val bass = .4*sin(PI*(480*k+it)/400)
                    val mid = .55*sin(PI*it/24)
                    b.putFloat((bass+mid).toFloat()).putFloat((bass-mid).toFloat())
                }
                b.flip()
                dsp.queueInput(b)
                val out=dsp.output
                while (out.hasRemaining()) {
                    val x=out.float
                    val y=out.float
                    peak=max(peak,max(abs(x),abs(y)))
                    jump=max(jump,abs(x-prev))
                    prev=x
                }
            }
            android.util.Log.i("StudioSafety","200 EQ switches peak=$peak maxStep=$jump")
            check(peak in 0.1f..0.86f && jump<.18f)
        } finally { dsp.reset() }
    }

    @Test fun graphicAndParametricAreExclusive() {
        for (type in 0..1) {
            val dsp = EqualizerAudioProcessor()
            val safe = Profile().guarded()
            dsp.applyStudio(safe)
            dsp.setEqualizerActive(true)
            dsp.setEqualizerType(type)
            dsp.setBand(7,-12) // 12 kHz, above the old 1 kHz padding
            dsp.configure(AudioProcessor.AudioFormat(48000,2,C.ENCODING_PCM_FLOAT))
            dsp.flush()
            fun level(): Double {
                val b = ByteBuffer.allocateDirect(24000*8).order(ByteOrder.nativeOrder())
                repeat(24000) {
                    val v = (.15*sin(PI*it/2)).toFloat()
                    b.putFloat(v).putFloat(v)
                }
                b.flip()
                dsp.queueInput(b)
                val out = dsp.output
                out.position(out.limit()-4800*8)
                var sum = 0.0
                while (out.hasRemaining()) sum += out.float.toDouble().pow(2)
                return 10*log10(sum/9600/(.15*.15/2))
            }
            try {
                val graphic = level()
                dsp.applyStudio(safe.copy(enabled=true,bands=listOf(Band(hz=12000f,gain=-3f))))
                val parametric = level()
                dsp.setBand(7,-4)
                val afterEdit = level()
                dsp.applyStudio(safe)
                val restored = level()
                android.util.Log.i("StudioSafety","type=$type dB graphic=$graphic peq=$parametric edited=$afterEdit restored=$restored")
                check(abs(graphic+6)<.3 && abs(parametric+3)<.1 && abs(afterEdit-parametric)<.01 && abs(restored+4)<.3)
            } finally { dsp.reset() }
        }
    }

    @Test fun masterGainSurvivesPeqToggle() {
        val dsp = EqualizerAudioProcessor()
        val p = Profile().guarded()
        dsp.applyStudio(p)
        dsp.setPreamp(true,15f)
        dsp.configure(AudioProcessor.AudioFormat(48000,1,C.ENCODING_PCM_FLOAT))
        dsp.flush()
        val levels = listOf(false,true,false).map { enabled ->
            dsp.applyStudio(p.copy(enabled=enabled))
            val b = ByteBuffer.allocateDirect(24000*4).order(ByteOrder.nativeOrder())
            repeat(24000) { b.putFloat((.1*sin(2*PI*it/48)).toFloat()) }
            b.flip()
            dsp.queueInput(b)
            val out = dsp.output
            out.position(out.limit()-4800*4)
            var sum = 0.0
            while (out.hasRemaining()) sum += out.float.toDouble().pow(2)
            10*log10(sum/4800/.005)
        }
        dsp.reset()
        android.util.Log.i("StudioSafety","master dB off/on/off=$levels")
        check(levels.all { abs(it-3.0)<.01 })
    }

    @Test fun rapidEditsAndSplitIsolation() {
        val dsp = EqualizerAudioProcessor()
        val profile = Profile(enabled=true,pre=15f,protection=0,
            bands=List(8) { Band(gain=24f) }, channelLinked=false,
            rightBands=listOf(Band(gain=-6f))).guarded()
        check(Profile.decode(profile.copy(advanced=true).encode()).advanced)
        dsp.applyStudio(profile)
        dsp.configure(AudioProcessor.AudioFormat(48000,2,C.ENCODING_PCM_FLOAT))
        dsp.flush()
        var peak = 0f
        var step = 0f
        var last = 0f
        var l = 0.0
        var r = 0.0
        repeat(240) { k ->
            if (k < 100) dsp.applyStudio(profile.copy(enabled=k%2==0))
            if (k == 100) dsp.applyStudio(profile)
            if (k >= 110) dsp.setBand(0,if (k%2==0) 12 else -12)
            val b = ByteBuffer.allocateDirect(480*8).order(ByteOrder.nativeOrder())
            repeat(480) {
                val v = ((if (k<100) 1.0 else .15)*sin(2*PI*it/48)).toFloat()
                b.putFloat(v).putFloat(v)
            }
            b.flip()
            dsp.queueInput(b)
            val out = dsp.output
            while (out.hasRemaining()) {
                val x = out.float
                val y = out.float
                check(x.isFinite() && y.isFinite())
                peak=max(peak,max(abs(x),abs(y)))
                step=max(step,abs(x-last))
                last=x
                if (k>=220) { l+=x*x; r+=y*y }
            }
        }
        dsp.reset()
        val separation = 10*log10(l/r)
        android.util.Log.i("StudioSafety","peak=$peak maxStep=$step splitDb=$separation")
        check(peak in 0.7f..0.86f && step<.18f && separation in 11.8..12.2)
    }

    @Test fun responseAndLimiter() {
        val dsp = EqualizerAudioProcessor()
        val p = Profile(enabled=true,bands=listOf(Band(3,2000f,1f,-6f)), meter=true)
        check(Profile.decode(p.encode()) == p)
        val curve = Studio.response(floatArrayOf(3f,2000f,1f,-6f),48000)
        check(abs(curve[133]+6)<.02)
        dsp.applyStudio(p)
        dsp.configure(AudioProcessor.AudioFormat(48000,1,C.ENCODING_PCM_FLOAT))
        dsp.flush()
        fun tone(amp: Double): Double {
            val inBuffer = ByteBuffer.allocateDirect(48000*4).order(ByteOrder.nativeOrder())
            repeat(48000) { inBuffer.putFloat((amp*sin(2*PI*it/24)).toFloat()) }
            inBuffer.flip()
            dsp.queueInput(inBuffer)
            val data = dsp.output
            data.position(data.limit()-24000*4)
            var power = 0.0
            while (data.hasRemaining()) power += data.float.toDouble().pow(2)
            return 20*log10(sqrt(2*power/24000))
        }
        val cut = tone(.1)
        check(abs(cut+26)<.08) { "cut=$cut" }
        val level = dsp.loudness!!.lufs
        dsp.applyStudio(Profile(peak=-6f))
        dsp.flush()
        val limited = tone(1.0)
        android.util.Log.i("PcmCompare","PEQ cut=${cut+20} LUFS=$level ceiling=-6 output=$limited")
        check(limited in -6.6..-5.99)
        dsp.applyStudio(Profile(protection=1))
        dsp.flush()
        val auto = tone(1.0)
        dsp.applyStudio(Profile(protection=2))
        dsp.flush()
        val always = tone(1.0)
        android.util.Log.i("PcmCompare","flat auto=$auto always=$always dB")
        check(abs(auto)<.01 && always in -1.7..-.99)
        dsp.reset()
    }
}
