package com.binarywolf.ads.domain.ads.native_ad

import androidx.lifecycle.LifecycleOwner
import com.binarywolf.ads.domain.ads.listeners.OnSuccessListener
import com.binarywolf.ads.domain.ads.listeners.OnSuccessListenerNative
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd

interface INativeAdLoader {
    fun loadAd(
        adUnitId: String,
        timeoutMillis: Long = 0L,
        forceRefresh: Boolean = false,
        startVideoMuted: Boolean = true,
        onSuccessListener: OnSuccessListenerNative<Boolean, NativeAd>? = null,
    )

    fun loadAndShow(
        adUnitId: String,
        builder: NativeAdBuilder,
        forceLoadNewAd: Boolean = false,
        timeoutMillis: Long = 0L,
        startVideoMuted: Boolean = true,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    )

    fun showPreloadedAd(
        lifecycleOwner: LifecycleOwner,
        builder: NativeAdBuilder,
        adUnitId: String,
        startVideoMuted: Boolean = true,
        onSuccessListener: ((success: Boolean) -> Unit)? = null,
    )

    fun destroy(adUnitId: String? = null)

    fun isAdLoaded(adUnitId: String): Boolean
}
