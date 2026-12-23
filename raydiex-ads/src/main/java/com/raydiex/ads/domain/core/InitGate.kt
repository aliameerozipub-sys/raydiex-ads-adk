package com.raydiex.ads.domain.core

import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.raydiex.ads.domain.utils.postToMain

/**
 * Keeps ad calls away from Google's SDK until it is initialized: before that, every one of its loaders and
 * preloaders throws. Calls made while [AdMobManager.initialize] is still running wait here and are repeated
 * when it ends.
 */
internal class InitGate(
    private val sdkReady: () -> Boolean,
    private val runLater: (() -> Unit) -> Unit,
) {
    private val lock = Any()
    private val waiting = ArrayList<() -> Unit>()
    private var running = false

    /** True when Google's SDK can be called. */
    val isReady: Boolean get() = sdkReady()

    /** False when initialization was never started, or failed: there is nothing to wait for. */
    val canRequestAds: Boolean get() = isReady || synchronized(lock) { running }

    fun started() = synchronized(lock) { running = true }

    /** Repeats the waiting calls; after a failed initialization they find [canRequestAds] false. */
    fun finished() {
        val calls = synchronized(lock) {
            running = false
            waiting.toList().also { waiting.clear() }
        }
        calls.forEach(runLater)
    }

    /** False when ready: carry on. True when not: return, and [retry] runs once initialization has ended. */
    fun defer(retry: () -> Unit): Boolean {
        if (isReady) return false
        val queued = synchronized(lock) { running && waiting.add(retry) }
        if (!queued) runLater(retry)
        return true
    }
}

internal val initGate = InitGate(sdkReady = { MobileAds.isInitialized }, runLater = ::postToMain)
