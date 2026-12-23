package com.raydiex.ads.domain.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitGateTest {
    private var sdkReady = false
    private val main = ArrayDeque<() -> Unit>()
    private val gate = InitGate(sdkReady = { sdkReady }, runLater = { main.addLast(it) })
    private val log = mutableListOf<String>()

    private fun runMain() {
        while (main.isNotEmpty()) main.removeFirst()()
    }

    /** A loader call as the loaders write it. */
    private fun load(name: String) {
        if (!gate.canRequestAds) {
            log += "$name:false"
            return
        }
        if (gate.defer { load(name) }) return
        log += "$name:requested"
    }

    @Test
    fun withoutInitializationAdsAreRefusedAtOnce() {
        load("a")
        assertEquals(listOf("a:false"), log)
    }

    @Test
    fun callsDuringInitializationAreRepeatedInOrderWhenItEnds() {
        gate.started()
        assertTrue(gate.canRequestAds)
        load("a")
        load("b")
        runMain()
        assertEquals(emptyList<String>(), log)

        sdkReady = true
        gate.finished()
        runMain()
        assertEquals(listOf("a:requested", "b:requested"), log)
    }

    @Test
    fun aFailedInitializationAnswersTheWaitingCalls() {
        gate.started()
        load("a")
        gate.finished()
        runMain()
        assertEquals(listOf("a:false"), log)
        assertFalse(gate.canRequestAds)
    }

    @Test
    fun aCallThatRacesTheEndOfInitializationIsNotLost() {
        gate.started()
        gate.finished()
        // canRequestAds was still true for this caller a moment ago.
        assertTrue(gate.defer { load("a") })
        runMain()
        assertEquals(listOf("a:false"), log)
    }

    @Test
    fun onceReadyCallsGoStraightThrough() {
        sdkReady = true
        load("a")
        assertEquals(listOf("a:requested"), log)
        assertTrue(main.isEmpty())
    }
}
