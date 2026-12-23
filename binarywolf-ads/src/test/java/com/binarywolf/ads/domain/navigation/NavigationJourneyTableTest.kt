package com.binarywolf.ads.domain.navigation

import com.binarywolf.ads.domain.navigation.model.LanguageConfig
import com.binarywolf.ads.domain.navigation.model.NavigationConfig
import com.binarywolf.ads.domain.navigation.model.OnboardingConfig
import com.binarywolf.ads.domain.navigation.model.PremiumConfig
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The journeys documented for docs/navigation_configuration.json, run against that file with the
 * listed values changed. The user taps through each screen; Premium is closed with its close button.
 */
class NavigationJourneyTableTest {

    private val published: NavigationConfig =
        NavigationConfigParser.parse(File("../docs/navigation_configuration.json").readText())!!

    private fun config(
        firstLaunchFlow: Int = published.splash.firstLaunchFlow,
        screens: Int = published.splash.firstLaunchScreens,
        completion: Int = published.onboarding.completionFlow,
        languageFlow: Int = published.language.completionFlow,
        closeFlow: Int = published.premium.closeFlow,
        secondLaunchFlow: Int = published.splash.secondLaunchFlow,
    ) = published.copy(
        splash = published.splash.copy(
            firstLaunchFlow = firstLaunchFlow,
            firstLaunchScreens = screens,
            secondLaunchFlow = secondLaunchFlow,
        ),
        language = LanguageConfig(languageFlow),
        onboarding = OnboardingConfig(completion),
        premium = PremiumConfig(closeFlow),
    )

    /** Runs one app start, answering every screen the flow opens, until it reaches Main. */
    private fun launch(flow: NavigationFlowManager, appOpenShown: Boolean = true): List<String> {
        val host = FakeHost(appOpenShown)
        flow.onSplashContinue(host)
        var guard = 0
        while (host.steps.lastOrNull() != "main" && guard++ < 10) {
            when (host.steps.last()) {
                "language" -> flow.onLanguageSelected(host, fromSplash = true)
                "onboarding" -> flow.onOnboardingComplete(host)
                "premium" -> flow.onPremiumClose(host, fromSplash = true)
                else -> error("stuck after ${host.steps}")
            }
        }
        return host.steps
    }

    private fun newUser(config: NavigationConfig, premiumUser: Boolean = false) =
        NavigationFlowManager(FakePrefs()) { premiumUser }.apply { setConfig(config) }

    private fun firstLaunch(config: NavigationConfig, premiumUser: Boolean = false) = launch(newUser(config, premiumUser))

    private fun secondLaunch(config: NavigationConfig, premiumUser: Boolean = false, appOpenShown: Boolean = true): List<String> {
        val flow = newUser(config, premiumUser)
        launch(flow)
        return launch(flow, appOpenShown)
    }

    // ---------------------------------------------------------------- the published JSON

    @Test
    fun publishedJsonNewUser() =
        assertEquals(listOf("language", "onboarding", "premium", "main"), firstLaunch(published))

    @Test
    fun publishedJsonReturningUser() =
        assertEquals(listOf("appOpen", "main"), secondLaunch(published))

    // ---------------------------------------------------------------- new-user journeys

    @Test
    fun languageOnboardingHome() =
        assertEquals(listOf("language", "onboarding", "main"), firstLaunch(config(0, 0, 0)))

    @Test
    fun languageOnboardingPremiumHome() =
        assertEquals(listOf("language", "onboarding", "premium", "main"), firstLaunch(config(0, 0, 2)))

    @Test
    fun onboardingHomeSkippingLanguage() =
        assertEquals(listOf("onboarding", "main"), firstLaunch(config(0, 1, 0)))

    @Test
    fun languageHomeSkippingOnboarding() =
        assertEquals(listOf("language", "main"), firstLaunch(config(0, 2, 0)))

    @Test
    fun straightToHomeWhateverTheOtherValues() {
        for (screens in 0..2) for (completion in 0..3) {
            assertEquals(listOf("main"), firstLaunch(config(2, screens, completion)))
        }
    }

    @Test
    fun premiumThenLanguageOnboardingHome() {
        assertEquals(listOf("premium", "language", "onboarding", "main"), firstLaunch(config(4, 0, 0)))
        assertEquals(
            listOf("premium", "language", "onboarding", "interstitial:onboarding_opt_1", "main"),
            firstLaunch(config(4, 0, 1)),
        )
    }

    @Test
    fun appOpenThenIntro() {
        for (screens in 0..2) {
            val steps = firstLaunch(config(3, screens, 0))
            assertEquals("appOpen", steps.first())
            assertEquals("main", steps.last())
        }
        assertEquals(listOf("appOpen", "language", "onboarding", "main"), firstLaunch(config(3, 0, 0)))
    }

    // ---------------------------------------------------------------- adding ads

    @Test
    fun interstitialBetweenLanguageAndOnboarding() = assertEquals(
        listOf("language", "interstitial:language_onboarding", "onboarding", "main"),
        firstLaunch(config(0, 0, 0, languageFlow = 1)),
    )

    @Test
    fun interstitialWhenTheIntroEnds() {
        assertEquals(
            listOf("language", "onboarding", "interstitial:onboarding_opt_1", "main"),
            firstLaunch(config(0, 0, 1)),
        )
        assertEquals(
            listOf("language", "onboarding", "interstitial:onboarding_opt_3", "premium", "main"),
            firstLaunch(config(0, 0, 3)),
        )
    }

    @Test
    fun interstitialWhenPremiumCloses() = assertEquals(
        listOf("language", "onboarding", "premium", "interstitial:premium_close", "main"),
        firstLaunch(config(0, 0, 2, closeFlow = 1)),
    )

    // ---------------------------------------------------------------- returning users

    @Test
    fun everySecondLaunchFlow() {
        val expected = mapOf(
            0 to listOf("main"),
            1 to listOf("interstitial:splash_opt_1", "main"),
            2 to listOf("appOpen", "main"),
            3 to listOf("appOpen", "main"),
            4 to listOf("premium", "main"),
            5 to listOf("interstitial:splash_opt_5", "premium", "main"),
            6 to listOf("appOpen", "premium", "main"),
        )
        for ((flow, steps) in expected) assertEquals("second_launch_flow $flow", steps, secondLaunch(config(secondLaunchFlow = flow)))
        assertEquals(
            listOf("appOpen(none)", "interstitial:splash_opt_2", "main"),
            secondLaunch(config(secondLaunchFlow = 2), appOpenShown = false),
        )
    }

    // ---------------------------------------------------------------- premium users skip the paywall

    @Test
    fun premiumUserNeverSeesPremiumOnTheFirstLaunch() {
        assertEquals(listOf("language", "onboarding", "main"), firstLaunch(config(0, 0, 2), premiumUser = true))
        assertEquals(listOf("language", "onboarding", "main"), firstLaunch(config(0, 0, 3), premiumUser = true))
        assertEquals(listOf("language", "onboarding", "main"), firstLaunch(config(4, 0, 0), premiumUser = true))
        assertEquals(listOf("onboarding", "main"), firstLaunch(config(4, 1, 2), premiumUser = true))
    }

    @Test
    fun premiumUserNeverSeesPremiumOnReturningLaunches() {
        assertEquals(listOf("main"), secondLaunch(config(secondLaunchFlow = 4), premiumUser = true))
        assertEquals(listOf("interstitial:splash_opt_5", "main"), secondLaunch(config(secondLaunchFlow = 5), premiumUser = true))
        assertEquals(listOf("appOpen", "main"), secondLaunch(config(secondLaunchFlow = 6), premiumUser = true))
    }

    @Test
    fun premiumUserJourneysWithoutPremiumStepsAreUnchanged() {
        for (flow in listOf(0, 1, 2, 3)) for (screens in 0..2) for (completion in listOf(0, 1)) {
            val c = config(flow, screens, completion)
            assertEquals(firstLaunch(c), firstLaunch(c, premiumUser = true))
        }
    }
}
