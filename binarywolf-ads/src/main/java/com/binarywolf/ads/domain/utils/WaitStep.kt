package com.binarywolf.ads.domain.utils

/** What a caller waiting for another call's in-flight load should do next. */
internal enum class WaitStep { SHOW, LOAD_ENDED, TIMED_OUT, KEEP_WAITING }

/** Waiting always ends: when the ad arrives, when the load ends without one, or after [maxWaitMs]. */
internal fun nextWaitStep(adReady: Boolean, stillLoading: Boolean, waitedMs: Long, maxWaitMs: Long): WaitStep = when {
    adReady -> WaitStep.SHOW
    !stillLoading -> WaitStep.LOAD_ENDED
    waitedMs >= maxWaitMs -> WaitStep.TIMED_OUT
    else -> WaitStep.KEEP_WAITING
}
