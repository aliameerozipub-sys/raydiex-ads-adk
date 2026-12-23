package com.binarywolf.ads.domain.navigation

import com.binarywolf.ads.domain.navigation.model.SplashConfig

/** Values of the `navigation_configuration` flow fields. */
internal object Flow {
    // splash.first_launch_flow
    const val FIRST_INTRO = 0
    const val FIRST_INTERSTITIAL_INTRO = 1
    const val FIRST_MAIN = 2
    const val FIRST_APP_OPEN_INTRO = 3
    const val FIRST_PREMIUM_INTRO = 4

    // splash.first_launch_screens
    const val SCREENS_LANGUAGE_ONBOARDING = 0
    const val SCREENS_ONBOARDING_ONLY = 1
    const val SCREENS_LANGUAGE_ONLY = 2

    // language.completion_flow
    const val LANGUAGE_ONBOARDING = 0
    const val LANGUAGE_INTERSTITIAL_ONBOARDING = 1

    // splash.second_launch_flow
    const val SECOND_MAIN = 0
    const val SECOND_INTERSTITIAL_MAIN = 1
    const val SECOND_APP_OPEN_ELSE_INTERSTITIAL_MAIN = 2
    const val SECOND_APP_OPEN_MAIN = 3
    const val SECOND_PREMIUM = 4
    const val SECOND_INTERSTITIAL_PREMIUM = 5
    const val SECOND_APP_OPEN_PREMIUM = 6
}

/** The full-screen ad a returning launch shows right after the splash. */
internal enum class LaunchAd { NONE, INTERSTITIAL, APP_OPEN, APP_OPEN_ELSE_INTERSTITIAL }

/** A returning launch: an ad step (with its interstitial point), then Premium or Main. */
internal data class SecondLaunchPlan(
    val ad: LaunchAd,
    val premium: Boolean,
    val interstitialPoint: String? = null,
)

/**
 * The plan for a returning user's [launch] (the app's launch number; the first launch is 1).
 * The ad step is dropped before `second_launch_ads_from_launch`, and the Premium step runs only on
 * every `second_launch_premium_every`-th launch.
 */
internal fun secondLaunchPlan(splash: SplashConfig, launch: Int): SecondLaunchPlan {
    val flow = when (splash.secondLaunchFlow) {
        Flow.SECOND_INTERSTITIAL_MAIN -> SecondLaunchPlan(LaunchAd.INTERSTITIAL, false, "splash_opt_1")
        Flow.SECOND_APP_OPEN_ELSE_INTERSTITIAL_MAIN ->
            SecondLaunchPlan(LaunchAd.APP_OPEN_ELSE_INTERSTITIAL, false, "splash_opt_2")
        Flow.SECOND_APP_OPEN_MAIN -> SecondLaunchPlan(LaunchAd.APP_OPEN, false)
        Flow.SECOND_PREMIUM -> SecondLaunchPlan(LaunchAd.NONE, true)
        Flow.SECOND_INTERSTITIAL_PREMIUM -> SecondLaunchPlan(LaunchAd.INTERSTITIAL, true, "splash_opt_5")
        Flow.SECOND_APP_OPEN_PREMIUM -> SecondLaunchPlan(LaunchAd.APP_OPEN, true)
        else -> SecondLaunchPlan(LaunchAd.NONE, false)
    }
    val adsAllowed = launch >= splash.secondLaunchAdsFromLaunch
    val every = splash.secondLaunchPremiumEvery
    val premiumDue = every <= 1 || launch % every == 0
    return flow.copy(
        ad = if (adsAllowed) flow.ad else LaunchAd.NONE,
        premium = flow.premium && premiumDue,
    )
}
