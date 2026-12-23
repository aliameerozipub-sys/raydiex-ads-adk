package com.binarywolf.ads.domain.utils

import com.binarywolf.ads.domain.core.AdMobManager
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Remote Config `ads_enabled` must not flip the app's Premium flag, and ads must come back. */
class AdGateTest {
    @After
    fun reset() {
        AdGate.premium = false
        AdGate.remoteAdsEnabled = true
    }

    @Test
    fun remoteSwitchTurnsAdsOffAndBackOnWithoutTouchingPremium() {
        AdGate.remoteAdsEnabled = false
        assertTrue(AdGate.adsOff)
        assertFalse(AdMobManager.isPremium)

        AdGate.remoteAdsEnabled = true
        assertFalse(AdGate.adsOff)
    }

    @Test
    fun premiumTurnsAdsOffWhateverRemoteConfigSays() {
        AdMobManager.isPremium = true
        assertTrue(AdGate.premium)
        assertTrue(AdGate.adsOff)

        AdMobManager.isPremium = false
        assertFalse(AdGate.adsOff)
    }
}
