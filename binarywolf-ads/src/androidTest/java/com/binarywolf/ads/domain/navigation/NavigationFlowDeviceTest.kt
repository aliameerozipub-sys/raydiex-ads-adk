package com.binarywolf.ads.domain.navigation

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.binarywolf.ads.domain.navigation.model.LanguageConfig
import com.binarywolf.ads.domain.navigation.model.NavigationConfig
import com.binarywolf.ads.domain.navigation.model.OnboardingConfig
import com.binarywolf.ads.domain.navigation.model.PremiumConfig
import com.binarywolf.ads.domain.navigation.model.SplashConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The navigation flows on a real Android runtime: real SharedPreferences (each launch is a new
 * NavigationFlowManager reading what the previous one stored) and Android's own JSON parser.
 */
@RunWith(AndroidJUnit4::class)
class NavigationFlowDeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("navigation_device_test", Context.MODE_PRIVATE)

    @Before
    fun clearStorage() {
        prefs.edit().clear().commit()
    }

    private class RecordingHost(private val appOpenShown: Boolean = true) : NavigationHost {
        val steps = mutableListOf<String>()
        override fun openLanguage() { steps += "language" }
        override fun openOnboarding() { steps += "onboarding" }
        override fun openMain() { steps += "main" }
        override fun openPremium(fromSplash: Boolean) { steps += "premium" }
        override fun close() { steps += "close" }

        override fun showInterstitial(point: String?, onComplete: () -> Unit) {
            steps += "interstitial:$point"
            onComplete()
        }

        override fun showAppOpenAd(onComplete: (shown: Boolean) -> Unit) {
            steps += if (appOpenShown) "appOpen" else "appOpen(none)"
            onComplete(appOpenShown)
        }
    }

    /** One app start by a user who picks a language, finishes onboarding and closes Premium. */
    private fun launch(config: NavigationConfig, appOpenShown: Boolean = true): List<String> {
        val flow = NavigationFlowManager(prefs).apply { setConfig(config) }
        val host = RecordingHost(appOpenShown)
        flow.onSplashContinue(host)
        repeat(20) {
            when (val screen = host.steps.last()) {
                "language" -> flow.onLanguageSelected(host)
                "onboarding" -> flow.onOnboardingComplete(host)
                "premium" -> flow.onPremiumClose(host, fromSplash = true)
                "main" -> return host.steps
                else -> throw AssertionError("launch stopped on '$screen': ${host.steps}")
            }
        }
        throw AssertionError("launch never reached Main: ${host.steps}")
    }

    private fun freshLaunch(config: NavigationConfig): List<String> {
        prefs.edit().clear().commit()
        return launch(config)
    }

    @Test
    fun yourCurrentRemoteConfigJson() {
        val config = NavigationConfigParser.parse(USER_JSON)!!
        assertTrue(config.splash.showConsent)
        assertEquals(3, config.splash.firstLaunchGetStartedVariant)
        assertEquals(1, config.splash.firstLaunchFlow)
        assertEquals(1, config.splash.secondLaunchFlow)
        assertEquals(2, config.onboarding.completionFlow)
        assertEquals(0, config.premium.closeFlow)

        assertEquals(listOf("interstitial:language", "language", "onboarding", "premium", "main"), launch(config))
        assertEquals(listOf("interstitial:splash_opt_1", "main"), launch(config))
        assertEquals(listOf("interstitial:splash_opt_1", "main"), launch(config))
    }

    @Test
    fun recommendedConfig() {
        val config = NavigationConfig(
            splash = SplashConfig(firstLaunchFlow = 0, secondLaunchFlow = 3, secondLaunchAdsFromLaunch = 3),
            onboarding = OnboardingConfig(completionFlow = 2),
            premium = PremiumConfig(closeFlow = 1),
        )
        assertEquals(listOf("language", "onboarding", "premium", "interstitial:premium_close", "main"), launch(config))
        assertEquals("launch 2: no ad yet", listOf("main"), launch(config))
        assertEquals("launch 3", listOf("appOpen", "main"), launch(config))
    }

    @Test
    fun everyNewFirstLaunchOption() {
        assertEquals(listOf("appOpen", "language", "onboarding", "main"), freshLaunch(NavigationConfig(splash = SplashConfig(firstLaunchFlow = 3))))
        assertEquals(
            listOf("premium", "interstitial:premium_close", "language", "onboarding", "main"),
            freshLaunch(NavigationConfig(splash = SplashConfig(firstLaunchFlow = 4), premium = PremiumConfig(closeFlow = 1))),
        )
        assertEquals(listOf("onboarding", "main"), freshLaunch(NavigationConfig(splash = SplashConfig(firstLaunchScreens = 1))))
        assertEquals(listOf("language", "main"), freshLaunch(NavigationConfig(splash = SplashConfig(firstLaunchScreens = 2))))
        assertEquals(
            listOf("language", "interstitial:language_onboarding", "onboarding", "main"),
            freshLaunch(NavigationConfig(language = LanguageConfig(completionFlow = 1))),
        )
    }

    @Test
    fun appOpenThenPremiumOnEveryThirdLaunch() {
        val config = NavigationConfig(splash = SplashConfig(secondLaunchFlow = 6, secondLaunchPremiumEvery = 3))
        launch(config)
        assertEquals(
            listOf(
                listOf("appOpen", "main"),
                listOf("appOpen", "premium", "main"),
                listOf("appOpen", "main"),
                listOf("appOpen", "main"),
                listOf("appOpen", "premium", "main"),
            ),
            (2..6).map { launch(config) },
        )
    }

    @Test
    fun stateSurvivesAnAppRestart() {
        val config = NavigationConfig()
        val beforeRestart = NavigationFlowManager(prefs).apply { setConfig(config) }
        val host = RecordingHost()
        beforeRestart.onSplashContinue(host)
        beforeRestart.onLanguageSelected(host)

        // The app is killed on Onboarding; a new process reads the stored state.
        val afterRestart = NavigationFlowManager(prefs).apply { setConfig(config) }
        assertTrue(afterRestart.isFirstLaunch())
        assertTrue(afterRestart.isLanguageSelected())
        assertFalse(afterRestart.isOnboardingDone())
        val resumed = RecordingHost()
        afterRestart.onSplashContinue(resumed)
        assertEquals(listOf("onboarding"), resumed.steps)
        assertEquals(2, prefs.getInt("launch_count", 0))
    }

    @Test
    fun theRealSingletonWorksWithItsOwnStorage() {
        val flow = NavigationFlowManager.getInstance(context)
        flow.resetLaunchState()
        flow.setConfig(NavigationConfig())
        assertTrue(flow.isFirstLaunch())
        val host = RecordingHost()
        flow.onSplashContinue(host)
        assertEquals(listOf("language"), host.steps)
        flow.resetLaunchState()
    }

    private companion object {
        /** The navigation JSON exactly as pasted, help text included. */
        const val USER_JSON = """
{
  "navigation_configuration": {
    "_readme": "Flow logic only — NO ad IDs here (ads come from remote_config_json). Fields starting with _ are documentation and are ignored by the parser; keep or delete them freely.",
    "config_version": 1,
    "splash": {
      "show_consent": true,
      "_show_consent_help": "true = show Google UMP consent form on splash before continuing; false = skip it.",
      "first_launch_get_started_variant": 3,
      "second_launch_get_started_variant": 0,
      "_get_started_variant_help": "0 = direct flow, no button (navigate immediately) | 1 = 'Get Started' button + Banner ad | 2 = button + Native ad | 3 = button only.",
      "first_launch_flow": 1,
      "_first_launch_flow_help": "New user (language not selected OR onboarding not done). 0 = go to Language if not selected else Onboarding | 1 = show Interstitial, then Language/Onboarding | any other value = go straight to Main.",
      "second_launch_flow": 1,
      "_second_launch_flow_help": "Returning user (language selected AND onboarding done). 0 = Main | 1 = Interstitial then Main | 2 = App-Open ad; on success Main, on failure Interstitial then Main | 3 = App-Open ad then Main (either way) | 4 = Premium | 5 = Interstitial then Premium | any other value = Main."
    },
    "onboarding": {
      "completion_flow": 2,
      "_completion_flow_help": "Runs when Onboarding finishes. 0 = Main | 1 = Interstitial then Main | 2 = Premium | 3 = Interstitial then Premium | any other value = Main."
    },
    "premium": {
      "close_flow": 0,
      "_close_flow_help": "Runs when Premium is closed/back-pressed. 0 = if reached from splash journey go to Main else finish() | 1 = show Interstitial, then (from splash → Main, else → finish()) | any other value = Main."
    }
  }
}
"""
    }
}
