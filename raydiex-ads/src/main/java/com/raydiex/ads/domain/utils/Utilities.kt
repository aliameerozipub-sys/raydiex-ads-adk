package com.raydiex.ads.domain.utils

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.raydiex.ads.domain.ads.type.BannerAdSizeType
import com.raydiex.ads.domain.consent.ConsentGate
import com.raydiex.ads.domain.core.initGate
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize

object Utilities {
    private const val TAG = "AdsUtilities"

    /** True when the active network (Wi-Fi, cellular, Ethernet, VPN, ...) offers internet access. */
    fun isNetworkAvailable(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            Log.d("TAG", "isNetworkAvailable: ${e.message}")
            false
        }
    }

    /**
     * False for Premium users, when Remote Config disabled ads, without internet, while consent
     * does not allow ad requests yet (once the app uses AdsConsentManager), or when the SDK was never
     * initialized.
     */
    fun shouldShowAd(context: Context?): Boolean {
        if (AdGate.adsOff || !isNetworkAvailable(context)) return false
        if (!ConsentGate.allowsAdRequests()) {
            Log.d("ConsentGate", "Monetization :- Ad request held back until consent allows ads (canRequestAds() is false)")
            return false
        }
        if (!initGate.canRequestAds) {
            Log.e(TAG, "Monetization :- No ads: call AdMobManager.initWithRemoteConfig() or initialize() first (or it failed)")
            return false
        }
        return true
    }

    @Suppress("DEPRECATION")
    fun getAdSize(
        activity: Activity,
        type: BannerAdSizeType = BannerAdSizeType.LARGE_ANCHORED,
        inlineMaxHeightDp: Int = 60,
    ): AdSize {
        val metrics = activity.resources.displayMetrics
        val adWidth = (metrics.widthPixels / metrics.density).toInt()
        return when (type) {
            BannerAdSizeType.LARGE_ANCHORED -> AdSize.getLargeAnchoredAdaptiveBannerAdSize(activity, adWidth)
            BannerAdSizeType.ANCHORED_ADAPTIVE ->
                AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, adWidth)
            BannerAdSizeType.INLINE_ADAPTIVE -> AdSize.getInlineAdaptiveBannerAdSize(adWidth, inlineMaxHeightDp)
        }
    }

    fun convertMillisToSeconds(millis: Long): Long = millis / 1000
}
