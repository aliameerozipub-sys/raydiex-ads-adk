package com.raydiex.ads.domain.ads.interstitial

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
import com.raydiex.ads.domain.utils.PreloadSessions
import com.raydiex.ads.domain.utils.TimeManager
import com.raydiex.ads.domain.utils.Utilities
import com.raydiex.ads.domain.utils.WaitStep
import com.raydiex.ads.domain.utils.isOnScreen
import com.raydiex.ads.domain.utils.nextWaitStep
import com.raydiex.ads.domain.utils.onMain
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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Interstitial ads. Two loading paths:
 *  - preloader: [InterstitialAdPreloader] with buffer size 1, used by [loadAd] / [loadAdWithTimeOut];
 *  - direct: [InterstitialAd.load], used only by [loadAndShowAd] when nothing is preloaded. A directly
 *    loaded ad that is not shown at once is kept for the next call for up to 55 minutes.
 *
 * An ad is handed to exactly one caller. An ad whose screen is no longer visible when it is time to
 * show it is kept for the next call instead, and the callback reports false.
 */
class InterstitialAdLoader(
    private val context: Context,
    private val adController: AdController,
) : IInterstitialAdLoader {

    private val TAG = "InterstitialAdLoader"

    private val preloads = PreloadSessions()
    private val pendingDirectAds = ParkedAds<InterstitialAd>(PARKED_AD_MAX_AGE_MS, SystemClock::elapsedRealtime) { adUnitId, ad ->
        Log.d(TAG, "Monetization :- Interstitial parked ad expired for $adUnitId — dropped")
        ad.destroy()
    }
    private val activeDirectLoads: MutableSet<String> = LinkedHashSet()
    private val directLock = Any()

    /** Callers that waited for an ad another caller is showing now; they get its result. Main thread only. */
    private val showWaiters = HashMap<String, MutableList<OnSuccessListener<Boolean>>>()
    private var isAdShown = false
    private var mInterstitialAdCounter = 0
    private var job: Job? = null

    private val mainHandler get() = Handler(Looper.getMainLooper())

    private fun analytics(action: String, name: String = "Interstitial_ad") =
        AnalyticsManager.getInstance(context).sendAnalytics(action, name)

    private fun finishDirectLoad(adUnitId: String) {
        synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
    }

    private fun isDirectLoading(adUnitId: String): Boolean =
        synchronized(directLock) { activeDirectLoads.contains(adUnitId) }

    private fun stopPreloadBuffer(adUnitId: String) {
        if (preloads.stop(adUnitId)) {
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
        if (initGate.defer { loadAd(adUnitId, onSuccessListener) }) return
        if (isAdLoaded(adUnitId)) {
            Log.d(TAG, "Monetization :- Ad already preloaded for $adUnitId")
            onSuccessListener?.onSuccess(true)
            return
        }
        if (preloads.isActive(adUnitId)) {
            Log.d(TAG, "Monetization :- Ad is already loading for $adUnitId")
            onSuccessListener?.onSuccess(false)
            return
        }
        // Only a failed session is left here; start over, so this call gets an answer.
        stopPreloadBuffer(adUnitId)
        val session = preloads.start(adUnitId)
        Log.d(TAG, "Monetization :- Preloading interstitial ad for $adUnitId...")
        val delivered = AtomicBoolean(false)
        val config = PreloadConfiguration(AdRequest.Builder(adUnitId).build(), 1)
        val started = InterstitialAdPreloader.start(adUnitId, config, object : PreloadCallback {
            override fun onAdPreloaded(preloadId: String, responseInfo: ResponseInfo) = onMain {
                Log.d(TAG, "Monetization :- Ad preloaded for $preloadId")
                preloads.loaded(adUnitId, session)
                if (delivered.compareAndSet(false, true)) {
                    analytics("ad_loaded")
                    onSuccessListener?.onSuccess(true)
                }
            }

            override fun onAdFailedToPreload(preloadId: String, adError: LoadAdError) = onMain {
                Log.d(TAG, "Monetization :- Failed to preload $preloadId: ${adError.message}")
                preloads.failed(adUnitId, session)
                if (delivered.compareAndSet(false, true)) {
                    analytics("ad_failed")
                    onSuccessListener?.onSuccess(false)
                }
            }

            override fun onAdsExhausted(preloadId: String) {
                Log.i(TAG, "Monetization :- Interstitial preload buffer exhausted for $preloadId")
            }
        })
        if (!started) {
            Log.e(TAG, "Monetization :- Could not start the preload for $adUnitId (another preloader uses this ad unit)")
            preloads.stop(adUnitId)
            onSuccessListener?.onSuccess(false)
        }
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
        if (initGate.defer { loadAdWithTimeOut(adUnitId, timeOut, onSuccessListener) }) return
        if (isAdLoaded(adUnitId)) {
            Log.d(TAG, "Monetization :- loadAdWithTimeOut: Ad already preloaded for $adUnitId")
            onSuccessListener?.onSuccess(true)
            return
        }
        if (preloads.isActive(adUnitId)) {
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
        // Not destroyAll(): that would also end preloaders the app started itself.
        preloads.stopAll().forEach { InterstitialAdPreloader.destroy(it) }
        job?.cancel()
        mInterstitialAdCounter = 0
        Log.d(TAG, "Monetization :- All interstitial ads destroyed and preload buffers torn down")
    }

    override fun destroy(adUnitId: String) {
        pendingDirectAds.remove(adUnitId)
        synchronized(directLock) { activeDirectLoads.remove(adUnitId) }
        if (preloads.stop(adUnitId)) InterstitialAdPreloader.destroy(adUnitId)
        Log.d(TAG, "Monetization :- Interstitial ad destroyed for adUnitId: $adUnitId")
    }

    /** Counts preloaded ads only; ads parked by the direct-load path are not included. */
    override fun isAdLoaded(adUnitId: String): Boolean =
        initGate.isReady && InterstitialAdPreloader.isAdAvailable(adUnitId)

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
        if (initGate.defer { showAd(activity, adUnitId, showDialog, dialogTimeout, dialogModel, onSuccessListener) }) return
        val polled = InterstitialAdPreloader.pollAd(adUnitId)
        when {
            polled != null -> {
                stopPreloadBuffer(adUnitId)
                if (showDialog) LoadingDialog.showLoadingDialog(activity, dialogModel ?: LoadingDialogModel())
                showReadyAd(activity, polled, adUnitId, if (showDialog) dialogTimeout else 0L, onSuccessListener)
            }
            preloads.isActive(adUnitId) -> {
                Log.d(TAG, "Monetization :- showAd Ad is already loading for $adUnitId → waiting")
                waitForPreloadToShowAd(activity, adUnitId, WAIT_TIMEOUT_MS, showDialog, dialogModel, true, onSuccessListener)
            }
            else -> {
                Log.d(TAG, "Monetization :- showAd loading new ad to show...")
                loadAndShowAd(
                    activity, adUnitId, showDialog, DIRECT_DIALOG_DELAY_MS, dialogModel, WAIT_TIMEOUT_MS,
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
        if (initGate.defer { showAndLoadAd(activity, adUnitId, showDialog, dialogModel, timeOut, onSuccessListener) }) return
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
            preloads.isActive(adUnitId) -> {
                Log.d(TAG, "Monetization :- showAndLoadAd Ad is already loading for $adUnitId → waiting")
                waitForPreloadToShowAd(activity, adUnitId, WAIT_TIMEOUT_MS, showDialog == true, dialogModel, false, onSuccessListener)
            }
            else -> {
                Log.d(TAG, "Monetization :- showAndLoadAd loading new ad to show...")
                loadAndShowAd(
                    activity, adUnitId, showDialog == true, DIRECT_DIALOG_DELAY_MS, dialogModel, WAIT_TIMEOUT_MS,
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
        if (initGate.defer {
                showAdWithTimeAndCounter(
                    activity, adUnitId, showDialog, dialogTimeout, dialogModel, showForcefully, onSuccessListener,
                )
            }
        ) {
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
            preloads.isActive(adUnitId) -> {
                Log.d(TAG, "Monetization :- ShowAdWithTimeAndCounter Ad is already loading for $adUnitId → waiting")
                waitForPreloadToShowAd(activity, adUnitId, WAIT_TIMEOUT_MS, showDialog, dialogModel, false, onSuccessListener)
            }
            else -> {
                Log.d(TAG, "Monetization :- ShowAdWithTimeAndCounter loading new ad to show...")
                loadAndShowAd(
                    activity, adUnitId, showDialog, DIRECT_DIALOG_DELAY_MS, dialogModel, WAIT_TIMEOUT_MS,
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
        if (initGate.defer {
                loadAndShowAd(
                    activity, adUnitId, showDialog, dialogTimeout, dialogModel, timeoutMillis, onSuccessListener,
                    onAdLoadedListener,
                )
            }
        ) {
            return
        }

        val polled = InterstitialAdPreloader.pollAd(adUnitId)
        if (polled != null) {
            stopPreloadBuffer(adUnitId)
            Log.d(TAG, "Monetization :- loadAndShowAd: showing already-preloaded ad for $adUnitId")
            showDialogIfNeeded(activity, showDialog, dialogModel)
            showReadyAd(activity, polled, adUnitId, dialogTimeout, onSuccessListener, onAdLoadedListener)
            return
        }

        val pending = pendingDirectAds.take(adUnitId)
        if (pending != null) {
            Log.d(TAG, "Monetization :- Showing freshly loaded ad for $adUnitId")
            showDialogIfNeeded(activity, showDialog, dialogModel)
            showReadyAd(activity, pending, adUnitId, dialogTimeout, onSuccessListener, onAdLoadedListener)
            return
        }

        if (isDirectLoading(adUnitId)) {
            Log.d(TAG, "Monetization :- Ad is already loading for $adUnitId → waiting")
            waitForLoadAndShowAd(
                activity, adUnitId, timeoutMillis, showDialog, dialogModel, onSuccessListener, onAdLoadedListener,
            )
            return
        }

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
                    if (!activity.isFinishing && showDialog) LoadingDialog.hideLoadingDialog()
                    reportFailure()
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
                    Log.d(TAG, "Monetization :- Ad loaded for $adUnitId")
                    analytics("ad_loaded")
                    timeoutRunnable?.let(handler::removeCallbacks)
                    if (isCallbackSent) {
                        Log.d(TAG, "Monetization :- Ad loaded after timeout – kept for next call")
                        pendingDirectAds.put(adUnitId, ad)
                        finishDirectLoad(adUnitId)
                    } else {
                        // The load counts as running until the ad is shown, so other callers keep waiting for it.
                        handler.postDelayed({
                            isCallbackSent = true
                            finishDirectLoad(adUnitId)
                            if (!activity.isFinishing) LoadingDialog.hideLoadingDialog()
                            onAdLoadedListener?.onSuccess(true)
                            showInterstitialAd(activity, ad, adUnitId, onSuccessListener)
                        }, DIRECT_DIALOG_DELAY_MS)
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) = onMain {
                    finishDirectLoad(adUnitId)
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
            finishDirectLoad(adUnitId)
            timeoutRunnable?.let(handler::removeCallbacks)
            if (showDialog) LoadingDialog.hideLoadingDialog()
            reportFailure()
        }
    }

    /**
     * Waits for the ad another [loadAndShowAd] call is loading. When that call shows the ad, this one
     * gets the same result once the ad is closed; when that call gave up, this one shows the ad. Ends
     * when the load ends without an ad, or after [timeoutMillis] (20 s when 0).
     */
    private fun waitForLoadAndShowAd(
        activity: Activity,
        adUnitId: String,
        timeoutMillis: Long,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        onSuccessListener: OnSuccessListener<Boolean>?,
        onAdLoadedListener: OnSuccessListener<Boolean>?,
    ) {
        val maxWaitMs = if (timeoutMillis > 0) timeoutMillis else DEFAULT_WAIT_TIMEOUT_MS
        val startedAt = SystemClock.elapsedRealtime()
        val handler = Handler(Looper.getMainLooper())
        showDialogIfNeeded(activity, showDialog, dialogModel)

        val check = object : Runnable {
            override fun run() {
                val ad = pendingDirectAds.take(adUnitId)
                val waitedMs = SystemClock.elapsedRealtime() - startedAt
                val step = nextWaitStep(ad != null, isDirectLoading(adUnitId), waitedMs, maxWaitMs)
                if (step == WaitStep.KEEP_WAITING) {
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                    return
                }
                if (showDialog) LoadingDialog.hideLoadingDialog()
                val currentShow = showWaiters[adUnitId]
                when {
                    ad != null -> {
                        Log.d(TAG, "Monetization :- Ad became available while waiting → showing $adUnitId")
                        onAdLoadedListener?.onSuccess(true)
                        showInterstitialAd(activity, ad, adUnitId, onSuccessListener)
                    }
                    step == WaitStep.LOAD_ENDED && currentShow != null -> {
                        Log.d(TAG, "Monetization :- The ad is shown by the call that loaded it → joining $adUnitId")
                        onAdLoadedListener?.onSuccess(true)
                        onSuccessListener?.let(currentShow::add)
                    }
                    else -> {
                        Log.d(TAG, "Monetization :- loadAndShowAd stopped waiting for $adUnitId ($step)")
                        onSuccessListener?.onSuccess(false)
                        onAdLoadedListener?.onSuccess(false)
                    }
                }
            }
        }
        handler.post(check)
    }

    private fun waitForPreloadToShowAd(
        activity: Activity,
        adUnitId: String,
        timeoutMillis: Long,
        showDialog: Boolean,
        dialogModel: LoadingDialogModel?,
        stopPreloadOnConsume: Boolean = false,
        onSuccessListener: OnSuccessListener<Boolean>?,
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
                    Log.d(TAG, "Monetization :- loadAndShowAd timed out while waiting for $adUnitId")
                }
            }.also { handler.postDelayed(it, timeoutMillis) }
        }

        val checkHandler = Handler(Looper.getMainLooper())
        val checkRunnable = object : Runnable {
            override fun run() {
                if (isCallbackSent) return
                val ad = InterstitialAdPreloader.pollAd(adUnitId)
                if (ad == null && !preloads.isActive(adUnitId)) {
                    isCallbackSent = true
                    timeoutRunnable?.let(handler::removeCallbacks)
                    if (showDialog) LoadingDialog.hideLoadingDialog()
                    Log.d(TAG, "Monetization :- The preload ended without an ad while waiting for $adUnitId")
                    onSuccessListener?.onSuccess(false)
                    return
                }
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

    /** Shows a loaded ad after [delayMs]. Until then [loadAndShowAd] calls for the unit wait for it, as for a load. */
    private fun showReadyAd(
        activity: Activity,
        ad: InterstitialAd,
        adUnitId: String,
        delayMs: Long,
        onSuccessListener: OnSuccessListener<Boolean>?,
        onAdLoadedListener: OnSuccessListener<Boolean>? = null,
    ) {
        synchronized(directLock) { activeDirectLoads.add(adUnitId) }
        mainHandler.postDelayed({
            finishDirectLoad(adUnitId)
            LoadingDialog.hideLoadingDialog()
            onAdLoadedListener?.onSuccess(true)
            showInterstitialAd(activity, ad, adUnitId, onSuccessListener)
        }, delayMs)
    }

    private fun showInterstitialAd(
        activity: Activity,
        ad: InterstitialAd,
        adUnitId: String,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        if (!activity.isOnScreen()) {
            Log.d(TAG, "Monetization :- Screen not visible at show time — ad kept for next call ($adUnitId)")
            pendingDirectAds.put(adUnitId, ad)
            onSuccessListener?.onSuccess(false)
            return
        }
        val waiters = ArrayList<OnSuccessListener<Boolean>>()
        showWaiters[adUnitId] = waiters
        fun complete(success: Boolean) {
            if (showWaiters[adUnitId] === waiters) showWaiters.remove(adUnitId)
            onSuccessListener?.onSuccess(success)
            waiters.forEach { it.onSuccess(success) }
        }

        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdDismissedFullScreenContent() = onMain {
                resetFrequencyCap()
                adController.shouldShowOpenAd = true
                complete(true)
                Log.d(TAG, "Monetization :- Interstitial dismissed for $adUnitId")
                analytics("ad_dismissed")
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) = onMain {
                complete(false)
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
        const val DEFAULT_WAIT_TIMEOUT_MS = 20_000L
        const val DIRECT_DIALOG_DELAY_MS = 500L
        const val POLL_INTERVAL_MS = 300L
    }
}
