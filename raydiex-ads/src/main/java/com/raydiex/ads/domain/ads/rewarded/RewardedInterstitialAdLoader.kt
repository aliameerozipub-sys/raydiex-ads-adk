package com.raydiex.ads.domain.ads.rewarded

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import com.raydiex.ads.domain.ads.listeners.OnSuccessListener
import com.raydiex.ads.domain.analytics.AdsAnalytics
import com.raydiex.ads.domain.annotations.AdUnitIdValidator
import com.raydiex.ads.domain.annotations.ValidateAdUnitId
import com.raydiex.ads.domain.core.initGate
import com.raydiex.ads.domain.model.LoadingDialogModel
import com.raydiex.ads.domain.utils.AdController
import com.raydiex.ads.domain.utils.AdGate
import com.raydiex.ads.domain.utils.AnalyticsManager
import com.raydiex.ads.domain.utils.LoadingDialog
import com.raydiex.ads.domain.utils.PARKED_AD_MAX_AGE_MS
import com.raydiex.ads.domain.utils.ParkedAds
import com.raydiex.ads.domain.utils.PlacementResolver
import com.raydiex.ads.domain.utils.Utilities
import com.raydiex.ads.domain.utils.isOnScreen
import com.raydiex.ads.domain.utils.onMain
import com.raydiex.ads.domain.utils.showToast
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.PreloadCallback
import com.google.android.libraries.ads.mobile.sdk.common.PreloadConfiguration
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import com.google.android.libraries.ads.mobile.sdk.rewardedinterstitial.RewardedInterstitialAd
import com.google.android.libraries.ads.mobile.sdk.rewardedinterstitial.RewardedInterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewardedinterstitial.RewardedInterstitialAdPreloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Rewarded interstitial ads: the same contract as [RewardedAdLoader] (callbacks report "reward earned"),
 * for an ad unit of Google's rewarded interstitial format, which can open without an opt-in from the ad
 * itself. [loadAd] uses [RewardedInterstitialAdPreloader] (buffer 1); [loadAndShowAd] loads directly when
 * nothing is ready and parks a late ad for the next call (up to 55 minutes).
 */
class RewardedInterstitialAdLoader(
    private val context: Context,
    private val adController: AdController,
) : IRewardedAdLoader {

    private val TAG = "RewardedInterstitialAdLoader"

    /** Last unit passed to loadAd/loadAndShowAd; used by [showAd] and [isAdLoaded]. */
    private var currentAdUnitId: String? = null
    private val startedPreloads: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val preloadWaiters = HashMap<String, MutableList<OnSuccessListener<Boolean>>>()
    private val pendingDirectAds = ParkedAds<RewardedInterstitialAd>(PENDING_AD_MAX_AGE_MS, SystemClock::elapsedRealtime) { adUnitId, ad ->
        Log.d(TAG, "Monetization :- Rewarded interstitial parked ad expired for $adUnitId — dropped")
        ad.destroy()
    }
    private val activeDirectLoads = HashSet<String>()
    private val directLock = Any()

    @Volatile private var isShowing = false

    private fun analytics(action: String) =
        AnalyticsManager.getInstance(context).sendAnalytics(action, "rewarded_interstitial_ad")

    // ---------------------------------------------------------------- state

    private fun isPreloadAvailable(adUnitId: String): Boolean =
        initGate.isReady && RewardedInterstitialAdPreloader.isAdAvailable(adUnitId)

    private fun isPreloading(adUnitId: String): Boolean = adUnitId in startedPreloads && !isPreloadAvailable(adUnitId)

    private fun isDirectLoading(adUnitId: String): Boolean = synchronized(directLock) { adUnitId in activeDirectLoads }

    private fun peekPendingDirectAd(adUnitId: String): RewardedInterstitialAd? = pendingDirectAds.peek(adUnitId)

    private fun takePendingDirectAd(adUnitId: String): RewardedInterstitialAd? = pendingDirectAds.take(adUnitId)

    private fun parkAd(adUnitId: String, ad: RewardedInterstitialAd) = pendingDirectAds.put(adUnitId, ad)

    private fun takeReadyAd(adUnitId: String): RewardedInterstitialAd? =
        pollPreloadedAd(adUnitId)?.also { stopPreloadBuffer(adUnitId) } ?: takePendingDirectAd(adUnitId)

    private fun pollPreloadedAd(adUnitId: String): RewardedInterstitialAd? =
        if (initGate.isReady) RewardedInterstitialAdPreloader.pollAd(adUnitId) else null

    fun isAdLoaded(adUnitId: String): Boolean = isPreloadAvailable(adUnitId) || peekPendingDirectAd(adUnitId) != null

    fun isAdLoading(adUnitId: String): Boolean = isPreloading(adUnitId) || isDirectLoading(adUnitId)

    override fun isAdLoaded(): Boolean = currentAdUnitId?.let { isAdLoaded(it) } ?: false

    private fun stopPreloadBuffer(adUnitId: String) {
        if (startedPreloads.remove(adUnitId)) {
            RewardedInterstitialAdPreloader.destroy(adUnitId)
            Log.d(TAG, "Monetization :- Preload buffer stopped for $adUnitId (show-only, no auto-reload)")
        }
    }

    private fun openLoadingDialog(activity: Activity, dialogModel: LoadingDialogModel?) {
        if (!activity.isFinishing && !activity.isDestroyed) {
            LoadingDialog.showLoadingDialog(activity, rewardedDialogModel(dialogModel))
        }
    }

    // ---------------------------------------------------------------- load

    @MainThread
    override fun loadAd(
        activity: Activity,
        @ValidateAdUnitId adUnitId: String,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        onLoaded: OnSuccessListener<Boolean>?,
    ) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- Invalid Ad Unit ID provided: $adUnitId")
            onLoaded?.onSuccess(false)
            return
        }
        if (!Utilities.shouldShowAd(context)) {
            if (AdGate.adsOff) {
                Log.d(TAG, "Monetization :- loadAd: skipped due to premium")
                onLoaded?.onSuccess(true)
            } else {
                Log.d(TAG, "Monetization :- loadAd: skipped due to no internet")
                onLoaded?.onSuccess(false)
            }
            return
        }
        if (initGate.defer { loadAd(activity, adUnitId, showDialog, dialogModel, onLoaded) }) return
        currentAdUnitId = adUnitId
        when {
            isAdLoaded(adUnitId) -> {
                Log.d(TAG, "Monetization :- loadAd: already loaded for $adUnitId — no new request")
                onLoaded?.onSuccess(true)
            }
            isPreloading(adUnitId) -> {
                Log.d(TAG, "Monetization :- loadAd: preload already in flight for $adUnitId — joining it")
                onLoaded?.let { preloadWaiters.getOrPut(adUnitId) { ArrayList() }.add(it) }
            }
            isDirectLoading(adUnitId) -> {
                Log.d(TAG, "Monetization :- loadAd: loadAndShow load already in flight for $adUnitId — not loading another")
                onLoaded?.onSuccess(false)
            }
            else -> startPreload(activity, adUnitId, showDialog, dialogModel, onLoaded)
        }
    }

    private fun startPreload(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        onLoaded: OnSuccessListener<Boolean>?,
    ) {
        if (showDialog) openLoadingDialog(activity, dialogModel)
        onLoaded?.let { preloadWaiters.getOrPut(adUnitId) { ArrayList() }.add(it) }
        startedPreloads.add(adUnitId)
        Log.d(TAG, "Monetization :- Preloading rewarded interstitial ad for $adUnitId...")
        val delivered = AtomicBoolean(false)
        val callback = object : PreloadCallback {
            override fun onAdPreloaded(preloadId: String, responseInfo: ResponseInfo) = onMain {
                if (!delivered.compareAndSet(false, true)) {
                    Log.d(TAG, "Monetization :- buffer refilled for $preloadId — ad is ready, not re-notifying")
                    return@onMain
                }
                Log.d(TAG, "Monetization :- Rewarded interstitial preloaded for $preloadId")
                if (showDialog) LoadingDialog.hideLoadingDialog()
                analytics("ad_loaded")
                notifyPreloadWaiters(adUnitId, true)
            }

            override fun onAdFailedToPreload(preloadId: String, adError: LoadAdError) = onMain {
                if (!delivered.compareAndSet(false, true)) return@onMain
                Log.d(TAG, "Monetization :- Rewarded interstitial failed to preload $preloadId: ${adError.message}")
                if (startedPreloads.remove(adUnitId)) RewardedInterstitialAdPreloader.destroy(adUnitId)
                if (showDialog) LoadingDialog.hideLoadingDialog()
                analytics("ad_failed")
                notifyPreloadWaiters(adUnitId, false)
            }

            override fun onAdsExhausted(preloadId: String) {
                Log.i(TAG, "Monetization :- Rewarded interstitial preload buffer exhausted for $preloadId")
            }
        }
        val config = PreloadConfiguration(AdRequest.Builder(adUnitId).build(), 1)
        var started = RewardedInterstitialAdPreloader.start(adUnitId, config, callback)
        if (!started) {
            Log.w(TAG, "Monetization :- Preload session already existed for $adUnitId — restarting it")
            RewardedInterstitialAdPreloader.destroy(adUnitId)
            started = RewardedInterstitialAdPreloader.start(adUnitId, config, callback)
        }
        if (!started) {
            Log.e(TAG, "Monetization :- Could not start rewarded preload for $adUnitId")
            startedPreloads.remove(adUnitId)
            if (showDialog) LoadingDialog.hideLoadingDialog()
            notifyPreloadWaiters(adUnitId, false)
        }
    }

    private fun notifyPreloadWaiters(adUnitId: String, loaded: Boolean) {
        preloadWaiters.remove(adUnitId)?.forEach { it.onSuccess(loaded) }
    }

    // ---------------------------------------------------------------- show

    @MainThread
    override fun showAd(activity: Activity, onRewardEarned: OnSuccessListener<Boolean>?) {
        if (!Utilities.shouldShowAd(context)) {
            if (AdGate.adsOff) {
                Log.d(TAG, "Monetization :- showAd: skipped due to premium")
                onRewardEarned?.onSuccess(true)
            } else {
                Log.d(TAG, "Monetization :- showAd: skipped due to no internet")
                onRewardEarned?.onSuccess(false)
            }
            return
        }
        if (isShowing) {
            Log.d(TAG, "Monetization :- showAd: a rewarded interstitial ad is already showing")
            onRewardEarned?.onSuccess(false)
            return
        }
        val adUnitId = currentAdUnitId ?: run {
            Log.d(TAG, "Monetization :- showAd: no current ad unit — call loadAd first")
            onRewardEarned?.onSuccess(false)
            return
        }
        val ad = takeReadyAd(adUnitId) ?: run {
            Log.d(TAG, "Monetization :- showAd: no ready ad for $adUnitId")
            onRewardEarned?.onSuccess(false)
            return
        }
        showLoadedAd(activity, ad, adUnitId, onRewardEarned)
    }

    @MainThread
    override fun loadAndShowAd(
        activity: Activity,
        @ValidateAdUnitId adUnitId: String,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        timeoutMillis: Long,
        onRewardEarned: OnSuccessListener<Boolean>?,
    ) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- Invalid Ad Unit ID provided: $adUnitId")
            onRewardEarned?.onSuccess(false)
            return
        }
        if (!Utilities.shouldShowAd(context)) {
            val isPremium = AdGate.adsOff
            Log.d(TAG, "Monetization :- loadAndShowAd skipped (${if (isPremium) "premium" else "no network"})")
            onRewardEarned?.onSuccess(isPremium)
            return
        }
        if (isShowing) {
            Log.d(TAG, "Monetization :- loadAndShowAd: a rewarded interstitial ad is already showing")
            onRewardEarned?.onSuccess(false)
            return
        }
        if (initGate.defer {
                loadAndShowAd(activity, adUnitId, showDialog, dialogModel, timeoutMillis, onRewardEarned)
            }
        ) {
            return
        }
        currentAdUnitId = adUnitId
        val ready = takeReadyAd(adUnitId)
        when {
            ready != null -> {
                Log.d(TAG, "Monetization :- loadAndShowAd: showing already-loaded ad for $adUnitId")
                showLoadedAd(activity, ready, adUnitId, onRewardEarned)
            }
            isAdLoading(adUnitId) -> {
                Log.d(TAG, "Monetization :- loadAndShowAd: ad already loading for $adUnitId → waiting")
                waitToLoadAndShow(activity, adUnitId, showDialog, dialogModel, timeoutMillis, onRewardEarned)
            }
            else -> directLoadAndShow(activity, adUnitId, showDialog, dialogModel, timeoutMillis, onRewardEarned)
        }
    }

    private fun directLoadAndShow(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        timeoutMillis: Long,
        onRewardEarned: OnSuccessListener<Boolean>?,
    ) {
        var callbackSent = false
        fun finish(earned: Boolean) {
            if (!callbackSent) {
                callbackSent = true
                onRewardEarned?.onSuccess(earned)
            }
        }

        val handler = Handler(Looper.getMainLooper())
        val timeoutRunnable = Runnable {
            if (!callbackSent) {
                Log.d(
                    TAG,
                    "Monetization :- loadAndShowAd timeout reached ($timeoutMillis ms) for $adUnitId — " +
                        "load continues, ad will be kept"
                )
                if (showDialog) LoadingDialog.hideLoadingDialog()
                finish(false)
            }
        }
        if (timeoutMillis > 0) handler.postDelayed(timeoutRunnable, timeoutMillis)

        if (showDialog) openLoadingDialog(activity, dialogModel)
        synchronized(directLock) { activeDirectLoads.add(adUnitId) }
        Log.d(TAG, "Monetization :- Loading rewarded interstitial ad for $adUnitId (loadAndShow)...")
        runCatching {
            RewardedInterstitialAd.load(AdRequest.Builder(adUnitId).build(), object : AdLoadCallback<RewardedInterstitialAd> {
                override fun onAdLoaded(ad: RewardedInterstitialAd) = onMain {
                    handler.removeCallbacks(timeoutRunnable)
                    Log.d(TAG, "Monetization :- Rewarded interstitial loaded for $adUnitId (loadAndShow)")
                    analytics("ad_loaded")
                    if (callbackSent) {
                        synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
                        parkAd(adUnitId, ad)
                        Log.d(TAG, "Monetization :- Rewarded interstitial loaded after timeout — kept for next call ($adUnitId)")
                    } else {
                        handler.postDelayed({
                            synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
                            if (showDialog) LoadingDialog.hideLoadingDialog()
                            if (callbackSent) {
                                parkAd(adUnitId, ad)
                            } else {
                                callbackSent = true
                                showLoadedAd(activity, ad, adUnitId, onRewardEarned)
                            }
                        }, if (showDialog) SHOW_DELAY_MS else 0L)
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) = onMain {
                    handler.removeCallbacks(timeoutRunnable)
                    synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
                    Log.d(TAG, "Monetization :- Rewarded interstitial failed to load for $adUnitId: ${adError.message}")
                    analytics("ad_failed")
                    if (showDialog) LoadingDialog.hideLoadingDialog()
                    if (!callbackSent && !activity.isFinishing) activity.showToast("failed to load rewarded interstitial ad")
                    finish(false)
                }
            })
        }.onFailure { e ->
            Log.e(TAG, "Monetization :- Rewarded interstitial loadAndShow exception: $e")
            handler.removeCallbacks(timeoutRunnable)
            synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
            if (showDialog) LoadingDialog.hideLoadingDialog()
            finish(false)
        }
    }

    private fun waitToLoadAndShow(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        timeoutMillis: Long,
        onRewardEarned: OnSuccessListener<Boolean>?,
    ) {
        var done = false
        val startedAt = SystemClock.elapsedRealtime()
        val maxWait = if (timeoutMillis > 0) timeoutMillis else MAX_WAIT_MS
        val handler = Handler(Looper.getMainLooper())

        fun fail(reason: String) {
            if (!done) {
                done = true
                Log.d(TAG, "Monetization :- waitToLoadAndShow for $adUnitId ended: $reason")
                if (showDialog) LoadingDialog.hideLoadingDialog()
                onRewardEarned?.onSuccess(false)
            }
        }

        if (showDialog) openLoadingDialog(activity, dialogModel)
        val check = object : Runnable {
            override fun run() {
                if (done) return
                if (activity.isFinishing || activity.isDestroyed) return fail("activity gone")
                if (isShowing) return fail("another rewarded interstitial ad is showing")
                val ad = takeReadyAd(adUnitId)
                when {
                    ad != null -> {
                        done = true
                        Log.d(TAG, "Monetization :- Ad became available while waiting → showing $adUnitId")
                        if (showDialog) LoadingDialog.hideLoadingDialog()
                        showLoadedAd(activity, ad, adUnitId, onRewardEarned)
                    }
                    !isAdLoading(adUnitId) -> fail("the load it was waiting for finished without an ad")
                    SystemClock.elapsedRealtime() - startedAt >= maxWait -> fail("timed out after $maxWait ms")
                    else -> handler.postDelayed(this, WAIT_POLL_MS)
                }
            }
        }
        check.run()
    }

    /** The reward is reported on dismiss, after the user closes the ad. */
    @MainThread
    private fun showLoadedAd(
        activity: Activity,
        ad: RewardedInterstitialAd,
        adUnitId: String,
        onRewardEarned: OnSuccessListener<Boolean>?,
    ) {
        if (activity.isFinishing || !activity.isOnScreen()) {
            parkAd(adUnitId, ad)
            Log.d(TAG, "Monetization :- Screen gone or not visible at show time — ad kept for next call ($adUnitId)")
            onRewardEarned?.onSuccess(false)
            return
        }
        isShowing = true
        var userEarnedReward = false
        var completed = false
        fun complete(earned: Boolean) {
            if (!completed) {
                completed = true
                isShowing = false
                adController.shouldShowOpenAd = true
                onRewardEarned?.onSuccess(earned)
            }
        }

        ad.adEventCallback = object : RewardedInterstitialAdEventCallback {
            override fun onAdShowedFullScreenContent() {
                adController.shouldShowOpenAd = false
                Log.d(TAG, "Monetization :- Rewarded interstitial ad showing ($adUnitId)")
                analytics("showing_ad")
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) = onMain {
                Log.d(TAG, "Monetization :- Rewarded interstitial failed to show ($adUnitId): ${fullScreenContentError.message}")
                complete(false)
            }

            override fun onAdDismissedFullScreenContent() = onMain {
                Log.d(TAG, "Monetization :- Rewarded interstitial dismissed ($adUnitId), earned=$userEarnedReward")
                analytics("ad_dismissed")
                complete(userEarnedReward)
            }

            override fun onAdClicked() {
                analytics("ad_clicked")
            }

            override fun onAdPaid(value: AdValue) {
                CoroutineScope(Dispatchers.IO).launch {
                    AdsAnalytics.logAppsFlyerRevenue(adUnitId, "Rewarded Interstitial", value, activity.application)
                }
            }
        }
        ad.show(activity) {
            Log.d(TAG, "Monetization :- The user earned the reward ($adUnitId)")
            userEarnedReward = true
        }
    }

    // ---------------------------------------------------------------- placement variants

    @JvmOverloads
    fun loadAdForPlacement(
        activity: Activity,
        placementKey: String,
        showDialog: Boolean = false,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        point: String? = null,
        onLoaded: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onLoaded?.onSuccess(false) }
        loadAd(activity, id, showDialog, dialogModel, onLoaded)
    }

    /** A disabled or blocked placement grants the reward (callback true). */
    @JvmOverloads
    fun loadAndShowAdForPlacement(
        activity: Activity,
        placementKey: String,
        showDialog: Boolean = true,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        timeoutMillis: Long = 0L,
        point: String? = null,
        onRewardEarned: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onRewardEarned?.onSuccess(true) }
        loadAndShowAd(activity, id, showDialog, dialogModel, timeoutMillis, onRewardEarned)
    }

    @JvmOverloads
    fun isAdLoadedForPlacement(placementKey: String, point: String? = null): Boolean {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG) ?: return false
        return isAdLoaded(id)
    }

    @JvmOverloads
    fun isAdLoadingForPlacement(placementKey: String, point: String? = null): Boolean {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG) ?: return false
        return isAdLoading(id)
    }

    private companion object {
        const val SHOW_DELAY_MS = 500L
        const val WAIT_POLL_MS = 300L
        const val MAX_WAIT_MS = 20_000L
        const val PENDING_AD_MAX_AGE_MS = PARKED_AD_MAX_AGE_MS
    }
}
