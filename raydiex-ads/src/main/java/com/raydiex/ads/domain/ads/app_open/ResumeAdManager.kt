package com.raydiex.ads.domain.ads.app_open

import android.app.Activity
import android.app.Application
import android.content.Context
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
import com.raydiex.ads.domain.utils.PreloadSessions
import com.raydiex.ads.domain.utils.Utilities
import com.raydiex.ads.domain.utils.isOnScreen
import com.raydiex.ads.domain.utils.onMain
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAd
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdPreloader
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.PreloadCallback
import com.google.android.libraries.ads.mobile.sdk.common.PreloadConfiguration
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** The resume ad (placement "app_open_resume"), preloaded with [AppOpenAdPreloader] (buffer 1). */
class ResumeAdManager(
    private val application: Application,
    private val adController: AdController,
    private val onAdShown: () -> Unit = {},
) {
    private val preloads = PreloadSessions()

    fun loadAd(context: Context, onSuccessListener: OnSuccessListener<Boolean>? = null) {
        if (!isPlacementUsable()) {
            onSuccessListener?.onSuccess(false)
            return
        }
        val adUnitId = resolvedAdUnitId()
        when {
            isAdAvailable() -> {
                log("LOAD SKIPPED: an ad is already in the buffer for $adUnitId.")
                onSuccessListener?.onSuccess(false)
            }
            preloads.isActive(adUnitId) -> {
                log("LOAD SKIPPED: a preload is already in flight for $adUnitId.")
                onSuccessListener?.onSuccess(false)
            }
            !Utilities.isNetworkAvailable(application) -> {
                log("no network — skipping preload, will retry on next pause.")
                onSuccessListener?.onSuccess(false)
            }
            !ConsentGate.allowsAdRequests() -> {
                log("waiting for consent (canRequestAds() is false) — skipping preload.")
                onSuccessListener?.onSuccess(false)
            }
            !initGate.canRequestAds -> {
                log("the SDK is not initialized — skipping preload.")
                onSuccessListener?.onSuccess(false)
            }
            initGate.defer { loadAd(context, onSuccessListener) } -> log("waiting for the SDK to initialize.")
            else -> {
                // Only a failed session is left here; start over, so this call gets an answer.
                stopPreloadBuffer(adUnitId)
                val session = preloads.start(adUnitId)
                val delivered = AtomicBoolean(false)
                log("LOAD START: preloading $adUnitId (bufferSize=1)")
                val config = PreloadConfiguration(AdRequest.Builder(adUnitId).build(), 1)
                val started = AppOpenAdPreloader.start(adUnitId, config, object : PreloadCallback {
                    override fun onAdPreloaded(preloadId: String, responseInfo: ResponseInfo) = onMain {
                        preloads.loaded(adUnitId, session)
                        log("preloaded for $preloadId")
                        if (delivered.compareAndSet(false, true)) onSuccessListener?.onSuccess(true)
                    }

                    override fun onAdFailedToPreload(preloadId: String, adError: LoadAdError) = onMain {
                        preloads.failed(adUnitId, session)
                        log("onAdFailedToPreload: ${adError.message}")
                        if (delivered.compareAndSet(false, true)) onSuccessListener?.onSuccess(false)
                    }

                    override fun onAdsExhausted(preloadId: String) {
                        Log.i(TAG, "$PREFIX preload buffer exhausted for $preloadId")
                    }
                })
                if (!started) {
                    log("could not start the preload for $adUnitId (another preloader uses this ad unit).")
                    preloads.stop(adUnitId)
                    onSuccessListener?.onSuccess(false)
                }
            }
        }
    }

    fun showAd(
        activity: Activity?,
        onShowAdCompleteListener: OnSuccessListener<Boolean>,
        onStateChange: (Boolean) -> Unit,
    ) {
        if (activity == null) {
            log("SHOW FAILED: no activity to show on.")
            onShowAdCompleteListener.onSuccess(false)
            return
        }
        if (!isPlacementUsable()) {
            onShowAdCompleteListener.onSuccess(false)
            return
        }
        if (!adController.shouldShowOpenAd) {
            log("SHOW FAILED: blocked via shouldShowOpenAd (another full-screen ad is showing).")
            onShowAdCompleteListener.onSuccess(false)
            return
        }
        if (!activity.isOnScreen()) {
            log("SHOW FAILED: the app is not on screen.")
            onShowAdCompleteListener.onSuccess(false)
            return
        }
        val adUnitId = resolvedAdUnitId()
        val ad = if (initGate.isReady) AppOpenAdPreloader.pollAd(adUnitId) else null
        if (ad == null) {
            log(
                "SHOW FAILED: pollAd returned null for $adUnitId (buffer empty — the preload either never ran, " +
                    "is still in flight, or failed)."
            )
            onShowAdCompleteListener.onSuccess(false)
            return
        }
        stopPreloadBuffer(adUnitId)
        log("SHOW: polled an ad for $adUnitId, displaying on ${activity.javaClass.simpleName}")
        setupAdCallbacks(ad, onShowAdCompleteListener, onStateChange)
        onStateChange(true)
        ad.show(activity)
    }

    fun isAdAvailable(): Boolean {
        val adUnitId = resolvedAdUnitId()
        return adUnitId.isNotEmpty() && initGate.isReady && AppOpenAdPreloader.isAdAvailable(adUnitId)
    }

    private fun stopPreloadBuffer(adUnitId: String) {
        if (preloads.stop(adUnitId)) {
            AppOpenAdPreloader.destroy(adUnitId)
            log("preload buffer stopped for $adUnitId (show-only, no auto-reload)")
        }
    }

    private fun resolvedAdUnitId(): String =
        adController.resolvedAdId(AdPlacementKeys.APP_OPEN_RESUME, adController.appOpenAdResumeId)

    private fun isPlacementUsable(): Boolean = when {
        AdGate.adsOff -> {
            log("skipped (premium user or ads disabled by Remote Config).")
            false
        }
        !adController.shouldShowResumeAd -> {
            log("blocked via shouldShowResumeAd — skipping.")
            false
        }
        !adController.isPlacementAllowed(AdPlacementKeys.APP_OPEN_RESUME) -> {
            log("placement 'app_open_resume' disabled — skipping.")
            false
        }
        !AdUnitIdValidator.isValidAdUnitId(resolvedAdUnitId()) -> {
            Log.w(TAG, "$PREFIX invalid ad unit ID '${resolvedAdUnitId()}' — skipping.")
            false
        }
        else -> true
    }

    fun destroy() {
        preloads.stopAll().forEach { AppOpenAdPreloader.destroy(it) }
    }

    private fun setupAdCallbacks(
        ad: AppOpenAd,
        onShowAdCompleteListener: OnSuccessListener<Boolean>,
        onStateChange: (Boolean) -> Unit,
    ) {
        ad.adEventCallback = object : AppOpenAdEventCallback {
            override fun onAdDismissedFullScreenContent() = onMain {
                onStateChange(false)
                onAdShown()
                log("onAdDismissedFullScreenContent.")
                AnalyticsManager.getInstance(application).sendAnalytics("ad_dismissed", "OpenAd_Resume")
                onShowAdCompleteListener.onSuccess(true)
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) = onMain {
                onStateChange(false)
                log("onAdFailedToShowFullScreenContent: ${fullScreenContentError.message}")
                onShowAdCompleteListener.onSuccess(false)
            }

            override fun onAdShowedFullScreenContent() {
                AnalyticsManager.getInstance(application).sendAnalytics("ad_shown", "OpenAd_Resume")
                log("onAdShowedFullScreenContent.")
            }

            override fun onAdPaid(value: AdValue) {
                CoroutineScope(Dispatchers.IO).launch {
                    AdsAnalytics.logAppsFlyerRevenue(resolvedAdUnitId(), "OpenAd_Resume", value, application)
                }
            }
        }
    }

    private fun log(message: String) = Log.d(TAG, "$PREFIX $message")

    companion object {
        private const val TAG = "ResumeAdManager"
        private const val PREFIX = "Monetization :- OpenAd Resume -"
    }
}
