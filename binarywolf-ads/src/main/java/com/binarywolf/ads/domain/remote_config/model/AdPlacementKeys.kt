package com.binarywolf.ads.domain.remote_config.model

object AdPlacementKeys {
    const val APP_OPEN = "app_open"
    const val APP_OPEN_RESUME = "app_open_resume"

    const val SPLASH_INTERSTITIAL = "splash_interstitial"
    const val INTERNAL_APP_INTERSTITIAL = "internal_app_interstitial"
    const val LANGUAGE_INTERSTITIAL = "language_interstitial"
    const val ONBOARDING_INTERSTITIAL = "onboarding_interstitial"
    const val PREMIUM_CLOSE_INTERSTITIAL = "premium_close_interstitial"
    const val BACKPRESS_INTERSTITIAL = "backpress_interstitial"
    const val RESUME_APP_INTERSTITIAL = "resume_app_interstitial"

    const val SPLASH_NATIVE = "splash_native"
    const val LANGUAGE_NATIVE = "language_native"
    const val ONBOARDING_NATIVE = "onboarding_native"
    const val HOME_NATIVE = "home_native"
    const val INTERNAL_APP_NATIVE = "internal_app_native"
    const val EXIT_APP_NATIVE = "exit_app_native"
    const val LIST_ITEMS_NATIVE = "list_items_native"
    const val FULL_SCREEN_NATIVE = "full_screen_native"

    const val SPLASH_BANNER = "splash_banner"
    const val LANGUAGE_BANNER = "language_banner"
    const val ONBOARDING_BANNER = "onboarding_banner"
    const val HOME_BANNER = "home_banner"
    const val INTERNAL_APP_BANNER = "internal_app_banner"
    const val COLLAPSIBLE_BANNER = "collapsible_banner"
    const val LIST_ITEMS_BANNER = "list_items_banner"
    const val EXIT_APP_BANNER = "exit_app_banner"

    const val PREMIUM_ITEM_REWARDED_VIDEO = "premium_item_rewarded_video"
    const val PREMIUM_ITEM_REWARDED_INTERSTITIAL = "premium_item_rewarded_interstitial"
    const val ON_ACTION_REWARDED_VIDEO = "on_action_rewarded_video"
    const val ON_ACTION_REWARDED_INTERSTITIAL = "on_action_rewarded_interstitial"

    /** Block-level keys that are settings, not placements. */
    val NON_PLACEMENT_KEYS: Set<String> = setOf(
        "ads_enabled",
        "native_ad_refresh_time",
        "interstitial_count",
        "interstitial_delay_min_sec",
        "interstitial_delay_max_sec",
        "resume_delay_sec",
        "native_ad_design",
    )
}
