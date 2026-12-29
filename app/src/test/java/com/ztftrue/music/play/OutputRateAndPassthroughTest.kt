package com.ztftrue.music.play

import androidx.media3.common.C
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

class OutputRateAndPassthroughTest {

    @Test
    fun rateStrategyCoversAllModesAndFamilyMatching() {
        val device48Family = listOf(48000, 96000, 192000)
        val matchSrc = OutputRateStrategy.resolveTargetRate(
            sourceRate = 44100,
            mode = OutputRateStrategy.RATE_MATCH_SOURCE,
            deviceSupportedRates = device48Family
        )
        assertEquals(48000, matchSrc.appliedOutputRate)
        assertNotNull(matchSrc.fallbackReason)

        val matchBoth = OutputRateStrategy.resolveTargetRate(
            sourceRate = 96000,
            mode = OutputRateStrategy.RATE_MATCH_SOURCE,
            deviceSupportedRates = listOf(44100, 48000, 96000)
        )
        assertEquals(96000, matchBoth.appliedOutputRate)
        assertNull(matchBoth.fallbackReason)

        val matchDevice = OutputRateStrategy.resolveTargetRate(
            sourceRate = 44100,
            mode = OutputRateStrategy.RATE_MATCH_DEVICE,
            deviceSupportedRates = listOf(44100, 48000, 88200, 96000)
        )
        assertEquals(44100, matchDevice.appliedOutputRate)

        for (fixed in OutputRateStrategy.FIXED_RATES) {
            val res = OutputRateStrategy.resolveTargetRate(
                sourceRate = 44100,
                mode = fixed,
                deviceSupportedRates = OutputRateStrategy.FIXED_RATES
            )
            assertEquals(fixed, res.appliedOutputRate)
            assertNull(res.fallbackReason)
        }
    }

    @Test
    fun rawIntegerPassthroughZeroDiffAcrossFormatsAndUnalignedChunks() {
        val encodings = listOf(
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT
        )
        val rng = Random(42)

        for (encoding in encodings) {
            val bps = PcmPassthrough.bytesPerSample(encoding)
            val channels = 6 // multichannel interleaved
            val frames = 128
            val totalBytes = frames * channels * bps
            val srcBytes = ByteArray(totalBytes)

            val buf = ByteBuffer.wrap(srcBytes).order(ByteOrder.LITTLE_ENDIAN)
            // Edge values: min, max, zero, +/-1 LSB, then random
            val minVal = when (encoding) {
                C.ENCODING_PCM_16BIT -> Short.MIN_VALUE.toInt()
                C.ENCODING_PCM_24BIT -> -(1 shl 23)
                else -> Int.MIN_VALUE
            }
            val maxVal = when (encoding) {
                C.ENCODING_PCM_16BIT -> Short.MAX_VALUE.toInt()
                C.ENCODING_PCM_24BIT -> (1 shl 23) - 1
                else -> Int.MAX_VALUE
            }
            val edges = intArrayOf(minVal, maxVal, 0, 1, -1, 0x123456 and maxVal)
            for (f in 0 until frames) {
                for (c in 0 until channels) {
                    val idx = f * channels + c
                    val sample = if (idx < edges.size) edges[idx] else rng.nextInt()
                    val masked = when (encoding) {
                        C.ENCODING_PCM_16BIT -> sample.toShort().toInt()
                        C.ENCODING_PCM_24BIT -> (sample shl 8) shr 8
                        else -> sample
                    }
                    PcmPassthrough.packInt32ToBuffer(buf, masked, encoding)
                }
            }

            // Verify sign-extension / LSB round-trip
            buf.flip()
            assertEquals(minVal, PcmPassthrough.unpackSampleToInt32(buf, 0, encoding))
            assertEquals(maxVal, PcmPassthrough.unpackSampleToInt32(buf, bps, encoding))
            assertEquals(0, PcmPassthrough.unpackSampleToInt32(buf, bps * 2, encoding))
            assertEquals(1, PcmPassthrough.unpackSampleToInt32(buf, bps * 3, encoding))
            assertEquals(-1, PcmPassthrough.unpackSampleToInt32(buf, bps * 4, encoding))

            // Feed unaligned byte chunks (e.g. 7 bytes at a time) with leftover carryover
            val outBytes = ByteArray(totalBytes)
            var outPos = 0
            var pos = 0
            val carry = ByteBuffer.allocate(totalBytes)
            val reusable = ByteBuffer.allocateDirect(4096).order(ByteOrder.LITTLE_ENDIAN)
            while (pos < totalBytes) {
                val chunk = minOf(19, totalBytes - pos)
                carry.put(srcBytes, pos, chunk)
                pos += chunk
                carry.flip()
                val passed = PcmPassthrough.passthroughCopy(carry, encoding, channels, reusable)
                val produced = passed.remaining()
                passed.get(outBytes, outPos, produced)
                outPos += produced
                carry.compact()
            }
            assertEquals(totalBytes, outPos)
            assertArrayEquals("Byte-for-byte mismatch for encoding=$encoding", srcBytes, outBytes)
            assertTrue(PcmPassthrough.isRawIntegerPcm(encoding))
        }
    }
}
