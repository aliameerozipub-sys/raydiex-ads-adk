package com.binarywolf.ads.domain.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A native ad replaced while on screen must stay alive until it leaves the screen. */
class RetiredAdsTest {
    private val destroyed = mutableListOf<String>()
    private val retired = RetiredAds<String> { destroyed += it }

    @Test
    fun adThatWasNeverShownIsDestroyedAtOnce() {
        retired.retire("old", "home_unit", wasShown = false)
        assertEquals(listOf("old"), destroyed)
        assertFalse(retired.isRetired("old"))
    }

    @Test
    fun adOnScreenIsDestroyedOnlyWhenReleased() {
        retired.retire("old", "home_unit", wasShown = true)
        assertTrue(destroyed.isEmpty())
        assertTrue(retired.isRetired("old"))

        retired.release("old")
        assertEquals(listOf("old"), destroyed)
        retired.release("old")
        assertEquals("released twice must destroy once", 1, destroyed.size)
    }

    @Test
    fun releasingTheCurrentAdDoesNothing() {
        retired.release("current")
        assertTrue(destroyed.isEmpty())
    }

    @Test
    fun releaseUnitDestroysOnlyThatUnit() {
        retired.retire("homeOld", "home_unit", wasShown = true)
        retired.retire("listOld", "list_unit", wasShown = true)

        retired.releaseUnit("home_unit")
        assertEquals(listOf("homeOld"), destroyed)
        assertTrue(retired.isRetired("listOld"))

        retired.releaseAll()
        assertEquals(listOf("homeOld", "listOld"), destroyed)
    }
}
