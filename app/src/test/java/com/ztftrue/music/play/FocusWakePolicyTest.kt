package com.ztftrue.music.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusWakePolicyTest {
    private val changes = mutableListOf<Boolean>()
    private val timers = mutableListOf<Runnable>()
    private val policy = FocusWakePolicy(
        schedule = { task, delay ->
            assertEquals(3_000L, delay)
            timers.add(task)
        },
        cancel = { timers.remove(it) },
        setLocalWakeMode = { changes.add(it) }
    )

    @Test fun shortInterruptionKeepsLockAndCancelsRelease() {
        policy.onSuppressionChanged(true)
        val stale = timers.single()
        policy.onSuppressionChanged(false)
        assertTrue(timers.isEmpty())
        policy.onSuppressionChanged(true)
        stale.run()
        assertTrue(changes.isEmpty())
        timers.removeAt(0).run()
        assertEquals(listOf(false), changes)
    }

    @Test fun prolongedLossDisablesOnceAndGainImmediatelyRestoresMode() {
        policy.onSuppressionChanged(true)
        policy.onSuppressionChanged(true)
        assertEquals(1, timers.size)
        timers.removeAt(0).run()
        policy.onSuppressionChanged(true)
        assertTrue(timers.isEmpty())
        assertEquals(listOf(false), changes)
        policy.onSuppressionChanged(false)
        policy.onSuppressionChanged(false)
        assertEquals(listOf(false, true), changes)
    }

    @Test fun destructionInvalidatesPendingTimeout() {
        policy.onSuppressionChanged(true)
        val stale = timers.single()
        policy.clearTimer()
        stale.run()
        assertTrue(timers.isEmpty())
        assertTrue(changes.isEmpty())
    }
}
