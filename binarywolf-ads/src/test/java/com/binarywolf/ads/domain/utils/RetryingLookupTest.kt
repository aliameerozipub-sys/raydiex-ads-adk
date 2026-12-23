package com.binarywolf.ads.domain.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Firebase used to be looked up once; after a miss Remote Config stayed off for the whole session. */
class RetryingLookupTest {
    private var available: String? = null
    private var lookups = 0
    private var misses = 0
    private var lateFinds = 0
    private val firebase = RetryingLookup({ lookups++; available }, { misses++ }, { lateFinds++ })

    @Test
    fun keepsLookingUntilFoundThenKeepsTheValue() {
        assertNull(firebase.get())
        assertNull(firebase.get())
        assertEquals("a miss is retried on the next call", 2, lookups)
        assertEquals("the missing-Firebase warning is logged once", 1, misses)
        assertNull(firebase.current)

        available = "remoteConfig"
        assertEquals("remoteConfig", firebase.get())
        assertEquals(1, lateFinds)

        available = null
        assertEquals("remoteConfig", firebase.get())
        assertEquals("no lookups once found", 3, lookups)
        assertEquals("remoteConfig", firebase.current)
    }

    @Test
    fun foundOnFirstTryReportsNoMiss() {
        available = "remoteConfig"
        assertEquals("remoteConfig", firebase.get())
        assertEquals(0, misses)
        assertEquals(0, lateFinds)
    }
}
