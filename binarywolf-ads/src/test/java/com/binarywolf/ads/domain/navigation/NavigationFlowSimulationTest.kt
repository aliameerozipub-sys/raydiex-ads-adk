package com.binarywolf.ads.domain.navigation

import com.binarywolf.ads.domain.navigation.model.LanguageConfig
import com.binarywolf.ads.domain.navigation.model.NavigationConfig
import com.binarywolf.ads.domain.navigation.model.OnboardingConfig
import com.binarywolf.ads.domain.navigation.model.PremiumConfig
import com.binarywolf.ads.domain.navigation.model.SplashConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Runs every combination of navigation settings through several app launches and checks each
 * launch against the documented behaviour (README table and docs/navigation_configuration.json).
 * The expected steps are worked out here from the docs, independently of NavigationFlowManager.
 */
class NavigationFlowSimulationTest {

    private val firstFlows = listOf(0, 1, 2, 3, 4, 7)
    private val screenOptions = listOf(0, 1, 2, 5)
    private val languageFlows = listOf(0, 1)
    private val completionFlows = listOf(0, 1, 2, 3, 8)
    private val closeFlows = listOf(0, 1, 6)
    private val secondFlows = listOf(0, 1, 2, 3, 4, 5, 6, 9)
    private val adsFromOptions = listOf(0, 3)
    private val premiumEveryOptions = listOf(0, 1, 3)

    private fun forEveryConfig(block: (NavigationConfig, Boolean) -> Unit): Int {
        var count = 0
        for (first in firstFlows) for (screens in screenOptions) for (language in languageFlows)
        for (completion in completionFlows) for (close in closeFlows) for (second in secondFlows)
        for (adsFrom in adsFromOptions) for (premiumEvery in premiumEveryOptions) for (appOpenShown in listOf(true, false)) {
            val config = NavigationConfig(
                splash = SplashConfig(
                    firstLaunchFlow = first,
                    secondLaunchFlow = second,
                    firstLaunchScreens = screens,
                    secondLaunchAdsFromLaunch = adsFrom,
                    secondLaunchPremiumEvery = premiumEvery,
                ),
                onboarding = OnboardingConfig(completion),
                premium = PremiumConfig(close),
                language = LanguageConfig(language),
            )
            block(config, appOpenShown)
            count++
        }
        return count
    }

    /**
     * One app start (a new process) by a user who picks a language, finishes onboarding and
     * closes Premium. Returns the screens and ads shown; stops early on [quitOn].
     */
    private fun launch(prefs: FakePrefs, config: NavigationConfig, appOpenShown: Boolean, quitOn: String? = null): List<String> {
        val flow = NavigationFlowManager(prefs).apply { setConfig(config) }
        val host = FakeHost(appOpenShown)
        flow.onSplashContinue(host)
        repeat(20) {
            when (val screen = host.steps.last()) {
                quitOn -> return host.steps
                "language" -> flow.onLanguageSelected(host)
                "onboarding" -> flow.onOnboardingComplete(host)
                "premium" -> flow.onPremiumClose(host, fromSplash = true)
                "main" -> return host.steps
                else -> throw AssertionError("launch stopped on '$screen': ${host.steps} with $config")
            }
        }
        throw AssertionError("launch never reached Main: ${host.steps} with $config")
    }

    // ---------------------------------------------------------------- the documented behaviour

    private fun appOpen(shown: Boolean) = if (shown) "appOpen" else "appOpen(none)"

    private fun premiumClosing(c: NavigationConfig) =
        if (c.premium.closeFlow == 1) listOf("interstitial:premium_close") else emptyList()

    /** Premium opened by the journey (not before the intro): closing it goes to Main. */
    private fun premiumThenMain(c: NavigationConfig) = listOf("premium") + premiumClosing(c) + "main"

    /** The intro screens still to do, then onboarding.completion_flow. */
    private fun intro(c: NavigationConfig, languageDone: Boolean = false): List<String> {
        val hasLanguage = c.splash.firstLaunchScreens != 1
        val hasOnboarding = c.splash.firstLaunchScreens != 2
        val steps = mutableListOf<String>()
        if (hasLanguage && !languageDone) {
            steps += "language"
            if (hasOnboarding && c.language.completionFlow == 1) steps += "interstitial:language_onboarding"
        }
        if (hasOnboarding) steps += "onboarding"
        return steps + when (c.onboarding.completionFlow) {
            0 -> listOf("main")
            1 -> listOf("interstitial:onboarding_opt_1", "main")
            2 -> premiumThenMain(c)
            3 -> listOf("interstitial:onboarding_opt_3") + premiumThenMain(c)
            else -> listOf("main")
        }
    }

    private fun expectedFirstLaunch(c: NavigationConfig, shown: Boolean, languageDone: Boolean = false): List<String> =
        when (c.splash.firstLaunchFlow) {
            0 -> intro(c, languageDone)
            1 -> listOf("interstitial:language") + intro(c, languageDone)
            3 -> listOf(appOpen(shown)) + intro(c, languageDone)
            4 -> listOf("premium") + premiumClosing(c) + intro(c, languageDone)
            else -> listOf("main")
        }

    private fun expectedReturningLaunch(c: NavigationConfig, launch: Int, shown: Boolean): List<String> {
        val s = c.splash
        val adSteps = if (launch < s.secondLaunchAdsFromLaunch) emptyList() else when (s.secondLaunchFlow) {
            1 -> listOf("interstitial:splash_opt_1")
            2 -> if (shown) listOf("appOpen") else listOf("appOpen(none)", "interstitial:splash_opt_2")
            3, 6 -> listOf(appOpen(shown))
            5 -> listOf("interstitial:splash_opt_5")
            else -> emptyList()
        }
        val premiumDue = s.secondLaunchPremiumEvery <= 1 || launch % s.secondLaunchPremiumEvery == 0
        val withPremium = s.secondLaunchFlow in setOf(4, 5, 6) && premiumDue
        return adSteps + if (withPremium) premiumThenMain(c) else listOf("main")
    }

    private fun check(expected: List<String>, actual: List<String>, what: () -> String) {
        if (expected != actual) throw AssertionError("${what()}\nexpected: $expected\nactual:   $actual")
    }

    // ---------------------------------------------------------------- tests

    @Test
    fun everyCombinationFollowsTheDocumentedFlowsOverSixLaunches() {
        val combinations = forEveryConfig { config, shown ->
            val prefs = FakePrefs()
            for (n in 1..6) {
                val steps = launch(prefs, config, shown)
                val expected = if (n == 1) expectedFirstLaunch(config, shown) else expectedReturningLaunch(config, n, shown)
                check(expected, steps) { "launch $n, appOpenShown=$shown, $config" }
                check(listOf("$n"), listOf("${prefs.values["launch_count"]}")) { "launch count after launch $n" }
            }
        }
        assertEquals(69_120, combinations)
    }

    @Test
    fun aUserWhoQuitsDuringTheIntroPicksUpWhereTheyLeftOff() {
        forEveryConfig { config, shown ->
            if (config.splash.firstLaunchFlow !in setOf(0, 1, 3, 4)) return@forEveryConfig
            val screens = config.splash.firstLaunchScreens

            // Quit on the first intro screen: the next start is a first launch again.
            val first = if (screens == 1) "onboarding" else "language"
            FakePrefs().let { prefs ->
                launch(prefs, config, shown, quitOn = first)
                check(expectedFirstLaunch(config, shown), launch(prefs, config, shown)) { "after quitting on $first, $config" }
                check(expectedReturningLaunch(config, 3, shown), launch(prefs, config, shown)) { "launch 3 after resuming, $config" }
            }

            // Quit on Onboarding after picking a language: the next start goes straight to Onboarding.
            if (screens == 0 || screens == 5) {
                FakePrefs().let { prefs ->
                    launch(prefs, config, shown, quitOn = "onboarding")
                    check(expectedFirstLaunch(config, shown, languageDone = true), launch(prefs, config, shown)) {
                        "after quitting on onboarding, $config"
                    }
                }
            }
        }
    }

    @Test
    fun premiumBeforeTheIntroWithPremiumAfterItShowsPremiumTwice() {
        val config = NavigationConfig(
            splash = SplashConfig(firstLaunchFlow = 4),
            onboarding = OnboardingConfig(completionFlow = 2),
        )
        assertEquals(
            listOf("premium", "language", "onboarding", "premium", "main"),
            launch(FakePrefs(), config, appOpenShown = true),
        )
    }
}
