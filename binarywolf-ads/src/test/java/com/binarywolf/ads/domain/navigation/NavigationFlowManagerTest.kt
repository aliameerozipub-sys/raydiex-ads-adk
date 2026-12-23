package com.binarywolf.ads.domain.navigation

import com.binarywolf.ads.domain.navigation.model.LanguageConfig
import com.binarywolf.ads.domain.navigation.model.NavigationConfig
import com.binarywolf.ads.domain.navigation.model.OnboardingConfig
import com.binarywolf.ads.domain.navigation.model.PremiumConfig
import com.binarywolf.ads.domain.navigation.model.SplashConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationFlowManagerTest {
    private val prefs = FakePrefs()
    private val flow = NavigationFlowManager(prefs)

    private fun configure(
        splash: SplashConfig = SplashConfig(),
        language: LanguageConfig = LanguageConfig(),
        onboarding: OnboardingConfig = OnboardingConfig(),
        premium: PremiumConfig = PremiumConfig(),
    ) = flow.setConfig(NavigationConfig(splash = splash, onboarding = onboarding, premium = premium, language = language))

    private fun returningUserFromOlderVersion() {
        prefs.values["language_selected"] = true
        prefs.values["onboarding_done"] = true
    }

    // ---------------------------------------------------------------- first launch

    @Test
    fun defaultFirstLaunchGoesThroughLanguageAndOnboarding() {
        configure()
        val host = FakeHost()
        flow.onSplashContinue(host)
        flow.onLanguageSelected(host)
        flow.onOnboardingComplete(host)
        assertEquals(listOf("language", "onboarding", "main"), host.steps)
        assertFalse(flow.isFirstLaunch())
    }

    @Test
    fun interstitialBeforeTheIntroKeepsItsPoint() {
        configure(splash = SplashConfig(firstLaunchFlow = Flow.FIRST_INTERSTITIAL_INTRO))
        val host = FakeHost()
        flow.onSplashContinue(host)
        assertEquals(listOf("interstitial:language", "language"), host.steps)
    }

    @Test
    fun appOpenBeforeTheIntroContinuesEvenWithoutAnAd() {
        configure(splash = SplashConfig(firstLaunchFlow = Flow.FIRST_APP_OPEN_INTRO))
        val host = FakeHost(appOpenShown = false)
        flow.onSplashContinue(host)
        assertEquals(listOf("appOpen(none)", "language"), host.steps)
    }

    @Test
    fun premiumBeforeTheIntroContinuesToTheIntroWhenClosed() {
        configure(splash = SplashConfig(firstLaunchFlow = Flow.FIRST_PREMIUM_INTRO), premium = PremiumConfig(closeFlow = 1))
        val host = FakeHost()
        flow.onSplashContinue(host)
        flow.onPremiumClose(host, fromSplash = true)
        assertEquals(listOf("premium", "interstitial:premium_close", "language"), host.steps)
        assertTrue("the intro is not done yet", flow.isFirstLaunch())
    }

    @Test
    fun premiumClosedOutsideTheSplashJourneyNeverRestartsTheIntro() {
        configure(splash = SplashConfig(firstLaunchFlow = Flow.FIRST_PREMIUM_INTRO))
        val host = FakeHost()
        flow.onSplashContinue(host)
        flow.onPremiumClose(host, fromSplash = false)
        assertEquals(listOf("premium", "close"), host.steps)
    }

    @Test
    fun onboardingOnlySkipsLanguage() {
        configure(
            splash = SplashConfig(firstLaunchScreens = Flow.SCREENS_ONBOARDING_ONLY),
            onboarding = OnboardingConfig(completionFlow = 2),
        )
        val host = FakeHost()
        flow.onSplashContinue(host)
        flow.onOnboardingComplete(host)
        assertEquals(listOf("onboarding", "premium"), host.steps)
        assertFalse(flow.isLanguageSelected())
        assertFalse("the intro is done without a language", flow.isFirstLaunch())
    }

    @Test
    fun languageOnlyEndsTheIntroAfterLanguage() {
        configure(
            splash = SplashConfig(firstLaunchScreens = Flow.SCREENS_LANGUAGE_ONLY),
            onboarding = OnboardingConfig(completionFlow = 1),
        )
        val host = FakeHost()
        flow.onSplashContinue(host)
        flow.onLanguageSelected(host)
        assertEquals(listOf("language", "interstitial:onboarding_opt_1", "main"), host.steps)
        assertFalse(flow.isFirstLaunch())
    }

    @Test
    fun interstitialBetweenLanguageAndOnboarding() {
        configure(language = LanguageConfig(completionFlow = Flow.LANGUAGE_INTERSTITIAL_ONBOARDING))
        val host = FakeHost()
        flow.onSplashContinue(host)
        flow.onLanguageSelected(host)
        assertEquals(listOf("language", "interstitial:language_onboarding", "onboarding"), host.steps)
    }

    @Test
    fun languageChosenFromSettingsJustCloses() {
        configure()
        val host = FakeHost()
        flow.onLanguageSelected(host, fromSplash = false)
        assertEquals(listOf("close"), host.steps)
    }

    @Test
    fun anUnfinishedIntroResumesWhereTheUserLeft() {
        configure()
        val first = FakeHost()
        flow.onSplashContinue(first)
        flow.onLanguageSelected(first)
        // The app was closed on Onboarding; the next start is still a first launch.
        val second = FakeHost()
        flow.onSplashContinue(second)
        assertEquals(listOf("onboarding"), second.steps)
    }

    @Test
    fun skippingTheIntroMakesTheNextLaunchAReturningOne() {
        configure(splash = SplashConfig(firstLaunchFlow = Flow.FIRST_MAIN, secondLaunchFlow = Flow.SECOND_APP_OPEN_MAIN))
        val host = FakeHost()
        flow.onSplashContinue(host)
        flow.onSplashContinue(host)
        assertEquals(listOf("main", "appOpen", "main"), host.steps)
    }

    // ---------------------------------------------------------------- returning launches

    @Test
    fun appOpenThenPremium() {
        returningUserFromOlderVersion()
        configure(splash = SplashConfig(secondLaunchFlow = Flow.SECOND_APP_OPEN_PREMIUM))
        val host = FakeHost()
        flow.onSplashContinue(host)
        assertEquals(listOf("appOpen", "premium"), host.steps)
    }

    @Test
    fun appOpenFallsBackToTheInterstitialWithItsPoint() {
        returningUserFromOlderVersion()
        configure(splash = SplashConfig(secondLaunchFlow = Flow.SECOND_APP_OPEN_ELSE_INTERSTITIAL_MAIN))
        val host = FakeHost(appOpenShown = false)
        flow.onSplashContinue(host)
        assertEquals(listOf("appOpen(none)", "interstitial:splash_opt_2", "main"), host.steps)
    }

    @Test
    fun noAdsBeforeTheThirdLaunchAndPremiumEveryThirdLaunch() {
        configure(
            splash = SplashConfig(
                secondLaunchFlow = Flow.SECOND_APP_OPEN_PREMIUM,
                secondLaunchAdsFromLaunch = 3,
                secondLaunchPremiumEvery = 3,
            ),
        )
        val launches = (1..6).map {
            val host = FakeHost()
            flow.onSplashContinue(host)
            if (it == 1) {
                flow.onLanguageSelected(host)
                flow.onOnboardingComplete(host)
            }
            host.steps.joinToString(" > ")
        }
        assertEquals(
            listOf(
                "language > onboarding > main",  // launch 1: the intro
                "main",                          // launch 2: no ad yet, Premium not due
                "appOpen > premium",             // launch 3
                "appOpen > main",                // launch 4
                "appOpen > main",                // launch 5
                "appOpen > premium",             // launch 6
            ),
            launches,
        )
    }

    @Test
    fun usersFromAnOlderVersionCountAsHavingLaunchedBefore() {
        returningUserFromOlderVersion()
        configure(splash = SplashConfig(secondLaunchFlow = Flow.SECOND_APP_OPEN_MAIN, secondLaunchAdsFromLaunch = 3))
        val host = FakeHost()
        flow.onSplashContinue(host)
        assertEquals("launch 2 shows no ad", listOf("main"), host.steps)
        assertEquals(2, prefs.values["launch_count"])
    }

    @Test
    fun resetStartsOverAsANewUser() {
        returningUserFromOlderVersion()
        configure()
        flow.onSplashContinue(FakeHost())
        flow.resetLaunchState()
        assertTrue(flow.isFirstLaunch())
        val host = FakeHost()
        flow.onSplashContinue(host)
        assertEquals(listOf("language"), host.steps)
        assertEquals(1, prefs.values["launch_count"])
    }
}
