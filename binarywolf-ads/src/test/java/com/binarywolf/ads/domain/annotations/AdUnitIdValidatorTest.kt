package com.binarywolf.ads.domain.annotations

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ad unit ids without '/' (typically the app id, which uses '~') used to pass the check and fail at Google. */
class AdUnitIdValidatorTest {
    private val adUnitId = "ca-app-pub-3940256099942544/6300978111"
    private val appId = "ca-app-pub-3940256099942544~3347511713"

    @Test
    fun adUnitIdIsValid() {
        assertTrue(AdUnitIdValidator.isValidAdUnitId(adUnitId))
        assertTrue(AdUnitIdValidator.validateAdUnitId(adUnitId))
        assertTrue(AdUnitIdValidator.isTestAdUnitId(adUnitId))
    }

    @Test
    fun appIdIsNotAnAdUnitId() {
        assertFalse(AdUnitIdValidator.isValidAdUnitId(appId))
        assertFalse(AdUnitIdValidator.validateAdUnitId(appId))
        assertThrows(IllegalArgumentException::class.java) {
            AdUnitIdValidator.validateAdUnitId(appId, throwOnInvalid = true)
        }
    }

    @Test
    fun otherMalformedIdsAreRejected() {
        assertFalse(AdUnitIdValidator.isValidAdUnitId(""))
        assertFalse(AdUnitIdValidator.isValidAdUnitId("ca-app-pub-3940256099942544"))
        assertFalse(AdUnitIdValidator.isValidAdUnitId("3940256099942544/6300978111"))
        assertFalse(AdUnitIdValidator.validateAdUnitId(""))
    }
}
