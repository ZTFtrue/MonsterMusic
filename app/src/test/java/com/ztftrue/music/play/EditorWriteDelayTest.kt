package com.ztftrue.music.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorWriteDelayTest {
    @Test fun speedAndUnderrunMargins() {
        assertEquals(300, speedBufferMs(1.5f, false))
        assertEquals(400, speedBufferMs(2f, false))
        assertEquals(0, speedBufferMs(3f, false))
        assertEquals(0, speedBufferMs(1.5f, true))
        assertEquals(listOf(240, 400, 0), (1..3).map(::recoveryBufferMs))
    }

    @Test fun roundedAndFailedBufferChangesRestoreOriginal() {
        var actual = 1200
        val rounded = applyEditorBuffer(1200, actual, 90, true, {
            actual = if (it == 90) 100 else it
            it
        }, { actual })
        assertEquals(BufferResult.RESTORED, rounded)
        assertEquals(1200, actual)
        actual = 90
        assertEquals(BufferResult.RESTORE_FAILED,
            applyEditorBuffer(1200, actual, 240, true, { -1 }, { actual }))
        assertEquals(BufferResult.APPLIED,
            applyEditorBuffer(1200, actual, 1200, false, { actual = it; it }, { actual }))
        assertEquals(1200, actual)
    }

    @Test fun splitRequiresNativeStereoWithoutBypassMixingOrResampling() {
        for (rate in listOf(32000, 44100, 48000, 96000, 192000)) {
            for (channels in listOf(1, 2, 6)) for (bytes in 3..9) for (flags in 0..7) {
                assertEquals(
                    rate in 44100..96000 && channels == 2 && bytes in 4..8 && flags == 0,
                    supportsSplitPcm(rate, channels, bytes, flags and 1 != 0,
                        flags and 2 != 0, flags and 4 != 0)
                )
            }
        }
    }

    @Test fun refillTracksTwoMixerPullsWithoutCrossingTheThird() {
        for (rate in listOf(44100, 48000, 96000)) {
            for (phase in 0L until 40_000L step 1000L) {
                val clock = RefillClock()
                var now = 1_000_000L + phase
                var aligned = 0
                repeat(120) { i ->
                    val pulls = now / 40_000L
                    val frames = pulls * (rate / 25)
                    clock.retry(now, advanced = true)
                    clock.observeFull(now, frames, rate)
                    val interval = clock.delayUs(now)
                    if (interval >= 75_000L) aligned++
                    now += interval + (i % 3) * 500L
                    check(now / 40_000L - pulls <= 2) { "rate=$rate phase=$phase i=$i" }
                }
                assertTrue(aligned > 80)
                clock.reset()
                clock.blocked(now)
                clock.observeFull(now, 0, rate)
                assertEquals(65_000L, clock.delayUs(now))
            }
        }
    }

    @Test fun unrelatedMixerPeriodsAndDiscontinuitiesFallBack() {
        val clock = RefillClock()
        var now = 100_000L
        repeat(40) { i ->
            clock.blocked(now)
            clock.observeFull(now, i * 3072L, 48000)
            assertEquals(65_000L, clock.delayUs(now))
            now += 65_000L
        }
        clock.blocked(now)
        clock.observeFull(now, 0L, 48000)
        assertEquals(65_000L, clock.delayUs(now))
    }

    @Test fun repeatedBackpressureCannotPostponeRefill() {
        val clock = RefillClock()
        clock.blocked(100_000)
        for (start in listOf(120_000L, 150_000L, 164_000L)) {
            clock.retry(start, advanced = false)
            assertEquals(165_000L, start + clock.delayUs(start))
        }
        clock.retry(166_000L, advanced = false)
        assertEquals(20_000L, clock.delayUs(166_000L))
        clock.drained()
        assertEquals(0L, clock.delayUs(166_000L))
    }

    @Test fun successfulRetryRestartsFromActualWriteCompletion() {
        val clock = RefillClock()
        clock.blocked(100_000)
        clock.retry(160_000, advanced = false, completedUs = 162_000)
        assertEquals(3_000L, clock.delayUs(162_000))
        clock.retry(165_000, advanced = true, completedUs = 167_000)
        assertEquals(66_000L, clock.delayUs(167_000))
        clock.reset()
        assertEquals(0L, clock.delayUs(167_000))
    }

    @Test fun deadlineAccountsForDecodeWorkAndLateCallbacks() {
        val clock = RefillClock()
        clock.blocked(100_000)
        assertEquals(55_000L, clock.delayUs(110_000))
        assertEquals(0L, clock.delayUs(180_000))
        clock.onRender(180_000)
        clock.blocked(181_000)
        assertEquals(50_000L, clock.delayUs(181_000))
        clock.onRender(231_000)
        clock.blocked(232_000)
        assertEquals(51_000L, clock.delayUs(232_000))
        clock.reset()
        assertEquals(0L, clock.delayUs(232_000))
    }
    @Test fun startupAndUnknownDurationsAreUnchanged() {
        for (delay in listOf(Long.MIN_VALUE, -1L, 0L, 10000L, 110000L, 1000000L, Long.MAX_VALUE)) {
            assertEquals(delay, editorWriteDelayUs(delay))
        }
    }

    @Test fun idleWakeupReservesRefillTime() {
        for (delay in 110001L..600000L step 1000L) {
            val scheduled = editorWriteDelayUs(delay)
            assertTrue(scheduled in delay..700000L)
            assertTrue(delay * 2 - scheduled >= 110000L)
        }
        assertEquals(650000L, editorWriteDelayUs(380000L))
        assertEquals(700000L, editorWriteDelayUs(410000L))
        assertEquals(290000L, editorWriteDelayUs(200000L))
    }
}
