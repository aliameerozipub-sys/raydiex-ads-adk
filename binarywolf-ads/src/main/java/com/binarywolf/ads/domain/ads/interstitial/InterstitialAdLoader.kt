package com.binarywolf.ads.domain.ads.interstitial

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import com.binarywolf.ads.domain.ads.listeners.OnSuccessListener
import com.binarywolf.ads.domain.analytics.AdsAnalytics
import com.binarywolf.ads.domain.annotations.AdUnitIdValidator
import com.binarywolf.ads.domain.annotations.ValidateAdUnitId
import com.binarywolf.ads.domain.model.LoadingDialogModel
import com.binarywolf.ads.domain.utils.AdController
import com.binarywolf.ads.domain.utils.AdGate
import com.binarywolf.ads.domain.utils.AnalyticsManager
import com.binarywolf.ads.domain.utils.LoadingDialog
import com.binarywolf.ads.domain.utils.PARKED_AD_MAX_AGE_MS
import com.binarywolf.ads.domain.utils.ParkedAds
import com.binarywolf.ads.domain.utils.PlacementResolver
import com.binarywolf.ads.domain.utils.TimeManager
import com.binarywolf.ads.domain.utils.Utilities
import com.binarywolf.ads.domain.utils.onMain
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.PreloadCallback
import com.google.android.libraries.ads.mobile.sdk.common.PreloadConfiguration
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdPreloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Interstitial ads. Two loading paths:
 *  - preloader: [InterstitialAdPreloader] with buffer size 1, used by [loadAd] / [loadAdWithTimeOut];
 *  - direct: [InterstitialAd.load], used only by [loadAndShowAd] when nothing is preloaded. A directly
 *    loaded ad that is not shown at once is kept for the next call for up to 55 minutes.
 */
class InterstitialAdLoader(
    private val context: Context,
    private val adController: AdController,
) : IInterstitialAdLoader {

    private val TAG = "InterstitialAdLoader"

    private val startedPreloads: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val pendingDirectAds = ParkedAds<InterstitialAd>(PARKED_AD_MAX_AGE_MS, SystemClock::elapsedRealtime) { adUnitId, ad ->
        Log.d(TAG, "Monetization :- Interstitial parked ad expired for $adUnitId — dropped")
        ad.destroy()
    }
    private val activeDirectLoads: MutableSet<String> = LinkedHashSet()
    private val directLock = Any()
    private var isAdShown = false
    private var mInterstitialAdCounter = 0
    private var job: Job? = null

    private val mainHandler get() = Handler(Looper.getMainLooper())

    private fun analytics(action: String, name: String = "Interstitial_ad") =
        AnalyticsManager.getInstance(context).sendAnalytics(action, name)

    private fun getPendingDirectAd(adUnitId: String): InterstitialAd? = pendingDirectAds.peek(adUnitId)

    private fun cachePendingDirectAd(adUnitId: String, ad: InterstitialAd) {
        pendingDirectAds.put(adUnitId, ad)
        synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
    }

    private fun removePendingDirectAd(adUnitId: String) {
        pendingDirectAds.remove(adUnitId)
    }

    private fun isDirectLoading(adUnitId: String): Boolean =
        synchronized(directLock) { activeDirectLoads.contains(adUnitId) }

    private fun stopPreloadBuffer(adUnitId: String) {
        if (startedPreloads.remove(adUnitId)) {
            InterstitialAdPreloader.destroy(adUnitId)
            Log.d(TAG, "Monetization :- Preload buffer stopped for $adUnitId (show-only, no auto-reload)")
        }
    }

    private fun showDialogIfNeeded(activity: Activity, show: Boolean, model: LoadingDialogModel?) {
        if (show && !activity.isFinishing) {
            LoadingDialog.showLoadingDialog(activity, model ?: LoadingDialogModel())
        }
    }

    @MainThread
    override fun loadAd(@ValidateAdUnitId adUnitId: String, onSuccessListener: OnSuccessListener<Boolean>?) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            onSuccessListener?.onSuccess(false)
            return
        }
        if (!Utilities.shouldShowAd(context)) {
            val isPremium = AdGate.adsOff
            Log.d(TAG, "Monetization :- loadAd skipped (${if (isPremium) "premium" else "no network"})")
            onSuccessListener?.onSuccess(isPremium)
            return
        }
        if (isAdLoaded(adUnitId)) {
            Log.d(TAG, "Monetization :- Ad already preloaded for $adUnitId")
            onSuccessListener?.onSuccess(true)
            return
        }
        if (adUnitId in startedPreloads) {
            Log.d(TAG, "Monetization :- Ad is already loading for $adUnitId")
            onSuccessListener?.onSuccess(false)
            return
        }
        startedPreloads.add(adUnitId)
        Log.d(TAG, "Monetization :- Preloading interstitial ad for $adUnitId...")
        val delivered = AtomicBoolean(false)
        val config = PreloadConfiguration(AdRequest.Builder(adUnitId).build(), 1)
        InterstitialAdPreloader.start(adUnitId, config, object : PreloadCallback {
            override fun onAdPreloaded(preloadId: String, responseInfo: ResponseInfo) = onMain {
                Log.d(TAG, "Monetization :- Ad preloaded for $preloadId")
                if (delivered.compareAndSet(false, true)) {
                    analytics("ad_loaded")
                    onSuccessListener?.onSuccess(true)
                }
            }

            override fun onAdFailedToPreload(preloadId: String, adError: LoadAdError) = onMain {
                Log.d(TAG, "Monetization :- Failed to preload $preloadId: ${adError.message}")
                if (delivered.compareAndSet(false, true)) {
                    analytics("ad_failed")
                    onSuccessListener?.onSuccess(false)
                }
            }

            override fun onAdsExhausted(preloadId: String) {
                Log.i(TAG, "Monetization :- Interstitial preload buffer exhausted for $preloadId")
            }
        })
    }

    @MainThread
    override fun loadAdWithTimeOut(
        @ValidateAdUnitId adUnitId: String,
        timeOut: Long,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- Invalid Ad Unit ID provided: $adUnitId")
            onSuccessListener?.onSuccess(false)
            return
        }
        if (!Utilities.shouldShowAd(context)) {
            val isPremium = AdGate.adsOff
            Log.d(TAG, "Monetization :- loadAdWithTimeOut skipped (${if (isPremium) "premium" else "no network"})")
            onSuccessListener?.onSuccess(isPremium)
            return
        }
        if (isAdLoaded(adUnitId)) {
            Log.d(TAG, "Monetization :- loadAdWithTimeOut: Ad already preloaded for $adUnitId")
            onSuccessListener?.onSuccess(true)
            return
        }
        if (adUnitId in startedPreloads) {
            Log.d(TAG, "Monetization :- loadAdWithTimeOut: Ad is already loading for $adUnitId")
            onSuccessListener?.onSuccess(false)
            return
        }
        Log.d(TAG, "Monetization :- Loading interstitial ad with timeout (${timeOut}ms) for $adUnitId...")
        var isCallbackInvoked = false
        fun invokeCallback(success: Boolean) {
            if (!isCallbackInvoked) {
                isCallbackInvoked = true
                onSuccessListener?.onSuccess(success)
            }
        }
        loadAd(adUnitId) { loaded -> invokeCallback(loaded) }
        job?.cancel()
        job = CoroutineScope(Dispatchers.Main).launch {
            delay(timeOut)
            if (!isCallbackInvoked) {
                Log.d(TAG, "Monetization :- loadAdWithTimeOut timed out after ${timeOut}ms for $adUnitId")
                analytics("ad_failed", "Interstitial_ad_timeout")
                invokeCallback(false)
            }
        }
    }

    override fun destroy() {
        pendingDirectAds.clear()
        synchronized(directLock) { activeDirectLoads.clear() }
        InterstitialAdPreloader.destroyAll()
        startedPreloads.clear()
        job?.cancel()
        mInterstitialAdCounter = 0
        Log.d(TAG, "Monetization :- All interstitial ads destroyed and preload buffers torn down")
    }

    override fun destroy(adUnitId: String) {
        pendingDirectAds.remove(adUnitId)
        synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
        if (startedPreloads.remove(adUnitId)) InterstitialAdPreloader.destroy(adUnitId)
        Log.d(TAG, "Monetization :- Interstitial ad destroyed for adUnitId: $adUnitId")
    }

    /** Counts preloaded ads only; ads parked by the direct-load path are not included. */
    override fun isAdLoaded(adUnitId: String): Boolean = InterstitialAdPreloader.isAdAvailable(adUnitId)

    @MainThread
    override fun showAd(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean,
        dialogTimeout: Long,
        dialogModel: LoadingDialogModel?,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        if (!Utilities.shouldShowAd(context)) {
            if (AdGate.adsOff) {
                Log.d(TAG, "Monetization :- Interstitial show skipped (premium user)")
                onSuccessListener?.onSuccess(true)
            } else {
                Log.d(TAG, "Monetization :- Interstitial show skipped (no network)")
                onSuccessListener?.onSuccess(false)
            }
            return
        }
        val polled = InterstitialAdPreloader.pollAd(adUnitId)
        when {
            polled != null -> {
                stopPreloadBuffer(adUnitId)
                if (showDialog) LoadingDialog.showLoadingDialog(activity, dialogModel ?: LoadingDialogModel())
                mainHandler.postDelayed({
                    LoadingDialog.hideLoadingDialog()
                    showInterstitialAd(activity, polled, adUnitId, onSuccessListener)
                }, if (showDialog) dialogTimeout else 0L)
            }
            adUnitId in startedPreloads -> {
                Log.d(TAG, "Monetization :- showAd Ad is already loading for $adUnitId → waiting")
                waitForPreloadToShowAd(activity, adUnitId, WAIT_TIMEOUT_MS, dialogModel, true, onSuccessListener)
            }
            else -> {
                Log.d(TAG, "Monetization :- showAd loading new ad to show...")
                loadAndShowAd(
                    activity, adUnitId, true, DIRECT_DIALOG_DELAY_MS, LoadingDialogModel(), WAIT_TIMEOUT_MS,
                    { onSuccessListener?.onSuccess(it) },
                )
            }
        }
    }

    override fun showAndLoadAd(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean?,
        dialogModel: LoadingDialogModel?,
        timeOut: Long,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        if (!Utilities.shouldShowAd(context)) {
            onSuccessListener?.onSuccess(AdGate.adsOff)
            Log.d(TAG, "Monetization :- showAndLoadAd skipped (premium or no network)")
            return
        }
        if (showDialog == true && !activity.isFinishing && timeOut > 0) {
            LoadingDialog.showLoadingDialog(activity, dialogModel ?: LoadingDialogModel())
        }
        loadAd(adUnitId)
        val polled = InterstitialAdPreloader.pollAd(adUnitId)
        when {
            polled != null -> mainHandler.postDelayed({
                LoadingDialog.hideLoadingDialog()
                showInterstitialAd(activity, polled, adUnitId) { success ->
                    Log.d(TAG, "Monetization :- showAndLoadAd result=$success for $adUnitId")
                    onSuccessListener?.onSuccess(success)
                }
            }, if (showDialog == true) timeOut else 0L)
            adUnitId in startedPreloads -> {
                Log.d(TAG, "Monetization :- showAndLoadAd Ad is already loading for $adUnitId → waiting")
                waitForPreloadToShowAd(activity, adUnitId, WAIT_TIMEOUT_MS, dialogModel, false, onSuccessListener)
            }
            else -> {
                Log.d(TAG, "Monetization :- showAndLoadAd loading new ad to show...")
                loadAndShowAd(
                    activity, adUnitId, true, DIRECT_DIALOG_DELAY_MS, LoadingDialogModel(), WAIT_TIMEOUT_MS,
                    onSuccessListener,
                )
            }
        }
    }

    override fun showAdWithTimeAndCounter(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean,
        dialogTimeout: Long,
        dialogModel: LoadingDialogModel?,
        showForcefully: Boolean,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        if (!Utilities.shouldShowAd(context)) {
            onSuccessListener?.onSuccess(AdGate.adsOff)
            Log.d(TAG, "Monetization :- showAdWithTimeAndCounter skipped (premium or no network)")
            return
        }
        if (!shouldShowInterstitialAd(showForcefully)) {
            Log.d(TAG, "Monetization :- showAdWithTimeAndCounter blocked by counter/time rules")
            onSuccessListener?.onSuccess(false)
            return
        }
        Log.d(TAG, "Monetization :- showAdWithTimeAndCounter passed for $adUnitId | Counter: $mInterstitialAdCounter")
        loadAd(adUnitId)
        val polled = InterstitialAdPreloader.pollAd(adUnitId)
        when {
            polled != null -> {
                Log.d(TAG, "Monetization :- ShowAdWithTimeAndCounter Showing preloaded ad for $adUnitId")
                showDialogIfNeeded(activity, showDialog, dialogModel)
                mainHandler.postDelayed({
                    LoadingDialog.hideLoadingDialog()
                    showInterstitialAd(activity, polled, adUnitId) { success ->
                        Log.d(TAG, "Monetization :- showAdWithTimeAndCounter result=$success for $adUnitId")
                        onSuccessListener?.onSuccess(success)
                    }
                }, if (showDialog) dialogTimeout else 0L)
            }
            adUnitId in startedPreloads -> {
                Log.d(TAG, "Monetization :- ShowAdWithTimeAndCounter Ad is already loading for $adUnitId → waiting")
                waitForPreloadToShowAd(activity, adUnitId, WAIT_TIMEOUT_MS, dialogModel, false, onSuccessListener)
            }
            else -> {
                Log.d(TAG, "Monetization :- ShowAdWithTimeAndCounter loading new ad to show...")
                loadAndShowAd(
                    activity, adUnitId, true, DIRECT_DIALOG_DELAY_MS, LoadingDialogModel(), WAIT_TIMEOUT_MS,
                    onSuccessListener,
                )
            }
        }
    }

    @MainThread
    override fun loadAndShowAd(
        activity: Activity,
        @ValidateAdUnitId adUnitId: String,
        showDialog: Boolean,
        dialogTimeout: Long,
        dialogModel: LoadingDialogModel?,
        timeoutMillis: Long,
        onSuccessListener: OnSuccessListener<Boolean>?,
        onAdLoadedListener: OnSuccessListener<Boolean>?,
    ) {
        if (!Utilities.shouldShowAd(context)) {
            val isPremium = AdGate.adsOff
            Log.d(TAG, "Monetization :- loadAndShowAd skipped (${if (isPremium) "premium" else "no network"})")
            onSuccessListener?.onSuccess(isPremium)
            onAdLoadedListener?.onSuccess(isPremium)
            return
        }

        val polled = InterstitialAdPreloader.pollAd(adUnitId)
        if (polled != null) {
            stopPreloadBuffer(adUnitId)
            Log.d(TAG, "Monetization :- loadAndShowAd: showing already-preloaded ad for $adUnitId")
            showDialogIfNeeded(activity, showDialog, dialogModel)
            mainHandler.postDelayed({
                LoadingDialog.hideLoadingDialog()
                onAdLoadedListener?.onSuccess(true)
                showInterstitialAd(activity, polled, adUnitId, onSuccessListener)
            }, dialogTimeout)
            return
        }

        val pending = getPendingDirectAd(adUnitId)
        if (pending != null) {
            Log.d(TAG, "Monetization :- Showing freshly loaded ad for $adUnitId")
            showDialogIfNeeded(activity, showDialog, dialogModel)
            mainHandler.postDelayed({
                LoadingDialog.hideLoadingDialog()
                showInterstitialAd(activity, pending, adUnitId, onSuccessListener)
            }, dialogTimeout)
            return
        }

        if (isDirectLoading(adUnitId)) {
            Log.d(TAG, "Monetization :- Ad is already loading for $adUnitId → waiting")
            waitForLoadAndShowAd(
                activity, adUnitId, timeoutMillis, showDialog, dialogModel, onSuccessListener, onAdLoadedListener,
            )
            return
        }

        var isTimedOut = false
        var isCallbackSent = false
        val handler = Handler(Looper.getMainLooper())

        fun reportFailure() {
            if (!isCallbackSent) {
                isCallbackSent = true
                onSuccessListener?.onSuccess(false)
                onAdLoadedListener?.onSuccess(false)
            }
        }

        var timeoutRunnable: Runnable? = null
        if (timeoutMillis > 0) {
            timeoutRunnable = Runnable {
                if (!isCallbackSent) {
                    isTimedOut = true
                    isCallbackSent = true
                    if (!activity.isFinishing && showDialog) LoadingDialog.hideLoadingDialog()
                    onSuccessListener?.onSuccess(false)
                    onAdLoadedListener?.onSuccess(false)
                    Log.d(TAG, "Monetization :- loadAndShowAd timeout reached ($timeoutMillis ms)")
                }
            }.also { handler.postDelayed(it, timeoutMillis) }
        }

        runCatching {
            showDialogIfNeeded(activity, showDialog, dialogModel)
            synchronized(directLock) { activeDirectLoads.add(adUnitId) }
            Log.d(TAG, "Monetization :- Loading interstitial ad for $adUnitId...")
            InterstitialAd.load(AdRequest.Builder(adUnitId).build(), object : AdLoadCallback<InterstitialAd> {
                override fun onAdLoaded(ad: InterstitialAd) = onMain {
                    cachePendingDirectAd(adUnitId, ad)
                    Log.d(TAG, "Monetization :- Ad loaded for $adUnitId")
                    analytics("ad_loaded")
                    timeoutRunnable?.let(handler::removeCallbacks)
                    if (!isTimedOut && !isCallbackSent) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (!isTimedOut && !isCallbackSent) {
                                if (!activity.isFinishing) LoadingDialog.hideLoadingDialog()
                                onAdLoadedListener?.onSuccess(true)
                                showInterstitialAd(activity, ad, adUnitId, onSuccessListener)
                            } else {
                                reportFailure()
                            }
                        }, DIRECT_DIALOG_DELAY_MS)
                    } else {
                        Log.d(TAG, "Monetization :- Ad loaded after timeout/callback – kept for next call")
                        reportFailure()
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) = onMain {
                    synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
                    Log.d(TAG, "Monetization :- Failed to load $adUnitId: ${adError.message}")
                    analytics("ad_failed")
                    timeoutRunnable?.let(handler::removeCallbacks)
                    reportFailure()
                    if (!activity.isFinishing) {
                        Handler(Looper.getMainLooper()).post { LoadingDialog.hideLoadingDialog() }
                    }
                }
            })
        }.onFailure { t ->
            Log.e(TAG, "Monetization :- loadAndShowInterstitialAd: Exception-> $t")
            timeoutRunnable?.let(handler::removeCallbacks)
            reportFailure()
        }
    }

    private fun waitForLoadAndShowAd(
        activity: Activity,
        adUnitId: String,
        timeoutMillis: Long,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        onSuccessListener: OnSuccessListener<Boolean>?,
        onAdLoadedListener: OnSuccessListener<Boolean>?,
    ) {
        var isCallbackSent = false
        val handler = Handler(Looper.getMainLooper())
        showDialogIfNeeded(activity, showDialog, dialogModel)

        var timeoutRunnable: Runnable? = null
        if (timeoutMillis > 0) {
            timeoutRunnable = Runnable {
                if (!isCallbackSent) {
                    isCallbackSent = true
                    LoadingDialog.hideLoadingDialog()
                    onSuccessListener?.onSuccess(false)
                    onAdLoadedListener?.onSuccess(false)
                    Log.d(TAG, "Monetization :- loadAndShowAd timed out while waiting for $adUnitId")
                }
            }.also { handler.postDelayed(it, timeoutMillis) }
        }

        val checkHandler = Handler(Looper.getMainLooper())
        val checkRunnable = object : Runnable {
            override fun run() {
                if (isCallbackSent) return
                val ad = getPendingDirectAd(adUnitId)
                if (ad == null) {
                    checkHandler.postDelayed(this, POLL_INTERVAL_MS)
                    return
                }
                checkHandler.removeCallbacks(this)
                timeoutRunnable?.let(handler::removeCallbacks)
                Log.d(TAG, "Monetization :- Ad became available while waiting → showing $adUnitId")
                if (showDialog) {
                    LoadingDialog.hideLoadingDialog()
                } else {
                    onAdLoadedListener?.onSuccess(true)
                }
                showInterstitialAd(activity, ad, adUnitId, onSuccessListener)
            }
        }
        checkHandler.post(checkRunnable)
    }

    private fun waitForPreloadToShowAd(
        activity: Activity,
        adUnitId: String,
        timeoutMillis: Long,
        dialogModel: LoadingDialogModel?,
        stopPreloadOnConsume: Boolean = false,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        var isCallbackSent = false
        val handler = Handler(Looper.getMainLooper())
        showDialogIfNeeded(activity, true, dialogModel)

        var timeoutRunnable: Runnable? = null
        if (timeoutMillis > 0) {
            timeoutRunnable = Runnable {
                if (!isCallbackSent) {
                    isCallbackSent = true
                    LoadingDialog.hideLoadingDialog()
                    onSuccessListener?.onSuccess(false)
                    Log.d(TAG, "Monetization :- loadAndShowAd timed out while waiting for $adUnitId")
                }
            }.also { handler.postDelayed(it, timeoutMillis) }
        }

        val checkHandler = Handler(Looper.getMainLooper())
        val checkRunnable = object : Runnable {
            override fun run() {
                if (isCallbackSent) return
                val ad = InterstitialAdPreloader.pollAd(adUnitId)
                if (ad == null) {
                    checkHandler.postDelayed(this, POLL_INTERVAL_MS)
                    return
                }
                checkHandler.removeCallbacks(this)
                timeoutRunnable?.let(handler::removeCallbacks)
                if (stopPreloadOnConsume) stopPreloadBuffer(adUnitId)
                Log.d(TAG, "Monetization :- Ad became available while waiting → showing $adUnitId")
                LoadingDialog.hideLoadingDialog()
                showInterstitialAd(activity, ad, adUnitId, onSuccessListener)
            }
        }
        checkHandler.post(checkRunnable)
    }

    // ---------------------------------------------------------------- placement variants

    @JvmOverloads
    fun loadAdForPlacement(
        placementKey: String,
        point: String? = null,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onSuccessListener?.onSuccess(false) }
        loadAd(id, onSuccessListener)
    }

    @JvmOverloads
    fun loadAdWithTimeOutForPlacement(
        placementKey: String,
        timeOut: Long,
        point: String? = null,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onSuccessListener?.onSuccess(false) }
        loadAdWithTimeOut(id, timeOut, onSuccessListener)
    }

    @JvmOverloads
    fun showAdForPlacement(
        activity: Activity,
        placementKey: String,
        showDialog: Boolean = false,
        dialogTimeout: Long = 0L,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        point: String? = null,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onSuccessListener?.onSuccess(true) }
        showAd(activity, id, showDialog, dialogTimeout, dialogModel, onSuccessListener)
    }

    @JvmOverloads
    fun showAndLoadAdForPlacement(
        activity: Activity,
        placementKey: String,
        showDialog: Boolean? = false,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        timeOut: Long = 0L,
        point: String? = null,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onSuccessListener?.onSuccess(true) }
        showAndLoadAd(activity, id, showDialog, dialogModel, timeOut, onSuccessListener)
    }

    @JvmOverloads
    fun showAdWithTimeAndCounterForPlacement(
        activity: Activity,
        placementKey: String,
        showDialog: Boolean = false,
        dialogTimeout: Long = 0L,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        showForcefully: Boolean = false,
        point: String? = null,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onSuccessListener?.onSuccess(true) }
        showAdWithTimeAndCounter(activity, id, showDialog, dialogTimeout, dialogModel, showForcefully, onSuccessListener)
    }

    @JvmOverloads
    fun loadAndShowAdForPlacement(
        activity: Activity,
        placementKey: String,
        showDialog: Boolean = true,
        dialogTimeout: Long = 0L,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        timeoutMillis: Long = 0L,
        point: String? = null,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
        onAdLoadedListener: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
        if (id == null) {
            onAdLoadedListener?.onSuccess(false)
            onSuccessListener?.onSuccess(true)
            return
        }
        loadAndShowAd(
            activity, id, showDialog, dialogTimeout, dialogModel, timeoutMillis, onSuccessListener, onAdLoadedListener,
        )
    }

    @JvmOverloads
    fun isAdLoadedForPlacement(placementKey: String, point: String? = null): Boolean {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG) ?: return false
        return isAdLoaded(id)
    }

    // ---------------------------------------------------------------- showing

    private fun showInterstitialAd(
        activity: Activity,
        ad: InterstitialAd,
        adUnitId: String,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdDismissedFullScreenContent() = onMain {
                removePendingDirectAd(adUnitId)
                resetFrequencyCap()
                adController.shouldShowOpenAd = true
                onSuccessListener?.onSuccess(true)
                Log.d(TAG, "Monetization :- Interstitial dismissed for $adUnitId")
                analytics("ad_dismissed")
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) = onMain {
                removePendingDirectAd(adUnitId)
                onSuccessListener?.onSuccess(false)
                Log.d(TAG, "Monetization :- Failed to show $adUnitId: ${fullScreenContentError.message}")
            }

            override fun onAdShowedFullScreenContent() {
                adController.shouldShowOpenAd = false
                isAdShown = true
                analytics("ad_shown")
            }

            override fun onAdClicked() {
                analytics("ad_clicked")
            }

            override fun onAdPaid(value: AdValue) {
                CoroutineScope(Dispatchers.IO).launch {
                    AdsAnalytics.logAppsFlyerRevenue(adUnitId, "Interstitial", value, activity.application)
                }
            }
        }
        ad.show(activity)
    }

    /** Resets the pacing timer and counter. Runs after every interstitial and app-open ad. */
    fun resetFrequencyCap() {
        TimeManager.getInstance().reset()
        mInterstitialAdCounter = 0
        Log.d(TAG, "Monetization :- Interstitial frequency cap (timer + counter) reset")
    }

    @MainThread
    private fun shouldShowInterstitialAd(showForceFully: Boolean): Boolean {
        if (showForceFully) return true
        mInterstitialAdCounter++
        val elapsedTime = TimeManager.getInstance().getElapsedTimeInSecs()
        val adCounterMet = mInterstitialAdCounter >= adController.interstitialCounter
        val minTimeMet = elapsedTime >= adController.interstitialAdMinTime
        val maxTimeMet = elapsedTime >= adController.interstitialAdMaxTime
        val decision = (adCounterMet && minTimeMet) || maxTimeMet
        Log.d(
            TAG,
            """
            Monetization Check:
            - Counter: $mInterstitialAdCounter Required: ${adController.interstitialCounter} → Met: $adCounterMet
            - Elapsed Time: $elapsedTime sec
                • Min Required: ${adController.interstitialAdMinTime} → Met: $minTimeMet
                  OR
                • Max Allowed: ${adController.interstitialAdMaxTime} → Met: $maxTimeMet
            - Final Decision: $decision
            """.trimIndent()
        )
        return decision
    }

    private companion object {
        const val WAIT_TIMEOUT_MS = 8000L
        const val DIRECT_DIALOG_DELAY_MS = 500L
        const val POLL_INTERVAL_MS = 300L
    }
}
