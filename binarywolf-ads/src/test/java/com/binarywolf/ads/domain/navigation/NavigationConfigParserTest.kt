package com.binarywolf.ads.domain.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class NavigationConfigParserTest {

    @Test
    fun parsesWrappedAndBareJson() {
        val bare = """{ "config_version": 2, "splash": { "show_consent": false, "second_launch_flow": 3 },
            "onboarding": { "completion_flow": 1 }, "premium": { "close_flow": 1 } }"""
        val wrapped = """{ "navigation_configuration": $bare }"""
        for (json in listOf(bare, wrapped)) {
            val config = NavigationConfigParser.parse(json)!!
            assertEquals(2, config.configVersion)
            assertFalse(config.splash.showConsent)
            assertEquals(3, config.splash.secondLaunchFlow)
            assertEquals(1, config.onboarding.completionFlow)
            assertEquals(1, config.premium.closeFlow)
        }
    }

    @Test
    fun missingSectionsUseDefaults() {
        val config = NavigationConfigParser.parse("{}")!!
        assertEquals(1, config.configVersion)
        assertEquals(0, config.splash.firstLaunchFlow)
    }

    @Test
    fun parsesTheNewKeysAndIgnoresHelpText() {
        val config = NavigationConfigParser.parse(File("../docs/navigation_configuration.json").readText())!!
        assertEquals(3, config.configVersion)
        assertEquals(true, config.splash.showConsent)
        assertEquals(3, config.splash.firstLaunchGetStartedVariant)
        assertEquals(0, config.splash.secondLaunchGetStartedVariant)
        assertEquals(0, config.splash.firstLaunchFlow)
        assertEquals(0, config.splash.firstLaunchScreens)
        assertEquals(3, config.splash.secondLaunchFlow)
        // Left out of the template on purpose: missing means 0.
        assertEquals(0, config.splash.secondLaunchAdsFromLaunch)
        assertEquals(0, config.splash.secondLaunchPremiumEvery)
        assertEquals(0, config.language.completionFlow)
        assertEquals(2, config.onboarding.completionFlow)
        assertEquals(0, config.premium.closeFlow)

        val custom = NavigationConfigParser.parse(
            """{ "splash": { "first_launch_flow": 4, "first_launch_screens": 1, "second_launch_flow": 6,
                "second_launch_ads_from_launch": 3, "second_launch_premium_every": 2 },
                "language": { "completion_flow": 1 } }"""
        )!!
        assertEquals(4, custom.splash.firstLaunchFlow)
        assertEquals(1, custom.splash.firstLaunchScreens)
        assertEquals(6, custom.splash.secondLaunchFlow)
        assertEquals(3, custom.splash.secondLaunchAdsFromLaunch)
        assertEquals(2, custom.splash.secondLaunchPremiumEvery)
        assertEquals(1, custom.language.completionFlow)
    }

    @Test
    fun invalidJsonReturnsNull() {
        assertNull(NavigationConfigParser.parse("  "))
        assertNull(NavigationConfigParser.parse("[1,2"))
    }
}
