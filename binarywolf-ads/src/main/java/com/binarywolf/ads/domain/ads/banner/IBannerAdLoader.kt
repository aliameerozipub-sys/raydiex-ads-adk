package com.binarywolf.ads.domain.ads.banner

import android.app.Activity
import android.widget.FrameLayout
import com.binarywolf.ads.domain.ads.listeners.OnSuccessListener
import com.binarywolf.ads.domain.ads.type.BannerAdSizeType
import com.facebook.shimmer.ShimmerFrameLayout

/**
 * Note the parameter order: [showAdaptiveBanner] takes (activity, shimmer, frame, ...), the
 * MemRec and Collapsable variants take (activity, frame, shimmer, ...). Prefer named arguments.
 */
interface IBannerAdLoader {
    fun showAdaptiveBanner(
        activity: Activity,
        shimmerFrameLayout: ShimmerFrameLayout? = null,
        frameLayout: FrameLayout,
        adUnitId: String,
        timeoutMillis: Long = 0L,
        adSizeType: BannerAdSizeType = BannerAdSizeType.LARGE_ANCHORED,
        inlineMaxHeightDp: Int = 60,
        onAdLoaded: OnSuccessListener<Boolean>? = null,
    )

    fun showMemRecBanner(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout? = null,
        adUnitId: String,
        timeoutMillis: Long = 0L,
        onAdLoaded: OnSuccessListener<Boolean>? = null,
    )

    fun showCollapsableBanner(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout? = null,
        adUnitId: String,
        isTop: Boolean,
        timeoutMillis: Long = 0L,
        adSizeType: BannerAdSizeType = BannerAdSizeType.LARGE_ANCHORED,
        inlineMaxHeightDp: Int = 60,
        onAdLoaded: OnSuccessListener<Boolean>? = null,
    )

    fun isAdLoaded(adUnitId: String): Boolean

    fun destroy()

    fun destroy(adUnitId: String)
}
