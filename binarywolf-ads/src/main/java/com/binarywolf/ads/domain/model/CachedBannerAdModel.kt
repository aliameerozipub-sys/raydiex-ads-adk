package com.binarywolf.ads.domain.model

import com.binarywolf.ads.domain.ads.type.BannerAdSizeType
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView

data class CachedBannerAdModel(
    val adView: AdView,
    val adWidth: Int,
    val adHeight: Int,
    val sizeType: BannerAdSizeType? = null,
    val loadedTime: Long = System.currentTimeMillis(),
) {
    fun isExpired(maxAgeMillis: Long = 14_400_000L): Boolean = System.currentTimeMillis() - loadedTime > maxAgeMillis

    fun matchesSize(adSize: AdSize, type: BannerAdSizeType? = null): Boolean =
        sizeType == type && adWidth == adSize.width && adHeight == adSize.height
}
