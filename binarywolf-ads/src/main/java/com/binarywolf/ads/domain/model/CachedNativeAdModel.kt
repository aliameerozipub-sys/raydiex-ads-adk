package com.binarywolf.ads.domain.model

import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd

data class CachedNativeAdModel(
    val ad: NativeAd,
    val loadedTime: Long = System.currentTimeMillis(),
    /** 0 = never shown; set on first display. */
    var firstShownTime: Long = 0L,
) {
    /** Google's native ads expire an hour after loading. */
    fun isExpired(maxAgeMillis: Long = 3_600_000L): Boolean = System.currentTimeMillis() - loadedTime > maxAgeMillis

    fun needsRefresh(refreshIntervalMs: Long = 0L): Boolean =
        refreshIntervalMs > 0 && firstShownTime != 0L &&
            System.currentTimeMillis() - firstShownTime > refreshIntervalMs
}
