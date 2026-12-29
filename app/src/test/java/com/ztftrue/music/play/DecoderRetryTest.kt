package com.ztftrue.music.play

import org.junit.Assert.*
import org.junit.Test

class DecoderRetryTest {
    @Test fun retryIsScopedToOneItemAndPreservesPause() {
        val retry = DecoderRetry()
        assertNull(retry.begin("video/avc", 3, 200, true))
        assertEquals(DecoderRetry.Resume(3, 200, false), retry.begin("audio/flac", 3, 200, false))
        assertTrue(retry.skipPlatform("audio/flac", false))
        assertFalse(retry.skipPlatform("audio/flac", true))
        assertFalse(retry.skipPlatform("audio/mpeg", false))
        assertNull(retry.begin("audio/flac", 3, 205, false))
        retry.reset()
        assertFalse(retry.skipPlatform("audio/flac", false))
        assertEquals(DecoderRetry.Resume(4, 0, true), retry.begin("audio/flac", 4, -1, true))
    }
}
