package com.ztftrue.music.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage4BackendAndUacTest {

    @Test
    fun parsesUac1DescriptorWith24BitPackedAndAsyncFeedback() {
        // Minimal synthetic UAC1 Configuration + AudioControl + AudioStreaming (24-bit packed 3B, 44.1/48/96kHz) + ISO OUT + ISO IN feedback
        val desc = byteArrayOf(
            // AudioControl Interface (class 1, subclass 1)
            9, 0x04, 0, 0, 0, 1, 1, 0, 0,
            // CS_INTERFACE AC_HEADER (bcdADC = 0x0100 -> UAC1)
            9, 0x24, 0x01, 0x00, 0x01, 0x1E, 0x00, 1, 1,
            // AudioStreaming Interface alt 0 (zero bandwidth)
            9, 0x04, 1, 0, 0, 1, 2, 0, 0,
            // AudioStreaming Interface alt 1 (2 endpoints)
            9, 0x04, 1, 1, 2, 1, 2, 0, 0,
            // CS_INTERFACE AS_GENERAL
            7, 0x24, 0x01, 0x01, 0x01, 0x01, 0x00,
            // CS_INTERFACE FORMAT_TYPE I (2ch, 3-byte subframe, 24-bit, 3 discrete rates: 44100, 48000, 96000)
            17, 0x24, 0x02, 0x01, 2, 3, 24, 3,
            0x44, 0xAC.toByte(), 0x00, // 44100
            0x80.toByte(), 0xBB.toByte(), 0x00, // 48000
            0x00, 0x77, 0x01, // 96000
            // ISO OUT Endpoint 0x01, attr=0x05 (async iso), mps=582
            7, 0x05, 0x01, 0x05, 0x46, 0x02, 0x01,
            // ISO IN Feedback Endpoint 0x81, attr=0x11, mps=3
            7, 0x05, 0x81.toByte(), 0x11, 0x03, 0x00, 0x01
        )

        val caps = UacDescriptorParser.parse(desc)
        assertEquals(UacVersion.UAC1, caps.uacVersion)
        assertEquals(1, caps.streams.size)
        val s = caps.streams[0]
        assertTrue(s.is24BitPacked)
        assertEquals(2, s.channels)
        assertEquals(listOf(44100, 48000, 96000), s.sampleRates)
        assertEquals(0x01, s.audioEndpointAddress)
        assertEquals(0x81, s.feedbackEndpointAddress)
        assertNotNull(caps.selectBestStream(96000, 2, 24))
    }

    @Test
    fun parsesUac2DescriptorWithClockSourceAnd24In32() {
        val desc = byteArrayOf(
            // AudioControl Interface
            9, 0x04, 0, 0, 0, 1, 1, 0, 0,
            // CS_INTERFACE AC_HEADER (bcdADC = 0x0200 -> UAC2)
            9, 0x24, 0x01, 0x00, 0x02, 0x00, 0x20, 0x00, 0x00,
            // CS_INTERFACE CLOCK_SOURCE (id=0x10)
            8, 0x24, 0x0A, 0x10, 0x03, 0x07, 0x00, 0x00,
            // AudioStreaming Interface alt 1
            9, 0x04, 1, 1, 1, 1, 2, 0, 0,
            // UAC2 AS_GENERAL (len 16, channels=2 at offset 10)
            16, 0x24, 0x01, 0x01, 0x00, 0x01, 0x01, 0x00, 0x00, 0x00, 2, 0x03, 0x00, 0x00, 0x00, 0x00,
            // UAC2 FORMAT_TYPE I (subframe=4 bytes, bitRes=24)
            6, 0x24, 0x02, 0x01, 4, 24,
            // ISO OUT Endpoint 0x02, mps=1024
            7, 0x05, 0x02, 0x05, 0x00, 0x04, 0x01
        )

        val caps = UacDescriptorParser.parse(desc)
        assertEquals(UacVersion.UAC2, caps.uacVersion)
        assertEquals(1, caps.clockSources.size)
        assertEquals(0x10, caps.clockSources[0].clockId)
        assertEquals(1, caps.streams.size)
        assertTrue(caps.streams[0].is24In32)
        assertEquals(0x10, caps.streams[0].clockSourceId)
    }
}
