package com.binarywolf.ads.domain.remote_config.model

data class AdEnvironmentConfig(
    val adsEnabled: Boolean = true,
    /** Seconds. */
    val nativeAdRefreshTime: Long = 15L,
    val placements: Map<String, AdPlacement> = emptyMap(),
    val interstitialCount: Int = 1,
    val interstitialDelayMinSec: Long = 10L,
    val interstitialDelayMaxSec: Long = 30L,
    val resumeDelaySec: Long = 5L,
    val nativeAdDesign: NativeAdDesign = NativeAdDesign(),
) {
    fun placement(key: String): AdPlacement = placements[key] ?: AdPlacement()

    fun isEnabled(key: String): Boolean = adsEnabled && placement(key).isUsable()

    fun isEnabled(key: String, point: String?): Boolean = adsEnabled && placement(key).isUsableAt(point)

    fun adId(key: String): String = placement(key).adId
}
