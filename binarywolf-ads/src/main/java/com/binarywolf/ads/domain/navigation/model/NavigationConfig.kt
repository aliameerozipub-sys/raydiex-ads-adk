package com.binarywolf.ads.domain.navigation.model

data class NavigationConfig @JvmOverloads constructor(
    val splash: SplashConfig = SplashConfig(),
    val onboarding: OnboardingConfig = OnboardingConfig(),
    val premium: PremiumConfig = PremiumConfig(),
    val configVersion: Int = 1,
    val language: LanguageConfig = LanguageConfig(),
)

/**
 * The splash settings of `navigation_configuration`.
 *
 * get_started_variant (interpreted by the app's splash UI):
 * 0 = direct (no button), 1 = button + banner, 2 = button + native, 3 = button only.
 *
 * [firstLaunchFlow], for a new user right after the splash: 0 = intro screens,
 * 1 = Interstitial → intro, 2 = Main (skips the intro), 3 = App-open ad → intro,
 * 4 = Premium → intro; any other value = Main.
 *
 * [firstLaunchScreens], the intro: 0 = Language → Onboarding, 1 = Onboarding only, 2 = Language only.
 *
 * [secondLaunchFlow], for a returning user: 0 = Main, 1 = Interstitial → Main,
 * 2 = App-open ad (if none, Interstitial) → Main, 3 = App-open ad → Main, 4 = Premium,
 * 5 = Interstitial → Premium, 6 = App-open ad → Premium; any other value = Main.
 *
 * [secondLaunchAdsFromLaunch]: no ad in the second-launch flow before the app's Nth launch
 * (0 = no limit). [secondLaunchPremiumEvery]: its Premium step runs only on every Nth launch
 * (0 or 1 = every launch).
 */
data class SplashConfig @JvmOverloads constructor(
    val showConsent: Boolean = true,
    val firstLaunchGetStartedVariant: Int = 0,
    val secondLaunchGetStartedVariant: Int = 0,
    val firstLaunchFlow: Int = 0,
    val secondLaunchFlow: Int = 0,
    val firstLaunchScreens: Int = 0,
    val secondLaunchAdsFromLaunch: Int = 0,
    val secondLaunchPremiumEvery: Int = 0,
)

/** [completionFlow], when Language is done and Onboarding comes next: 0 = Onboarding, 1 = Interstitial → Onboarding. */
data class LanguageConfig(val completionFlow: Int = 0)

/**
 * [completionFlow], when the intro ends (after Onboarding, or after Language when Onboarding is
 * skipped): 0 = Main, 1 = Interstitial → Main, 2 = Premium, 3 = Interstitial → Premium.
 */
data class OnboardingConfig(val completionFlow: Int = 0)

/**
 * [closeFlow], when Premium closes: 0 = no ad, 1 = Interstitial first. Then the intro (Premium
 * shown before it), Main (reached from the splash journey) or close.
 */
data class PremiumConfig(val closeFlow: Int = 0)
