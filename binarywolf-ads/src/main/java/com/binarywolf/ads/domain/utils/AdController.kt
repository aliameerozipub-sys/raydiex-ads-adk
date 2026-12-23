package com.binarywolf.ads.domain.utils

import com.binarywolf.ads.domain.remote_config.model.AdEnvironmentConfig

/** Mutable state shared by every loader of one AdMobManager. */
class AdController {
    /** Seconds the app must stay in background before a resume ad. */
    @JvmField var openAdResumeTime: Long = 5L
    /** Seconds, min gap between interstitials. */
    @JvmField var interstitialAdMinTime: Long = 0L
    /** Seconds, max gap between interstitials. */
    @JvmField var interstitialAdMaxTime: Long = 0L
    /** Milliseconds between native refreshes. */
    @JvmField var nativeAdRefreshTime: Long = 0L
    @JvmField var interstitialCounter: Int = 0
    @JvmField var shouldShowOpenAd: Boolean = true
    @JvmField var shouldShowResumeAd: Boolean = true
    /** Manual app-open (start) ad unit, used only when there are no Remote Config placements. */
    @JvmField var appOpenAdStartId: String = ""
    /** Manual resume ad unit, used only when there are no Remote Config placements. */
    @JvmField var appOpenAdResumeId: String = ""
    /** True while a splash screen owns the UI (resume ads suppressed). */
    @JvmField var isSplash: Boolean = false
    @JvmField var isDebug: Boolean = false
    @JvmField var adsEnabled: Boolean = true
    @JvmField var adConfig: AdEnvironmentConfig = AdEnvironmentConfig()

    fun placementId(key: String): String = adConfig.adId(key)

    fun isPlacementEnabled(key: String): Boolean = adConfig.isEnabled(key)

    fun isPlacementEnabled(key: String, point: String?): Boolean = adConfig.isEnabled(key, point)

    /** No Remote Config placements at all means manual-id mode: everything is allowed. */
    fun isPlacementAllowed(key: String): Boolean = adConfig.placements.isEmpty() || adConfig.isEnabled(key)

    fun resolvedAdId(key: String, manualId: String): String =
        if (adConfig.placements.isEmpty()) manualId else adConfig.adId(key)
}
