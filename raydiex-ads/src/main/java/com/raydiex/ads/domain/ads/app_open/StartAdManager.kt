package com.raydiex.ads.domain.ads.app_open

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.raydiex.ads.domain.ads.listeners.OnSuccessListener
import com.raydiex.ads.domain.analytics.AdsAnalytics
import com.raydiex.ads.domain.annotations.AdUnitIdValidator
import com.raydiex.ads.domain.consent.ConsentGate
import com.raydiex.ads.domain.core.initGate
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys
import com.raydiex.ads.domain.utils.AdController
import com.raydiex.ads.domain.utils.AdGate
import com.raydiex.ads.domain.utils.AnalyticsManager
import com.raydiex.ads.domain.utils.isOnScreen
import com.raydiex.ads.domain.utils.onMain
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAd
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The splash/start app-open ad (placement "app_open"). Not reloaded automatically after it is shown. */
class StartAdManager(
    private val application: Application,
    private val adController: AdController,
    private val onAdShown: () -> Unit = {},
) {
    private var appOpenAd: AppOpenAd? = null
    private var isLoadingAd = false
    private var loadTime = 0L
    private var loadedAdUnitId = ""

    /** Callers waiting for the in-flight load. */
    private val loadListeners = mutableListOf<OnSuccessListener<Boolean>>()

    /**
     * Loads the start ad. The callback is true when an ad is ready, whether it was just loaded or
     * already loaded; a call made while a load is in flight gets that load's result.
     */
    fun loadAd(context: Context, onSuccessListener: OnSuccessListener<Boolean>?) {
        if (!isPlacementUsable()) {
            onSuccessListener?.onSuccess(false)
            return
        }
        if (isAdAvailable()) {
            onSuccessListener?.onSuccess(true)
            return
        }
        if (!ConsentGate.allowsAdRequests()) {
            Log.d(TAG, "Monetization :- OpenAd Start - waiting for consent (canRequestAds() is false) — skipping.")
            onSuccessListener?.onSuccess(false)
            return
        }
        if (!initGate.canRequestAds) {
            Log.e(TAG, "Monetization :- OpenAd Start - the SDK is not initialized — skipping.")
            onSuccessListener?.onSuccess(false)
            return
        }
        if (initGate.defer { loadAd(context, onSuccessListener) }) return
        onSuccessListener?.let { loadListeners.add(it) }
        if (isLoadingAd) return
        isLoadingAd = true
        loadedAdUnitId = resolvedAdUnitId()
        AppOpenAd.load(AdRequest.Builder(loadedAdUnitId).build(), createLoadCallback())
    }

    private fun notifyLoadListeners(loaded: Boolean) {
        val listeners = loadListeners.toList()
        loadListeners.clear()
        listeners.forEach { it.onSuccess(loaded) }
    }

    fun showAd(
        activity: Activity?,
        onShowAdCompleteListener: OnSuccessListener<Boolean>,
        onStateChange: (Boolean) -> Unit,
    ) {
        if (activity != null && isAdAvailable() && isPlacementUsable()) {
            if (!adController.shouldShowOpenAd) {
                Log.d(TAG, "Monetization :- OpenAd Start - blocked via shouldShowOpenAd (another full-screen ad is showing).")
                onShowAdCompleteListener.onSuccess(false)
            } else if (!activity.isOnScreen()) {
                Log.d(TAG, "Monetization :- OpenAd Start - the app is not on screen — ad kept for the next call.")
                onShowAdCompleteListener.onSuccess(false)
            } else {
                setupAdCallbacks(onShowAdCompleteListener, onStateChange)
                onStateChange(true)
                appOpenAd?.show(activity)
            }
        } else {
            onShowAdCompleteListener.onSuccess(false)
        }
    }

    fun isAdAvailable(): Boolean = appOpenAd != null && !isAdExpired()

    private fun resolvedAdUnitId(): String =
        adController.resolvedAdId(AdPlacementKeys.APP_OPEN, adController.appOpenAdStartId)

    private fun isPlacementUsable(): Boolean = when {
        AdGate.adsOff -> {
            Log.d(TAG, "Monetization :- OpenAd Start - skipped (premium user or ads disabled by Remote Config).")
            false
        }
        !adController.isPlacementAllowed(AdPlacementKeys.APP_OPEN) -> {
            Log.d(TAG, "Monetization :- OpenAd Start - placement 'app_open' disabled — skipping.")
            false
        }
        !AdUnitIdValidator.isValidAdUnitId(resolvedAdUnitId()) -> {
            Log.w(TAG, "Monetization :- OpenAd Start - invalid ad unit ID '${resolvedAdUnitId()}' — skipping.")
            false
        }
        else -> true
    }

    fun destroy() {
        appOpenAd?.destroy()
        appOpenAd = null
        isLoadingAd = false
        loadTime = 0L
        notifyLoadListeners(false)
    }

    private fun isAdExpired(): Boolean = SystemClock.elapsedRealtime() - loadTime > AD_EXPIRATION_TIME_MS

    private fun createLoadCallback() =
        object : AdLoadCallback<AppOpenAd> {
            override fun onAdLoaded(ad: AppOpenAd) = onMain {
                appOpenAd = ad
                isLoadingAd = false
                loadTime = SystemClock.elapsedRealtime()
                notifyLoadListeners(true)
                Log.d(TAG, "Monetization :- OpenAd Start - onAdLoaded.")
            }

            override fun onAdFailedToLoad(adError: LoadAdError) = onMain {
                isLoadingAd = false
                notifyLoadListeners(false)
                Log.d(TAG, "Monetization :- OpenAd Start - onAdFailedToLoad: ${adError.message}")
            }
        }

    private fun setupAdCallbacks(
        onShowAdCompleteListener: OnSuccessListener<Boolean>,
        onStateChange: (Boolean) -> Unit,
    ) {
        appOpenAd?.adEventCallback = object : AppOpenAdEventCallback {
            override fun onAdDismissedFullScreenContent() = onMain {
                appOpenAd = null
                onStateChange(false)
                onAdShown()
                Log.d(TAG, "Monetization :- OpenAd Start - onAdDismissedFullScreenContent.")
                AnalyticsManager.getInstance(application).sendAnalytics("ad_dismissed", "OpenAd_Start")
                onShowAdCompleteListener.onSuccess(true)
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) = onMain {
                appOpenAd = null
                onStateChange(false)
                Log.d(
                    TAG,
                    "Monetization :- OpenAd Start - onAdFailedToShowFullScreenContent: ${fullScreenContentError.message}"
                )
                onShowAdCompleteListener.onSuccess(false)
            }

            override fun onAdShowedFullScreenContent() {
                AnalyticsManager.getInstance(application).sendAnalytics("ad_shown", "OpenAd_Start")
                Log.d(TAG, "Monetization :- OpenAd Start - onAdShowedFullScreenContent.")
            }

            override fun onAdPaid(value: AdValue) {
                CoroutineScope(Dispatchers.IO).launch {
                    AdsAnalytics.logAppsFlyerRevenue(loadedAdUnitId, "OpenAd_Start", value, application)
                }
            }
        }
    }

    companion object {
        private const val TAG = "StartAdManager"
        private const val AD_EXPIRATION_TIME_MS = 14_400_000L
    }
}
