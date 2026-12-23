package com.raydiex.ads.domain.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreloadSessionsTest {
    private val sessions = PreloadSessions()

    @Test
    fun aFailedPreloadIsNoLongerWaitedForButStillNeedsDestroying() {
        val session = sessions.start("unit")
        assertTrue(sessions.isActive("unit"))
        sessions.failed("unit", session)
        assertFalse(sessions.isActive("unit"))
        assertTrue(sessions.stop("unit"))
        assertFalse(sessions.stop("unit"))
    }

    @Test
    fun aRetryThatSucceedsMakesItActiveAgain() {
        val session = sessions.start("unit")
        sessions.failed("unit", session)
        sessions.loaded("unit", session)
        assertTrue(sessions.isActive("unit"))
    }

    @Test
    fun aLateFailureOfAStoppedSessionDoesNotTouchTheNewOne() {
        val old = sessions.start("unit")
        sessions.stop("unit")
        sessions.start("unit")
        sessions.failed("unit", old)
        assertTrue(sessions.isActive("unit"))
    }

    @Test
    fun aResultAfterStopDoesNotBringTheSessionBack() {
        val session = sessions.start("unit")
        sessions.stop("unit")
        sessions.loaded("unit", session)
        assertFalse(sessions.isActive("unit"))
    }

    @Test
    fun stopAllReturnsOnlyTheUnitsStartedHere() {
        sessions.start("a")
        sessions.failed("b", sessions.start("b"))
        assertEquals(setOf("a", "b"), sessions.stopAll().toSet())
        assertEquals(emptyList<String>(), sessions.stopAll())
    }
}
