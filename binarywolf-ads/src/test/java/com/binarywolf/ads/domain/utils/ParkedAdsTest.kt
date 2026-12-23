package com.binarywolf.ads.domain.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Interstitial and rewarded ads loaded after a timeout are kept for the next call, but not forever. */
class ParkedAdsTest {
    private var now = 0L
    private val expired = mutableListOf<Pair<String, String>>()
    private val parked = ParkedAds<String>(PARKED_AD_MAX_AGE_MS, { now }) { unit, ad -> expired += unit to ad }

    @Test
    fun freshAdIsReturned() {
        parked.put("inter", "ad1")
        now += PARKED_AD_MAX_AGE_MS
        assertEquals("ad1", parked.peek("inter"))
        assertEquals("ad1", parked.take("inter"))
        assertNull(parked.take("inter"))
    }

    @Test
    fun adOlderThan55MinutesIsDroppedAndReported() {
        parked.put("inter", "ad1")
        now += PARKED_AD_MAX_AGE_MS + 1
        assertNull(parked.peek("inter"))
        assertEquals(listOf("inter" to "ad1"), expired)
        assertNull("an expired ad stays gone", parked.take("inter"))
        assertEquals(1, expired.size)
    }

    @Test
    fun maxAgeIsBelowGooglesOneHourExpiry() {
        assertTrue(PARKED_AD_MAX_AGE_MS < 3_600_000L)
    }

    @Test
    fun removeAndClearForgetAds() {
        parked.put("a", "ad1")
        parked.put("b", "ad2")
        parked.remove("a")
        assertNull(parked.peek("a"))
        parked.clear()
        assertNull(parked.peek("b"))
    }
}
