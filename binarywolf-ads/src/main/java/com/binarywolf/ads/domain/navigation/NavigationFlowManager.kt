package com.binarywolf.ads.domain.navigation

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.binarywolf.ads.domain.navigation.model.NavigationConfig
import com.binarywolf.ads.domain.utils.AdGate

/**
 * Decides where the first-run journey (Splash -> Language -> Onboarding -> Main / Premium) goes
 * and which full-screen ad runs between steps. The app performs both through [NavigationHost].
 *
 * A user is new until the intro screens (`first_launch_screens`) are done; every later launch is
 * a returning one. Call [onSplashContinue] once per app start: it also counts launches.
 *
 * Premium users (`AdMobManager.setPremium(true)`) never see the Premium step: wherever a flow would
 * open it, they go on as if they had closed it, without the close-flow ad.
 */
class NavigationFlowManager internal constructor(
    private val prefs: SharedPreferences,
    private val isPremiumUser: () -> Boolean = { AdGate.premium },
) {

    private constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    )

    /** True while the Premium screen shown before the intro (first_launch_flow 4) is open. */
    @Volatile private var premiumBeforeIntro = false

    @Volatile var config: NavigationConfig = NavigationConfig()
        private set

    @Volatile var configSource: String = SOURCE_APP_DEFAULT
        private set

    fun setConfig(config: NavigationConfig) {
        this.config = config
        configSource = SOURCE_APP_DEFAULT
    }

    fun loadFromRemoteConfig() {
        val result = RemoteConfigExtensions.loadNavigationConfig(fallback = config)
        config = result.config
        configSource = result.source
        Log.d(TAG, "loadFromRemoteConfig -> source=$configSource")
    }

    fun logConfig() {
        val s = config.splash
        listOf(
            "╔═══════════════════════════════════════════════════════════════",
            "║ NAVIGATION CONFIG    source: $configSource",
            "║ config_version: ${config.configVersion}",
            "╠─ SPLASH ──────────────────────────────────────────────────────",
            "║ show_consent        = ${s.showConsent}   (true=show UMP form on splash)",
            "║ first_launch_get_started_variant  = ${s.firstLaunchGetStartedVariant}   " +
                "(0=direct/no-button, 1=button+banner, 2=button+native, 3=button only)",
            "║ second_launch_get_started_variant = ${s.secondLaunchGetStartedVariant}   " +
                "(same meaning, for a returning user)",
            "║ first_launch_flow   = ${s.firstLaunchFlow}   " +
                "(0=intro, 1=inter→intro, 2=main, 3=open→intro, 4=premium→intro, else=main)",
            "║ first_launch_screens = ${s.firstLaunchScreens}   (0=language→onboarding, 1=onboarding only, 2=language only)",
            "║ second_launch_flow  = ${s.secondLaunchFlow}   " +
                "(0=main, 1=inter→main, 2=open→(fail:inter)→main, 3=open→main, 4=premium, 5=inter→premium, 6=open→premium)",
            "║ second_launch_ads_from_launch = ${s.secondLaunchAdsFromLaunch}   (no second-launch ad before this launch; 0=no limit)",
            "║ second_launch_premium_every   = ${s.secondLaunchPremiumEvery}   (premium step every Nth launch; 0/1=every launch)",
            "╠─ LANGUAGE ────────────────────────────────────────────────────",
            "║ completion_flow     = ${config.language.completionFlow}   (0=onboarding, 1=inter→onboarding)",
            "╠─ ONBOARDING ──────────────────────────────────────────────────",
            "║ completion_flow     = ${config.onboarding.completionFlow}   " +
                "(0=main, 1=inter→main, 2=premium, 3=inter→premium)",
            "╠─ PREMIUM ─────────────────────────────────────────────────────",
            "║ close_flow          = ${config.premium.closeFlow}   " +
                "(0=no ad, 1=inter; then intro / main (fromSplash) / finish)",
            "╠─ LAUNCH STATE (persisted) ────────────────────────────────────",
            "║ languageSelected = ${isLanguageSelected()} | onboardingDone = ${isOnboardingDone()} | " +
                "firstLaunchDone = ${prefs.getBoolean(KEY_FIRST_LAUNCH_DONE, false)} | " +
                "launches = ${prefs.getInt(KEY_LAUNCH_COUNT, 0)}",
            "║ => isFirstLaunch = ${isFirstLaunch()} | premiumUser = ${isPremiumUser()} (true = Premium step skipped)",
            "╚═══════════════════════════════════════════════════════════════",
        ).forEach { Log.d(TAG, it) }
    }

    fun isFirstLaunch(): Boolean =
        !prefs.getBoolean(KEY_FIRST_LAUNCH_DONE, false) && !(isLanguageSelected() && isOnboardingDone())

    fun isLanguageSelected(): Boolean = prefs.getBoolean(KEY_LANGUAGE_SELECTED, false)

    fun isOnboardingDone(): Boolean = prefs.getBoolean(KEY_ONBOARDING_DONE, false)

    private fun markLanguageSelected() = prefs.edit().putBoolean(KEY_LANGUAGE_SELECTED, true).apply()

    private fun markOnboardingDone() = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()

    private fun markFirstLaunchDone() = prefs.edit().putBoolean(KEY_FIRST_LAUNCH_DONE, true).apply()

    fun resetLaunchState() {
        prefs.edit()
            .remove(KEY_LANGUAGE_SELECTED)
            .remove(KEY_ONBOARDING_DONE)
            .remove(KEY_FIRST_LAUNCH_DONE)
            .remove(KEY_LAUNCH_COUNT)
            .apply()
        premiumBeforeIntro = false
    }

    fun onSplashContinue(host: NavigationHost) {
        premiumBeforeIntro = false
        val firstLaunch = isFirstLaunch()
        val launch = countLaunch(firstLaunch)
        if (firstLaunch) {
            Log.d(
                TAG,
                "splash: FIRST launch (langSelected=${isLanguageSelected()}, onboardingDone=${isOnboardingDone()}), " +
                    "flow=${config.splash.firstLaunchFlow}, screens=${config.splash.firstLaunchScreens}"
            )
            firstLaunch(host)
        } else {
            Log.d(TAG, "splash: RETURNING user, launch #$launch, flow=${config.splash.secondLaunchFlow}")
            secondLaunch(host, launch)
        }
    }

    /** Counts this app start and returns its number; the first launch is 1. */
    private fun countLaunch(firstLaunch: Boolean): Int {
        val stored = prefs.getInt(KEY_LAUNCH_COUNT, 0)
        // A returning user from before launches were counted has launched at least once already.
        val launch = (if (firstLaunch) stored else maxOf(stored, 1)) + 1
        prefs.edit().putInt(KEY_LAUNCH_COUNT, launch).apply()
        return launch
    }

    private fun firstLaunch(host: NavigationHost) {
        when (config.splash.firstLaunchFlow) {
            Flow.FIRST_INTRO -> startIntro(host)
            Flow.FIRST_INTERSTITIAL_INTRO -> host.showInterstitial("language") { startIntro(host) }
            Flow.FIRST_APP_OPEN_INTRO -> host.showAppOpenAd { startIntro(host) }
            Flow.FIRST_PREMIUM_INTRO -> if (skipPremium("before the intro")) {
                startIntro(host)
            } else {
                premiumBeforeIntro = true
                host.openPremium(true)
            }
            else -> {
                // Skipping the intro still ends the first launch, so later launches are returning ones.
                markFirstLaunchDone()
                host.openMain()
            }
        }
    }

    /** Opens the next intro screen the user has not done yet, or ends the intro. */
    private fun startIntro(host: NavigationHost) {
        val screens = config.splash.firstLaunchScreens
        when {
            screens != Flow.SCREENS_ONBOARDING_ONLY && !isLanguageSelected() -> host.openLanguage()
            screens != Flow.SCREENS_LANGUAGE_ONLY && !isOnboardingDone() -> host.openOnboarding()
            else -> finishIntro(host)
        }
    }

    /** The intro is done, so the next launch is a returning one. Runs onboarding.completion_flow. */
    private fun finishIntro(host: NavigationHost) {
        markFirstLaunchDone()
        val flow = config.onboarding.completionFlow
        if ((flow == 2 || flow == 3) && skipPremium("after the intro")) {
            host.openMain()
            return
        }
        when (flow) {
            0 -> host.openMain()
            1 -> host.showInterstitial("onboarding_opt_1") { host.openMain() }
            2 -> host.openPremium(true)
            3 -> host.showInterstitial("onboarding_opt_3") { host.openPremium(true) }
            else -> host.openMain()
        }
    }

    private fun secondLaunch(host: NavigationHost, launch: Int) {
        val plan = secondLaunchPlan(config.splash, launch).let {
            if (it.premium && skipPremium("on a returning launch")) it.copy(premium = false) else it
        }
        Log.d(TAG, "second launch #$launch: ad=${plan.ad}, premium=${plan.premium}")
        fun next() = if (plan.premium) host.openPremium(true) else host.openMain()
        when (plan.ad) {
            LaunchAd.NONE -> next()
            LaunchAd.INTERSTITIAL -> host.showInterstitial(plan.interstitialPoint) { next() }
            LaunchAd.APP_OPEN -> host.showAppOpenAd { next() }
            LaunchAd.APP_OPEN_ELSE_INTERSTITIAL -> host.showAppOpenAd { shown ->
                if (shown) next() else host.showInterstitial(plan.interstitialPoint) { next() }
            }
        }
    }

    /** True (and logged) when the user is Premium, so the Premium step is left out. */
    private fun skipPremium(where: String): Boolean {
        val skip = isPremiumUser()
        if (skip) Log.d(TAG, "premium user: Premium step $where skipped")
        return skip
    }

    /**
     * Call when the user picks a language. From the splash journey it continues the intro
     * (language.completion_flow decides whether an interstitial comes before Onboarding);
     * otherwise, for example from settings, it closes the screen.
     */
    @JvmOverloads
    fun onLanguageSelected(host: NavigationHost, fromSplash: Boolean = true) {
        markLanguageSelected()
        Log.d(TAG, "language selected, fromSplash=$fromSplash")
        if (!fromSplash) {
            host.close()
            return
        }
        val onboardingNext =
            config.splash.firstLaunchScreens != Flow.SCREENS_LANGUAGE_ONLY && !isOnboardingDone()
        when {
            !onboardingNext -> finishIntro(host)
            config.language.completionFlow == Flow.LANGUAGE_INTERSTITIAL_ONBOARDING ->
                host.showInterstitial("language_onboarding") { host.openOnboarding() }
            else -> host.openOnboarding()
        }
    }

    fun onOnboardingComplete(host: NavigationHost) {
        markOnboardingDone()
        Log.d(TAG, "onboarding complete, flow=${config.onboarding.completionFlow}")
        finishIntro(host)
    }

    /**
     * Call when the Premium screen closes, with the `fromSplash` value the flow passed to
     * openPremium. Premium shown before the intro continues to the intro; otherwise it goes to
     * Main (from the splash journey) or closes.
     */
    fun onPremiumClose(host: NavigationHost, fromSplash: Boolean) {
        val toIntro = premiumBeforeIntro && fromSplash && isFirstLaunch()
        premiumBeforeIntro = false
        Log.d(TAG, "premium close, flow=${config.premium.closeFlow}, fromSplash=$fromSplash, toIntro=$toIntro")
        fun next() = when {
            toIntro -> startIntro(host)
            fromSplash -> host.openMain()
            else -> host.close()
        }
        when (config.premium.closeFlow) {
            0 -> next()
            1 -> host.showInterstitial("premium_close") { next() }
            else -> if (toIntro) startIntro(host) else host.openMain()
        }
    }

    companion object {
        private const val TAG = "NavigationFlowManager"
        private const val PREFS = "com.binarywolf.ads.navigation"
        private const val KEY_LANGUAGE_SELECTED = "language_selected"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_FIRST_LAUNCH_DONE = "first_launch_done"
        private const val KEY_LAUNCH_COUNT = "launch_count"
        private const val SOURCE_APP_DEFAULT = "APP DEFAULT (setConfig)"

        @Volatile private var instance: NavigationFlowManager? = null

        @JvmStatic
        fun getInstance(context: Context): NavigationFlowManager =
            instance ?: synchronized(this) { instance ?: NavigationFlowManager(context).also { instance = it } }
    }
}
