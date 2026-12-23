package com.raydiex.ads.domain.consent

import org.junit.Assert.assertEquals
import org.junit.Test

class ConsentUpdateTest {
    private val update = ConsentUpdate()
    private var shown = 0
    private var giveUp: (() -> Unit)? = null

    private fun show() = update.whenFinished(onTimeout = { giveUp = it }) { shown++ }

    @Test
    fun withoutAnUpdateTheFormIsAskedForAtOnce() {
        show()
        assertEquals(1, shown)
    }

    @Test
    fun theFormWaitsForTheRunningUpdateAndShowsOnce() {
        update.started()
        show()
        assertEquals(0, shown)
        update.finished()
        assertEquals(1, shown)
        giveUp!!()
        assertEquals(1, shown)
    }

    @Test
    fun aSlowUpdateDoesNotHoldTheAppForever() {
        update.started()
        show()
        giveUp!!()
        assertEquals(1, shown)
        update.finished()
        assertEquals(1, shown)
    }

    @Test
    fun theFormWaitsForTheLastOfSeveralUpdates() {
        update.started()
        update.started()
        show()
        update.finished()
        assertEquals(0, shown)
        update.finished()
        assertEquals(1, shown)
    }
}
