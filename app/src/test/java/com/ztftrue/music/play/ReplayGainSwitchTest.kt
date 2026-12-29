package com.ztftrue.music.play

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplayGainSwitchTest {
    private val a = GainKey("a", 1, 0f)
    private val b = GainKey("b", 1, 0f)

    @Test fun lateTagReadCannotOverwriteCurrentGain() = runBlocking {
        val switch = ReplayGainSwitch()
        val gate = CompletableDeferred<Float>()
        val applied = mutableListOf<Float>()
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            switch.select(a, { gate.await() }) { applied.add(it) }
        }
        switch.select(b, { -6f }) { applied.add(it) }
        gate.complete(9f)
        old.join()
        assertEquals(listOf(0f, 0f, -6f), applied)
    }

    @Test fun cachedGainIsImmediateAndSettingsMustMatch() = runBlocking {
        val switch = ReplayGainSwitch()
        val applied = mutableListOf<Float>()
        switch.preload(b) { -5f }
        switch.select(b, { error("unexpected I/O") }) { applied.add(it) }
        switch.preload(a) { 7f }
        switch.select(a.copy(mode = 2, preamp = -2f), { -2f }) { applied.add(it) }
        switch.select(null, { error("disabled") }) { applied.add(it) }
        assertEquals(listOf(-5f, 0f, -2f, 0f), applied)
    }
}
