package com.ztftrue.music.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class Stage3EqAndLoudnessTest {

    @Test
    fun parsesAllSupportedEqFormatsAndRoundTrips() {
        val apo = """
            # Comment
            Preamp: -4.5 dB
            Filter 1: ON PK Fc 1000 Hz Gain 4.5 dB Q 1.41
            Filter 2: ON LSC Fc 120 Hz Gain 3.0 dB Q 0.71
            Filter 3: OFF HSC Fc 8000 Hz Gain -2.0 dB Q 0.71
        """.trimIndent()
        val rApo = EqPresetParser.parse(apo)
        assertEquals(EqPresetFormat.APO_AUTOEQ, rApo.format)
        assertEquals(3, rApo.profile.bands.size)
        assertEquals(-4.5f, rApo.profile.pre, 0.01f)
        val exportedApo = EqPresetParser.exportToApo(rApo.profile)
        val reApo = EqPresetParser.parse(exportedApo)
        assertEquals(rApo.profile.bands.size, reApo.profile.bands.size)

        val graphic = "GraphicEQ: 25 -2.0; 50 0.0; 100 3.0; 200 1.5; 500 0.0; 1000 -1.5; 2000 0.0; 4000 2.0; 8000 3.0; 16000 1.0"
        val rGraphic = EqPresetParser.parse(graphic)
        assertEquals(EqPresetFormat.GRAPHIC_EQ, rGraphic.format)
        assertEquals(10, rGraphic.profile.bands.size)

        val wavelet = "GraphicEQ: 31.5 2.0; 63 1.0; 125 0.0; 250 -1.0; 500 0.0; 1000 2.0; 2000 3.0; 4000 1.5; 8000 0.5; 16000 0.0"
        val rWavelet = EqPresetParser.parse(wavelet)
        assertEquals(10, rWavelet.profile.bands.size)

        val csv = """
            frequency,gain,q,type,enabled
            100;3.0;1.41;PK;true
            4000;-2.5;2.0;PK;1
        """.trimIndent()
        val rCsv = EqPresetParser.parse(csv)
        assertEquals(EqPresetFormat.CSV, rCsv.format)
        assertEquals(2, rCsv.profile.bands.size)
        val reCsv = EqPresetParser.parse(EqPresetParser.exportToCsv(rCsv.profile))
        assertEquals(2, reCsv.profile.bands.size)

        val poweramp = """{"name":"Test","preamp":-3.0,"bands":[{"frequency":1000,"gain":3.0,"q":1.2,"type":"PK","enabled":true}]}"""
        val rPoweramp = EqPresetParser.parse(poweramp)
        assertEquals(EqPresetFormat.POWERAMP, rPoweramp.format)
        assertEquals(-3.0f, rPoweramp.profile.pre, 0.01f)
        assertEquals(1, rPoweramp.profile.bands.size)
    }

    @Test
    fun reportsLineNumberOnMalformedPresetAndSupports20To32Bands() {
        val badApo = "Preamp: -2.0 dB\nFilter 1: ON PK Fc 99999 Hz Gain 3.0 dB Q 1.0"
        val err = runCatching { EqPresetParser.parse(badApo) }.exceptionOrNull() as? EqParseException
        assertNotNull(err)
        assertEquals(2, err!!.lineNumber)

        val bands20 = List(20) { i -> Band(3, 40f + i * 500f, 1.4f, if (i % 2 == 0) 2f else -1f, true) }
        val bands32 = List(32) { i -> Band(3, 30f + i * 400f, 1.4f, 1f, true) }
        val p20 = Profile(enabled = true, bands = bands20, channelLinked = false, rightBands = bands20.reversed())
        val p32 = Profile(enabled = true, bands = bands32)
        assertEquals(20, p20.bands.size)
        assertEquals(20, p20.rightBands.size)
        assertEquals(32, p32.bands.size)

        val suggested = EqPresetParser.computeSuggestedPreampDb(listOf(Band(3, 3000f, 1.4f, 7f, true)), 48000)
        assertTrue(suggested < -5.5f)
    }

    @Test
    fun lufsMomentaryShortTermLraAndTruePeak() {
        val rate = 48000
        val meter = IntegratedLoudness(rate, 2)
        val buf = ByteBuffer.allocate(rate * 2 * 4).order(ByteOrder.nativeOrder())

        // 4 seconds at -20 dBFS, then 4 seconds at -10 dBFS -> LRA ~ 10 LU
        for (sec in 0 until 8) {
            buf.clear()
            val amp = if (sec < 4) 0.1 else 0.316227766
            for (i in 0 until rate) {
                val s = (amp * sin(2.0 * PI * 1000.0 * i / rate)).toFloat()
                buf.putFloat(s)
                buf.putFloat(s)
            }
            buf.flip()
            val posBefore = buf.position()
            meter.feed(buf, true)
            assertEquals(posBefore, buf.position()) // Must not mutate input buffer position or samples
        }

        assertTrue(meter.momentaryLufs.isFinite())
        assertTrue(meter.shortTermLufs.isFinite())
        assertTrue(meter.lufs.isFinite())
        assertTrue("Expected LRA around 10 LU, got ${meter.lra}", abs(meter.lra - 10.0) < 2.0)
        assertTrue(meter.truePeakDb >= meter.samplePeakDb - 0.01)

        meter.reset()
        assertEquals(Double.NEGATIVE_INFINITY, meter.lufs, 0.0)
        assertEquals(0.0, meter.lra, 0.0)
    }
}
