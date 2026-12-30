package com.ztftrue.music.play

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StallRetryTest {
    @Test fun repeatedTimeoutDoesNotLoop() {
        val retry = StallRetry()
        assertTrue(retry.allow(30000))
        assertFalse(retry.allow(30000))
        assertFalse(retry.allow(29999))
        assertFalse(retry.allow(44999))
        assertTrue(retry.allow(45000))
    }

    @Test fun nextItemGetsItsOwnAttempt() {
        val retry = StallRetry()
        assertTrue(retry.allow(50000))
        retry.reset()
        assertTrue(retry.allow(0))
        assertFalse(retry.allow(0))
    }

    @Test fun frozenAfterTwentySecondsOfProgress() {
        val clock = ResumeClock(0)
        for (i in 1..10) assertFalse(clock.frozen(i * 2000L))
        assertFalse(clock.frozen(20000))
        assertTrue(clock.frozen(20000))
    }

    @Test fun movementAndInvalidPositionsBreakTheStreak() {
        val clock = ResumeClock(300)
        for (position in listOf(300L, 301L, 301L, 100L, 100L, -1L, -1L, -1L)) {
            assertFalse(clock.frozen(position))
        }
    }

    @Test fun extrapolatedClockDoesNotSkipUnplayedFrames() {
        for (rate in listOf(44100, 48000, 96000)) {
            val clock = OutputClock()
            val track = Any()
            val stopped = 22L * rate
            check(clock.sample(track, 21L * rate, rate, 20000) == null)
            check(clock.sample(track, stopped, rate, 22000) == null)
            check(clock.sample(track, stopped, rate, 24000) == null)
            check(clock.sample(track, stopped, rate, 26000) == null)
            check(clock.sample(track, stopped, rate, 28000) == 21000L)
        }
    }

    @Test fun resetOrReplacementInvalidatesFrameHistory() {
        val clock = OutputClock()
        val track = Any()
        val next = Any()
        for ((owner, frame) in listOf(track to 100L, track to 100L, next to 100L,
            next to 100L, next to 20L, next to 20L, next to 0L, next to 20L)) {
            check(clock.sample(owner, frame, 48000, 3000) == null)
        }
    }

    @Test fun routeAndRateChangesDiscardStalePlaybackHeads() {
        val output = Any()
        val clock = OutputClock()
        for ((route, rate) in listOf(1L to 48000, 2L to 48000, 2L to 96000)) {
            repeat(3) { check(clock.sample(output, 48000, rate, 1000, route) == null) }
        }
        check(clock.sample(output, 48000, 96000, 1000, 2L) == 1000L)
    }

    @Test fun onlyUseSourceFramesWithMatchingHardwareSpeed() {
        for (speed in listOf(0.75f, 1f, 1.25f, 1.5f, 2f)) {
            assertTrue(OutputClock.matchesSpeed(speed, speed))
        }
        assertFalse(OutputClock.matchesSpeed(1.5f, 1f))
        assertFalse(OutputClock.matchesSpeed(1f, Float.NaN))
    }

    @Test fun freshMediaClockReplacesCachedPauseOnlyAfterFramesAdvance() {
        val track = Any()
        val clock = OutputClock()
        clock.sample(track, 48000, 48000, 300)
        clock.refreshIfMoving()
        clock.sample(track, 96000, 48000, 2000)
        clock.refreshIfMoving()
        repeat(2) { check(clock.sample(track, 96000, 48000, 3000) == null) }
        check(clock.sample(track, 96000, 48000, 4000) == 2000L)
    }
}
