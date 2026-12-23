package com.binarywolf.ads.domain.utils

import org.junit.Assert.assertEquals
import org.junit.Test

/** Waiting for another call's load must always end (showPreloadedAd used to poll forever). */
class WaitStepTest {
    @Test
    fun showsAsSoonAsTheAdIsReady() {
        assertEquals(WaitStep.SHOW, nextWaitStep(adReady = true, stillLoading = false, waitedMs = 0, maxWaitMs = 1000))
    }

    @Test
    fun stopsWhenTheLoadEndsWithoutAnAd() {
        assertEquals(WaitStep.LOAD_ENDED, nextWaitStep(adReady = false, stillLoading = false, waitedMs = 300, maxWaitMs = 20_000))
    }

    @Test
    fun stopsAtTheTimeLimit() {
        assertEquals(WaitStep.TIMED_OUT, nextWaitStep(adReady = false, stillLoading = true, waitedMs = 20_000, maxWaitMs = 20_000))
    }

    @Test
    fun keepsWaitingWhileTheLoadRuns() {
        assertEquals(WaitStep.KEEP_WAITING, nextWaitStep(adReady = false, stillLoading = true, waitedMs = 300, maxWaitMs = 20_000))
    }
}
