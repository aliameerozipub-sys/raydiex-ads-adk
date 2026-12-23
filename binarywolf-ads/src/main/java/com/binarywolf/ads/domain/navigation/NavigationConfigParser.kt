package com.binarywolf.ads.domain.navigation

import android.util.Log
import com.binarywolf.ads.domain.navigation.model.LanguageConfig
import com.binarywolf.ads.domain.navigation.model.NavigationConfig
import com.binarywolf.ads.domain.navigation.model.OnboardingConfig
import com.binarywolf.ads.domain.navigation.model.PremiumConfig
import com.binarywolf.ads.domain.navigation.model.SplashConfig
import org.json.JSONObject

object NavigationConfigParser {
    private const val TAG = "NavigationConfigParser"
    const val KEY = "navigation_configuration"

    /** Accepts the object wrapped in a "navigation_configuration" key or bare. Keys starting with "_" are ignored. */
    fun parse(json: String): NavigationConfig? {
        if (json.isBlank()) return null
        return try {
            val root = JSONObject(json)
            val cfg = root.optJSONObject(KEY) ?: root
            NavigationConfig(
                splash = parseSplash(cfg.optJSONObject("splash")),
                onboarding = parseOnboarding(cfg.optJSONObject("onboarding")),
                premium = parsePremium(cfg.optJSONObject("premium")),
                configVersion = cfg.optInt("config_version", 1),
                language = parseLanguage(cfg.optJSONObject("language")),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse navigation_configuration: ${e.message}")
            null
        }
    }

    private fun parseSplash(o: JSONObject?): SplashConfig {
        if (o == null) return SplashConfig()
        return SplashConfig(
            showConsent = o.optBoolean("show_consent", true),
            firstLaunchGetStartedVariant = o.optInt("first_launch_get_started_variant", 0),
            secondLaunchGetStartedVariant = o.optInt("second_launch_get_started_variant", 0),
            firstLaunchFlow = o.optInt("first_launch_flow", 0),
            secondLaunchFlow = o.optInt("second_launch_flow", 0),
            firstLaunchScreens = o.optInt("first_launch_screens", 0),
            secondLaunchAdsFromLaunch = o.optInt("second_launch_ads_from_launch", 0),
            secondLaunchPremiumEvery = o.optInt("second_launch_premium_every", 0),
        )
    }

    private fun parseLanguage(o: JSONObject?): LanguageConfig =
        if (o == null) LanguageConfig() else LanguageConfig(o.optInt("completion_flow", 0))

    private fun parseOnboarding(o: JSONObject?): OnboardingConfig =
        if (o == null) OnboardingConfig() else OnboardingConfig(o.optInt("completion_flow", 0))

    private fun parsePremium(o: JSONObject?): PremiumConfig =
        if (o == null) PremiumConfig() else PremiumConfig(o.optInt("close_flow", 0))
}
