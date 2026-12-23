package com.binarywolf.ads.domain.utils

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Interstitial pacing runs on a monotonic clock, so changing the phone's time cannot skew it. */
class TimeManagerTest {
    private var now = 1_000_000L
    private val realClock = TimeManager.clock

    @After
    fun restore() {
        TimeManager.clock = realClock
        TimeManager.stop()
    }

    @Test
    fun elapsedTimeComesFromTheMonotonicClock() {
        TimeManager.clock = { now }
        TimeManager.reset()

        now += 12_500
        assertEquals(12_500L, TimeManager.getElapsedTime())
        assertEquals(12L, TimeManager.getElapsedTimeInSecs())

        TimeManager.reset()
        assertEquals(0L, TimeManager.getElapsedTimeInSecs())
    }

    @Test
    fun stoppedClockReportsZero() {
        TimeManager.clock = { now }
        TimeManager.reset()
        TimeManager.stop()
        now += 60_000
        assertEquals(0L, TimeManager.getElapsedTime())
    }
}
