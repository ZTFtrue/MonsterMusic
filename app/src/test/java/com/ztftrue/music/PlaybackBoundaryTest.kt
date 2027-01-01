package com.ztftrue.music

import com.ztftrue.music.play.manager.ownsMediaController
import org.junit.Assert.*
import org.junit.Test

class PlaybackBoundaryTest {
    @Test fun privateCommandsRequireBothAppIdentityChecks() {
        assertTrue(ownsMediaController(10, "app", 10, "app"))
        assertFalse(ownsMediaController(11, "app", 10, "app"))
        assertFalse(ownsMediaController(10, "other", 10, "app"))
        assertFalse(ownsMediaController(-1, "legacy", 10, "app"))
    }

    @Test fun onlyDuplicateUnbindIsHandledLocally() {
        val duplicate = IllegalArgumentException("Service not registered: MediaController")
        unbindRegisteredService { throw duplicate }
        for (error in listOf(IllegalArgumentException("bad argument"),
            IllegalStateException(duplicate), SecurityException("permission denied"))) {
            assertSame(error, assertThrows(RuntimeException::class.java) {
                unbindRegisteredService { throw error }
            })
        }
    }

    @Test fun uncaughtErrorsAlwaysReachOriginalHandler() {
        val errors = mutableListOf<Throwable>()
        val current = Thread.currentThread()
        val original = Thread.UncaughtExceptionHandler { thread, error ->
            assertSame(current, thread)
            errors.add(error)
        }
        val error = IllegalArgumentException("Service not registered: MediaController")
        CrashReporter(original) {}.uncaughtException(current, error)
        val failed = CrashReporter(original) { throw IllegalStateException("report failed") }
        assertThrows(IllegalStateException::class.java) { failed.uncaughtException(current, error) }
        assertEquals(listOf(error, error), errors)
    }
}
