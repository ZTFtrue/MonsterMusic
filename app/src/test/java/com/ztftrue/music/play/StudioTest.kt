package com.ztftrue.music.play

import com.ztftrue.music.effects.*
import java.nio.*
import kotlin.math.*
import org.junit.Test

class StudioTest {
    @Test fun safeProfileLimitsBothChannelsAndPreservesExpertControls() {
        val source = Profile(enabled=true, pre=15f, protection=0, peak=-12f, release=60f,
            bands=List(32) { Band(q=30f,gain=24f) }, channelLinked=false,
            rightBands=listOf(Band(gain=-24f),Band(gain=-24f),Band(type=0,q=30f)))
        val p = source.guarded()
        check(p.protection==2 && p.pre==0f && p.peak == -1f && p.release==120f)
        check(p.bands.sumOf { it.gain.toDouble() } == 6.0 && p.bands.all { it.q<=2f })
        check(p.rightBands.sumOf { it.gain.toDouble() } == -6.0 && !p.rightBands.last().on)
        check(p.guarded()==p && source.copy(advanced=true).guarded()==source.copy(advanced=true))
    }

    @Test fun autoEqIsAtomic() {
        val file = """Preamp: -5.4 dB
Filter 1: ON LSC Fc 105 Hz Gain 5.5 dB Q 0.71
Filter 2: ON PK Fc 1632 Hz Gain -2.2 dB Q 3.23
Filter 3: OFF HSC Fc 10000 Hz Gain 1 dB Q 0.71"""
        val p = Profile().importEq(file)
        check(p.pre == -5.4f && p.bands[0].type == 5 && !p.bands[2].on)
        check(runCatching { p.importEq(file.replace("3.23","0")) }.isFailure)
        check(runCatching { p.importEq(file.repeat(5)) }.isFailure)
    }
    @Test fun gatedLoudness() {
        val meter = IntegratedLoudness(48000,1)
        val b = ByteBuffer.allocate(48000*4).order(ByteOrder.nativeOrder())
        repeat(48000) { b.putFloat((.1*sin(2*PI*it/48)).toFloat()) }
        b.flip()
        repeat(4) { meter.feed(b,true) }
        println("1 kHz -20 dBFS mono: ${meter.lufs} LUFS")
        check(abs(meter.lufs+23.0) < .08)
        val zero = ByteBuffer.allocate(48000*4)
        repeat(10) { meter.feed(zero,true) }
        check(abs(meter.lufs+23.0)<.3)
    }
    private fun convert(rate: Int, target: Int, tone: Int, block: Int): FloatArray {
        val r = RateConverter(rate,target,1,0)
        val data = ByteBuffer.allocate(block*4).order(ByteOrder.nativeOrder())
        val out = FloatArray(target)
        var n = 0
        fun collect(b: ByteBuffer) { while (b.hasRemaining()) out[n++] = b.float }
        for (i in 0 until rate step block) {
            data.clear()
            repeat(min(rate-i,block)) { data.putFloat(sin(2*PI*tone*(it+i)/rate).toFloat()) }
            data.flip()
            collect(r.process(data,true))
        }
        collect(r.process(null,true))
        check(n==target)
        return out
    }
    @Test fun sincRate() {
        val x = convert(44100,48000,1000,127)
        check(x.contentEquals(convert(44100,48000,1000,8192)))
        val stop = convert(96000,48000,30000,257)
        val pass = convert(96000,48000,1000,257)
        fun rms(a: FloatArray) = sqrt((512 until 47488).sumOf { a[it].toDouble().pow(2) } /46976)
        val attenuation = 20*log10(rms(stop)/rms(pass))
        println("96k to 48k 1kHz RMS=${rms(pass)} 30kHz rejection=$attenuation dB")
        check(abs(rms(pass)-.7071)<.001 && attenuation < -75)
    }
    @Test fun matrices() {
        for (channels in listOf(6,8)) {
            fun mix(ch: Int,mode: Int): Float {
                val b = ByteBuffer.allocate(channels*4).order(ByteOrder.nativeOrder())
                b.putFloat(ch*4,1f)
                val out = RateConverter(48000,48000,channels,mode).process(b,true)
                val l = out.float
                val r = out.float
                check(if (ch == 2) l==r else r==0f)
                return l
            }
            check(mix(3,1)==0f && mix(2,2)>mix(2,1) && mix(0,1)>0)
        }
    }
}
