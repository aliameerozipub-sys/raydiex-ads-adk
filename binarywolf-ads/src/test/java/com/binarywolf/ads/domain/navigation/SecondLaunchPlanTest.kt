package com.binarywolf.ads.domain.navigation

import com.binarywolf.ads.domain.navigation.model.SplashConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class SecondLaunchPlanTest {
    private fun plan(flow: Int, launch: Int = 5, adsFrom: Int = 0, premiumEvery: Int = 0) = secondLaunchPlan(
        SplashConfig(secondLaunchFlow = flow, secondLaunchAdsFromLaunch = adsFrom, secondLaunchPremiumEvery = premiumEvery),
        launch,
    )

    @Test
    fun everySecondLaunchFlow() {
        assertEquals(SecondLaunchPlan(LaunchAd.NONE, false), plan(0))
        assertEquals(SecondLaunchPlan(LaunchAd.INTERSTITIAL, false, "splash_opt_1"), plan(1))
        assertEquals(SecondLaunchPlan(LaunchAd.APP_OPEN_ELSE_INTERSTITIAL, false, "splash_opt_2"), plan(2))
        assertEquals(SecondLaunchPlan(LaunchAd.APP_OPEN, false), plan(3))
        assertEquals(SecondLaunchPlan(LaunchAd.NONE, true), plan(4))
        assertEquals(SecondLaunchPlan(LaunchAd.INTERSTITIAL, true, "splash_opt_5"), plan(5))
        assertEquals(SecondLaunchPlan(LaunchAd.APP_OPEN, true), plan(6))
        assertEquals("unknown values go to Main", SecondLaunchPlan(LaunchAd.NONE, false), plan(42))
    }

    @Test
    fun adsStartAtTheConfiguredLaunch() {
        assertEquals(LaunchAd.NONE, plan(3, launch = 2, adsFrom = 3).ad)
        assertEquals(LaunchAd.APP_OPEN, plan(3, launch = 3, adsFrom = 3).ad)
        assertEquals(LaunchAd.APP_OPEN, plan(3, launch = 2, adsFrom = 0).ad)
    }

    @Test
    fun premiumRunsOnEveryNthLaunch() {
        assertEquals(listOf(false, false, true, false, false, true), (1..6).map { plan(6, launch = it, premiumEvery = 3).premium })
        assertEquals(listOf(true, true, true), (1..3).map { plan(4, launch = it, premiumEvery = 1).premium })
        assertEquals("the ad still shows when Premium is skipped", LaunchAd.APP_OPEN, plan(6, launch = 4, premiumEvery = 3).ad)
    }
}
