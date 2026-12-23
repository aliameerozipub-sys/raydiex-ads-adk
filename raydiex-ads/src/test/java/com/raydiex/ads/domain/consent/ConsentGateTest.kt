package com.raydiex.ads.domain.consent

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentGateTest {
    @After
    fun reset() {
        ConsentGate.consentFlowStarted = false
        ConsentGate.canRequestAds = { true }
    }

    @Test
    fun appsThatDoNotUseTheConsentFlowAreNotBlocked() {
        ConsentGate.canRequestAds = { false }
        assertTrue(ConsentGate.allowsAdRequests())
    }

    @Test
    fun onceTheFlowStartsAdsWaitForConsent() {
        ConsentGate.consentFlowStarted = true
        ConsentGate.canRequestAds = { false }
        assertFalse(ConsentGate.allowsAdRequests())

        ConsentGate.canRequestAds = { true }
        assertTrue(ConsentGate.allowsAdRequests())
    }

    @Test
    fun requiredConsentHoldsAdsBeforeTheFlowStarts() {
        var allowed = false
        ConsentGate.holdUntil { allowed }
        assertFalse(ConsentGate.allowsAdRequests())

        allowed = true
        assertTrue(ConsentGate.allowsAdRequests())
    }

    @Test
    fun hashedDeviceIdIsZeroPadded() {
        // MD5("a") starts with byte 0x0c; without padding it lost its leading zero.
        assertEquals("0cc175b9c0f1b6a831c399e269772661", md5Hex("a"))
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", md5Hex(""))
        assertEquals(32, md5Hex("any android id").length)
    }
}
