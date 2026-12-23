package com.raydiex.ads.domain.remote_config

import android.util.Log
import com.raydiex.ads.domain.remote_config.model.AdEnvironmentConfig
import com.raydiex.ads.domain.remote_config.model.AdPlacement
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys
import com.raydiex.ads.domain.remote_config.model.NativeAdColors
import com.raydiex.ads.domain.remote_config.model.NativeAdDesign
import com.raydiex.ads.domain.remote_config.model.NativeThemePair
import com.raydiex.ads.domain.remote_config.model.RemoteAdConfig
import org.json.JSONObject
import java.util.Locale

/** Parses the ad-configuration JSON (see README) into a [RemoteAdConfig]. */
object AdConfigParser {
    private const val TAG = "AdConfigParser"

    fun parse(json: String): RemoteAdConfig? {
        if (json.isBlank()) return null
        return try {
            val root = JSONObject(json)
            RemoteAdConfig(
                configVersion = root.optInt("config_version", 0),
                debug = parseEnv(root.optJSONObject("debug_ad_configuration")),
                release = parseEnv(root.optJSONObject("release_ad_configuration")),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse ad_configuration: ${e.message}")
            null
        }
    }

    private fun parseEnv(obj: JSONObject?): AdEnvironmentConfig {
        if (obj == null) return AdEnvironmentConfig()
        val placements = LinkedHashMap<String, AdPlacement>()
        for (key in obj.keys()) {
            if (key in AdPlacementKeys.NON_PLACEMENT_KEYS) continue
            val p = obj.optJSONObject(key) ?: continue
            val points = HashSet<String>()
            p.optJSONArray("points")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val token = arr.optString(i, "").trim().lowercase(Locale.ROOT)
                    if (token.isNotEmpty()) points.add(token)
                }
            }
            placements[key] = AdPlacement(
                enable = p.optBoolean("enable", false),
                adId = p.optString("adId", ""),
                points = points,
            )
        }
        return AdEnvironmentConfig(
            adsEnabled = obj.optBoolean("ads_enabled", true),
            nativeAdRefreshTime = obj.optLong("native_ad_refresh_time", 15L),
            placements = placements,
            interstitialCount = obj.optInt("interstitial_count", 1),
            interstitialDelayMinSec = obj.optLong("interstitial_delay_min_sec", 10L),
            interstitialDelayMaxSec = obj.optLong("interstitial_delay_max_sec", 30L),
            resumeDelaySec = obj.optLong("resume_delay_sec", 5L),
            nativeAdDesign = parseDesign(obj.optJSONObject("native_ad_design")),
        )
    }

    private fun parseDesign(obj: JSONObject?): NativeAdDesign {
        if (obj == null) return NativeAdDesign()
        val overrides = LinkedHashMap<String, NativeThemePair>()
        obj.optJSONObject("overrides")?.let { ov ->
            for (key in ov.keys()) overrides[key] = parsePair(ov.optJSONObject(key))
        }
        return NativeAdDesign(default = parsePair(obj.optJSONObject("default")), overrides = overrides)
    }

    private fun parsePair(obj: JSONObject?): NativeThemePair {
        if (obj == null) return NativeThemePair()
        return NativeThemePair(
            light = parseColors(obj.optJSONObject("light")),
            dark = parseColors(obj.optJSONObject("dark")),
        )
    }

    private fun parseColors(o: JSONObject?): NativeAdColors {
        val d = NativeAdColors()
        if (o == null) return d
        fun color(key: String, default: String): String {
            val value = o.optString(key, default).trim()
            if (isColor(value)) return value
            Log.w(TAG, "native_ad_design: '$value' is not a colour for $key — using $default")
            return default
        }
        return NativeAdColors(
            ctaButtonColor = color("cta_button_color", d.ctaButtonColor),
            backgroundColor = color("background_color", d.backgroundColor),
            ctaTextColor = color("cta_text_color", d.ctaTextColor),
            headingColor = color("heading_color", d.headingColor),
            descriptionColor = color("description_color", d.descriptionColor),
            cornerRadiusDp = o.optInt("corner_radius_dp", d.cornerRadiusDp),
            adLabelBackgroundColor = color("ad_label_background_color", d.adLabelBackgroundColor),
            adLabelStrokeColor = color("ad_label_stroke_color", d.adLabelStrokeColor),
            adLabelTextColor = color("ad_label_text_color", d.adLabelTextColor),
        )
    }

    /** True for what `Color.parseColor` accepts: #RRGGBB, #AARRGGBB or a colour name. */
    private fun isColor(value: String): Boolean =
        HEX_COLOR.matches(value) || value.lowercase(Locale.ROOT) in COLOR_NAMES

    private val HEX_COLOR = Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})")
    private val COLOR_NAMES = setOf(
        "black", "darkgray", "gray", "lightgray", "white", "red", "green", "blue", "yellow", "cyan", "magenta",
        "aqua", "fuchsia", "darkgrey", "grey", "lightgrey", "lime", "maroon", "navy", "olive", "purple", "silver",
        "teal",
    )
}
