package com.ztftrue.music.play

import org.junit.Assert.*
import org.junit.Test

class SpectrumHistoryTest {
    @Test fun followsPlaybackInsteadOfLatestDecoderBurst() {
        val history = SpectrumHistory()
        val scratch = FloatArray(32)
        repeat(40) { index ->
            scratch.fill(index.toFloat())
            history.push(index * 1920L, scratch)
        }
        assertTrue(history.read(2880, 48000, scratch))
        assertEquals(1.5f, scratch[0], 0.0001f)
        assertEquals(1.5f, scratch.last(), 0.0001f)
        assertFalse(history.read(100000, 48000, scratch))
        history.reset()
        assertFalse(history.read(2880, 48000, scratch))
    }

    @Test fun wrapsWithoutPublishingFutureFrames() {
        val history = SpectrumHistory()
        repeat(200) { i -> history.push(i * 100L, FloatArray(32) { i.toFloat() }) }
        val dest = FloatArray(32)
        assertFalse(history.read(7100, 44100, dest))
        assertTrue(history.read(19850, 44100, dest))
        assertEquals(198.5f, dest[0], 0f)
    }
}
