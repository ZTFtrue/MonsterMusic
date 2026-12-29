package com.ztftrue.music.play

import org.junit.Assert.*
import org.junit.Test

class PlaybackTrackingTest {
    @Test fun duplicateOccurrencesKeepTheirOwnPosition() {
        val resume = resolveQueue(listOf(1, 2, 1, 3), 2, 4100) { it != 2L }
        assertEquals(QueueResume(listOf(0, 2, 3), 1, 4100), resume)
    }

    @Test fun missingTrackFallsForwardAndNeverInheritsTime() {
        val ids = listOf(1L, 2L, 3L)
        assertEquals(QueueResume(listOf(0, 2), 1, 0), resolveQueue(ids, 1, 8000) { it != 2L })
        assertEquals(QueueResume(listOf(0), 0, 0), resolveQueue(ids, 2, 8000) { it == 1L })
        assertNull(resolveQueue(ids, 1, 8000) { false })
        assertNull(resolveQueue(emptyList(), 0, 0) { true })
    }

    @Test fun pauseAndBufferingAreExcludedAndCheckpointsDoNotCountTwice() {
        val clock = ListeningClock()
        clock.select(1, "one", "artist", 120000)
        assertNull(clock.tick(0, 0, true))
        val first = clock.tick(15000, 15000, false)!!
        assertFalse(first.counted)
        assertNull(clock.tick(100000, 100000, false))
        assertNull(clock.tick(200000, 200000, true))
        val qualified = clock.tick(215000, 215000, true)!!
        assertEquals(first.session, qualified.session)
        assertTrue(qualified.counted)
        assertEquals(30000L, qualified.listenedMs)
        val final = clock.tick(217000, 217000, false)!!
        assertEquals(qualified.session, final.session)
        assertEquals(32000L, final.listenedMs)
        assertEquals(217000L, final.lastPlayed)
    }

    @Test fun repeatIsANewPlayAndShortTracksCountAtHalf() {
        val clock = ListeningClock()
        clock.select(42,"clip","artist",9001)
        clock.tick(0,0,true)
        assertFalse(clock.tick(4500,4500,true)!!.counted)
        val first = clock.tick(4501,4501,false)!!
        assertTrue(first.counted)
        clock.select(42,"clip","artist",9001)
        clock.tick(4501,4501,true)
        val second = clock.tick(9002,9002,false)!!
        assertNotEquals(first.session, second.session)
        assertEquals(4501L,second.listenedMs)
        assertTrue(second.counted)
    }

    @Test fun unknownDurationUsesThirtySecondsAndWallTimeCannotChangeElapsedTime() {
        val clock = ListeningClock()
        clock.select(5, "song", "", 0)
        clock.tick(0, 500000, true)
        assertFalse(clock.tick(29999, 700000, true)!!.counted)
        assertTrue(clock.tick(30000, 10000, false)!!.counted)
        clock.select(null, "", "", 0)
        assertNull(clock.tick(40000, 50000, false))
    }
}
