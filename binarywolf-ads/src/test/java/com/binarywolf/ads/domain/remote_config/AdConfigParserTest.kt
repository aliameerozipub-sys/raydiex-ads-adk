package com.binarywolf.ads.domain.remote_config

import com.binarywolf.ads.domain.remote_config.model.AdPlacement
import com.binarywolf.ads.domain.remote_config.model.NativeAdColors
import com.binarywolf.ads.domain.utils.AdController
import com.binarywolf.ads.domain.utils.PlacementResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AdConfigParserTest {

    private val json = """
        {
          "config_version": 7,
          "debug_ad_configuration": {
            "ads_enabled": true,
            "native_ad_refresh_time": 20,
            "interstitial_count": 3,
            "home_banner": { "enable": true, "adId": "ca-app-pub-3940256099942544/6300978111", "points": [" Home ", "SETTINGS", ""] },
            "home_native": { "enable": false, "adId": "ca-app-pub-3940256099942544/2247696110" },
            "bad_id": { "enable": true, "adId": "not-an-id" },
            "native_ad_design": {
              "default": { "light": { "cta_button_color": "#111111" }, "dark": { "background_color": "#000000" } },
              "overrides": { "home_native": { "light": { "corner_radius_dp": 4 } } }
            }
          },
          "release_ad_configuration": { "ads_enabled": false }
        }
    """.trimIndent()

    @Test
    fun parsesBlocksAndSettings() {
        val config = AdConfigParser.parse(json)!!
        assertEquals(7, config.configVersion)
        val debug = config.debug
        assertEquals(20L, debug.nativeAdRefreshTime)
        assertEquals(3, debug.interstitialCount)
        assertEquals(10L, debug.interstitialDelayMinSec)
        assertEquals(3, debug.placements.size)
        assertFalse(config.release.adsEnabled)
    }

    @Test
    fun placementUsability() {
        val debug = AdConfigParser.parse(json)!!.debug
        assertTrue(debug.isEnabled("home_banner"))
        assertFalse(debug.isEnabled("home_native"))
        assertFalse(debug.isEnabled("bad_id"))
        assertFalse(debug.isEnabled("missing"))
        assertEquals(setOf("home", "settings"), debug.placement("home_banner").points)
        assertFalse(debug.isEnabled("home_banner", "  HOME"))
        assertTrue(debug.isEnabled("home_banner", "onboarding"))
    }

    @Test
    fun nativeDesignFallsBackToDefaults() {
        val design = AdConfigParser.parse(json)!!.debug.nativeAdDesign
        assertEquals("#111111", design.colorsFor("splash_native", isDark = false).ctaButtonColor)
        assertEquals("#000000", design.colorsFor("splash_native", isDark = true).backgroundColor)
        assertEquals(4, design.colorsFor("home_native", isDark = false).cornerRadiusDp)
        assertEquals(NativeAdColors().ctaButtonColor, design.colorsFor("home_native", isDark = false).ctaButtonColor)
    }

    @Test
    fun invalidJsonReturnsNull() {
        assertNull(AdConfigParser.parse(""))
        assertNull(AdConfigParser.parse("{ not json"))
    }

    @Test
    fun bundledDefaultsServeTestAdsInDebugAndNoAdsInRelease() {
        val asset = File("src/main/assets/ads_remote_config_defaults.json")
        val config = AdConfigParser.parse(asset.readText())!!
        assertEquals(29, config.debug.placements.size)
        assertTrue(config.debug.placements.values.all(AdPlacement::isUsable))
        assertTrue(config.debug.placements.values.all { it.adId.contains("3940256099942544") })

        assertFalse(config.release.adsEnabled)
        assertEquals(29, config.release.placements.size)
        assertTrue(config.release.placements.keys.none { config.release.isEnabled(it) })
    }

    @Test
    fun resolverHonoursManualMode() {
        val controller = AdController()
        assertTrue(controller.isPlacementAllowed("app_open"))
        assertEquals("manual", controller.resolvedAdId("app_open", "manual"))
        controller.adConfig = AdConfigParser.parse(json)!!.debug
        assertEquals("ca-app-pub-3940256099942544/6300978111", PlacementResolver.resolve(controller, "home_banner", "x", "T"))
        assertNull(PlacementResolver.resolve(controller, "home_banner", "Settings", "T"))
        assertTrue("home_banner:x" in PlacementResolver.observedPoints())
    }
}
