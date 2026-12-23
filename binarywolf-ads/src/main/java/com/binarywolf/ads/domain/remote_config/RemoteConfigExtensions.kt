package com.binarywolf.ads.domain.remote_config

import com.binarywolf.ads.domain.core.AdMobManager

/**
 * Pushes the active Remote Config block into [adMobManager]. `ads_enabled = false` turns all ads
 * off until a later config enables them again; the app's own Premium flag is not touched.
 */
fun AdsRemoteConfig.applyToAdMobManager(adMobManager: AdMobManager, isDebug: Boolean) {
    val env = activeConfig(isDebug)
    adMobManager.attachActiveConfig(isDebug, env)
    adMobManager.setNativeAdRefreshTime(env.nativeAdRefreshTime * 1000)
    adMobManager.setInterstitialCounter(env.interstitialCount)
    adMobManager.setInterstitialAdMinTime(env.interstitialDelayMinSec)
    adMobManager.setInterstitialAdMaxTime(env.interstitialDelayMaxSec)
    adMobManager.setOpenAdResumeTime(env.resumeDelaySec)
}
