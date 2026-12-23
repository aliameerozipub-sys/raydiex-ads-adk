package com.raydiex.ads.domain.ads.native_ad

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.RatingBar
import android.widget.TextView
import androidx.annotation.MainThread
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import com.raydiex.ads.R
import com.raydiex.ads.domain.ads.listeners.OnSuccessListener
import com.raydiex.ads.domain.ads.listeners.OnSuccessListenerNative
import com.raydiex.ads.domain.analytics.AdsAnalytics
import com.raydiex.ads.domain.annotations.AdUnitIdValidator
import com.raydiex.ads.domain.annotations.ValidateAdUnitId
import com.raydiex.ads.domain.core.initGate
import com.raydiex.ads.domain.model.CachedNativeAdModel
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys
import com.raydiex.ads.domain.utils.ActivityDestroyedCallbacks
import com.raydiex.ads.domain.utils.AdController
import com.raydiex.ads.domain.utils.AnalyticsManager
import com.raydiex.ads.domain.utils.OwnerRegistry
import com.raydiex.ads.domain.utils.PlacementResolver
import com.raydiex.ads.domain.utils.RetiredAds
import com.raydiex.ads.domain.utils.Utilities
import com.raydiex.ads.domain.utils.WaitStep
import com.raydiex.ads.domain.utils.findActivity
import com.raydiex.ads.domain.utils.nextWaitStep
import com.raydiex.ads.domain.utils.onMain
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.VideoController
import com.google.android.libraries.ads.mobile.sdk.common.VideoOptions
import com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader as GmaNativeAdLoader

/**
 * Native ads. Loaded ads are cached per ad unit for up to an hour (Google's native ads expire
 * after an hour). A cached ad's refresh clock starts the first time it is shown; later show calls
 * replace it in the background once [AdController.nativeAdRefreshTime] has passed. There is no
 * periodic timer.
 *
 * An ad that is replaced while on screen stays alive until it leaves the screen: its container
 * shows another ad, or its screen is destroyed. A failed load never destroys the cached ad.
 *
 * Templates are inflated with the container's context, so they get the screen's theme.
 */
class NativeAdLoader(
    private val context: Context,
    private val adController: AdController,
) : INativeAdLoader {

    private val adsCache: MutableMap<String, CachedNativeAdModel> = LinkedHashMap()
    private val activeLoadingRequests: MutableSet<String> = LinkedHashSet()
    private val cacheLock = Any()
    private val activeTimers: MutableMap<String, Handler> = LinkedHashMap()
    private val asyncScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val asyncOperationScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** Ads currently displayed, grouped by the screen that displays them. */
    private val screenAds = OwnerRegistry<Activity, NativeAd>()

    /** Ads replaced in the cache while on screen; destroyed once they leave it. */
    private val retiredAds = RetiredAds<NativeAd> { ad ->
        screenAds.remove(ad)
        ad.destroy()
    }
    private val screenCallbacks = ActivityDestroyedCallbacks(::onScreenDestroyed)

    private fun analytics(action: String, name: String) =
        AnalyticsManager.getInstance(context).sendAnalytics(action, name)

    // ---------------------------------------------------------------- cache

    private fun isLoaded(adUnitId: String): Boolean =
        synchronized(cacheLock) { adsCache[adUnitId]?.let { !it.isExpired() } ?: false }

    /** The cached entry of [adUnitId] if it has not expired. An expired entry is dropped. */
    private fun getValidCachedEntry(adUnitId: String): CachedNativeAdModel? {
        val expired = synchronized(cacheLock) {
            val cached = adsCache[adUnitId] ?: return null
            if (!cached.isExpired()) return cached
            adsCache.remove(adUnitId)
            cached
        }
        Log.d(TAG, "Monetization :- Native ad expired for unit: $adUnitId")
        retire(adUnitId, expired)
        return null
    }

    private fun getValidCachedAd(adUnitId: String): NativeAd? = getValidCachedEntry(adUnitId)?.ad

    private fun cacheAd(adUnitId: String, ad: NativeAd) {
        val previous = synchronized(cacheLock) {
            val previous = adsCache[adUnitId]
            adsCache[adUnitId] = CachedNativeAdModel(ad, System.currentTimeMillis(), 0L)
            activeLoadingRequests.remove(adUnitId)
            previous
        }
        if (previous != null && previous.ad !== ad) retire(adUnitId, previous)
    }

    /** An ad leaving the cache: destroyed now if no screen shows it, otherwise once it leaves the screen. */
    private fun retire(adUnitId: String, entry: CachedNativeAdModel) {
        retiredAds.retire(entry.ad, adUnitId, wasShown = screenAds.isHeld(entry.ad))
    }

    private fun removeFromCache(adUnitId: String) {
        val removed = synchronized(cacheLock) {
            activeLoadingRequests.remove(adUnitId)
            adsCache.remove(adUnitId)
        }
        removed?.let { destroyAd(it.ad) }
    }

    private fun destroyAd(ad: NativeAd) {
        screenAds.remove(ad)
        ad.destroy()
    }

    private fun isLoading(adUnitId: String): Boolean = synchronized(cacheLock) { activeLoadingRequests.contains(adUnitId) }

    private fun stopTimer(adUnitId: String) {
        activeTimers[adUnitId]?.removeCallbacksAndMessages(null)
        activeTimers.remove(adUnitId)
    }

    /** Destroys the retired ads the closed screen was showing; cached ads stay for other screens. */
    private fun onScreenDestroyed(activity: Activity) {
        screenAds.removeOwner(activity)
            .filterNot(screenAds::isHeld)
            .forEach(retiredAds::release)
    }

    // ---------------------------------------------------------------- load

    @MainThread
    override fun loadAd(
        @ValidateAdUnitId adUnitId: String,
        timeoutMillis: Long,
        forceRefresh: Boolean,
        startVideoMuted: Boolean,
        onSuccessListener: OnSuccessListenerNative<Boolean, NativeAd>?,
    ) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- Invalid Ad Unit ID provided: $adUnitId")
            onSuccessListener?.onSuccess(false, null)
            return
        }
        if (!Utilities.shouldShowAd(context)) {
            onSuccessListener?.onSuccess(false, null)
            return
        }
        if (initGate.defer { loadAd(adUnitId, timeoutMillis, forceRefresh, startVideoMuted, onSuccessListener) }) return
        if (!forceRefresh && isAdLoaded(adUnitId)) {
            Log.d(TAG, "Monetization :- Native ad already cached for unit: $adUnitId")
            onSuccessListener?.onSuccess(true, getValidCachedAd(adUnitId))
            return
        }
        if (isLoading(adUnitId)) {
            Log.d(TAG, "Monetization :- Native ad is already loading for unit: $adUnitId")
            onSuccessListener?.onSuccess(false, null)
            return
        }
        synchronized(cacheLock) { activeLoadingRequests.add(adUnitId) }
        Log.d(
            TAG,
            "Monetization :- Starting to preload native ad for unit: $adUnitId" +
                if (timeoutMillis > 0) " with timeout $timeoutMillis ms" else ""
        )

        var isTimedOut = false
        var isCallbackSent = false
        val handler = Handler(Looper.getMainLooper())
        var timeoutRunnable: Runnable? = null
        if (timeoutMillis > 0) {
            timeoutRunnable = Runnable {
                if (!isCallbackSent) {
                    isTimedOut = true
                    isCallbackSent = true
                    onSuccessListener?.onSuccess(false, null)
                    Log.d(TAG, "Monetization :- Native ad preload timeout reached for unit: $adUnitId ($timeoutMillis ms)")
                }
            }.also { handler.postDelayed(it, timeoutMillis) }
        }

        val request = NativeAdRequest.Builder(adUnitId, listOf(NativeAd.NativeAdType.NATIVE))
            .setVideoOptions(VideoOptions.Builder().setStartMuted(startVideoMuted).build())
            .build()
        GmaNativeAdLoader.load(request, object : NativeAdLoaderCallback {
            override fun onNativeAdLoaded(nativeAd: NativeAd) = onMain {
                timeoutRunnable?.let(handler::removeCallbacks)
                cacheAd(adUnitId, nativeAd)
                setupNativeAdEventCallback(nativeAd, adUnitId, AD_TYPE)
                analytics("ad_loaded", AD_TYPE)
                if (!isTimedOut && !isCallbackSent) {
                    isCallbackSent = true
                    Log.d(TAG, "Monetization :- Native ad preloaded successfully for unit: $adUnitId")
                    onSuccessListener?.onSuccess(true, nativeAd)
                } else {
                    Log.d(
                        TAG,
                        "Monetization :- Native ad loaded after timeout/callback for unit: $adUnitId – cached for future use"
                    )
                    if (!isCallbackSent) {
                        isCallbackSent = true
                        onSuccessListener?.onSuccess(false, null)
                    }
                }
            }

            override fun onAdFailedToLoad(adError: LoadAdError) = onMain {
                timeoutRunnable?.let(handler::removeCallbacks)
                // Keep any ad already cached for this unit: it may be on screen right now.
                synchronized(cacheLock) { activeLoadingRequests.remove(adUnitId) }
                Log.e(TAG, "Monetization :- Native ad failed to load: ${adError.message}")
                analytics("ad_failed", AD_TYPE)
                if (!isCallbackSent) {
                    isCallbackSent = true
                    onSuccessListener?.onSuccess(false, null)
                }
            }
        })
    }

    @MainThread
    override fun loadAndShow(
        @ValidateAdUnitId adUnitId: String,
        builder: NativeAdBuilder,
        forceLoadNewAd: Boolean,
        timeoutMillis: Long,
        startVideoMuted: Boolean,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- Invalid Ad Unit ID provided: $adUnitId")
            hideShimmer(builder)
            onSuccessListener?.onSuccess(false)
            return
        }
        if (!Utilities.shouldShowAd(context)) {
            Log.d(TAG, "Monetization :- Native loadAndShow: Ad skipped (premium or no network) for unit: $adUnitId")
            hideShimmer(builder)
            onSuccessListener?.onSuccess(false)
            return
        }
        if (initGate.defer {
                loadAndShow(adUnitId, builder, forceLoadNewAd, timeoutMillis, startVideoMuted, onSuccessListener)
            }
        ) {
            showShimmer(builder)
            return
        }
        val cached = getValidCachedEntry(adUnitId)
        if (cached != null) {
            val shown = showCachedAd(cached, builder, adUnitId, startVideoMuted, forceLoadNewAd, logTimerStart = true)
            onSuccessListener?.onSuccess(shown)
            return
        }
        if (isLoading(adUnitId)) {
            Log.d(TAG, "Monetization :- Native ad is already loading for unit: $adUnitId → waiting")
            waitForLoadToShowAd(timeoutMillis, builder, adUnitId, AD_TYPE, onSuccessListener)
            return
        }
        Log.d(
            TAG,
            "Monetization :- Native loadAndShow: Starting fresh load for unit: $adUnitId" +
                if (timeoutMillis > 0) " with timeout $timeoutMillis ms" else ""
        )
        showShimmer(builder)
        loadAd(adUnitId, timeoutMillis, false, startVideoMuted) { success, ad ->
            Log.d(
                TAG,
                "Monetization :- Native loadAndShow: Ad load completed for unit: $adUnitId - success: $success, ad: $ad"
            )
            hideShimmer(builder)
            val shown = success && ad != null && displayNativeAd(ad, builder, adUnitId, AD_TYPE)
            onSuccessListener?.onSuccess(shown)
        }
    }

    /**
     * Shows a cached (unexpired) ad, starts its refresh clock on first display, and replaces it in
     * the background when it is due. False when the screen is already closed.
     */
    private fun showCachedAd(
        cached: CachedNativeAdModel,
        builder: NativeAdBuilder,
        adUnitId: String,
        startVideoMuted: Boolean,
        forceLoadNewAd: Boolean,
        logTimerStart: Boolean,
    ): Boolean {
        Log.d(TAG, "Monetization :- Showing cached native ad for unit: $adUnitId")
        hideShimmer(builder)
        if (!displayNativeAd(cached.ad, builder, adUnitId, AD_TYPE)) return false

        val now = System.currentTimeMillis()
        synchronized(cacheLock) {
            if (cached.firstShownTime == 0L) {
                adsCache[adUnitId] = cached.copy(firstShownTime = now)
                if (logTimerStart) Log.d(TAG, "Monetization :- Timer started for a fresh ad instance: $adUnitId")
            } else {
                Log.d(TAG, "Monetization :- Timer already running for ad instance: $adUnitId")
            }
        }
        val current = synchronized(cacheLock) { adsCache[adUnitId] } ?: cached
        val elapsed = now - current.firstShownTime
        val refreshMs = adController.nativeAdRefreshTime
        when {
            current.needsRefresh(refreshMs) || forceLoadNewAd -> {
                Log.d(TAG, "Monetization :- loadAndShow → Refreshing: Ad has been active for ${elapsed / 1000}s")
                startBackgroundRefresh(adUnitId, builder, startVideoMuted)
            }
            refreshMs > 0 -> {
                val remainingSec = (refreshMs - elapsed) / 1000
                Log.d(TAG, "Monetization :- loadAndShow → Ad is fresh. Will refresh in ${remainingSec}s")
            }
            else -> Log.d(TAG, "Monetization :- loadAndShow → Ad is fresh. Will not refresh")
        }
        return true
    }

    /**
     * Shows the ad of an in-flight load once it arrives. Gives up when that load ends without an
     * ad, or after [timeoutMillis] (20 s when 0), so waiting always ends.
     */
    private fun waitForLoadToShowAd(
        timeoutMillis: Long,
        builder: NativeAdBuilder,
        adUnitId: String,
        adType: String,
        onSuccessListener: OnSuccessListener<Boolean>?,
    ) {
        val maxWaitMs = if (timeoutMillis > 0) timeoutMillis else DEFAULT_WAIT_TIMEOUT_MS
        val startedAt = SystemClock.elapsedRealtime()
        val handler = Handler(Looper.getMainLooper())
        val check = object : Runnable {
            override fun run() {
                val ad = getValidCachedAd(adUnitId)
                val waitedMs = SystemClock.elapsedRealtime() - startedAt
                val step = nextWaitStep(ad != null, isLoading(adUnitId), waitedMs, maxWaitMs)
                if (step == WaitStep.KEEP_WAITING) {
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                    return
                }
                hideShimmer(builder)
                if (ad != null) {
                    Log.d(TAG, "Monetization :- Ad became available while waiting → showing $adUnitId")
                    onSuccessListener?.onSuccess(displayNativeAd(ad, builder, adUnitId, adType))
                    return
                }
                if (step == WaitStep.TIMED_OUT) {
                    Log.d(TAG, "Monetization :- waitForLoadToShowAd timed out while waiting for $adUnitId")
                } else {
                    Log.d(TAG, "Monetization :- waitForLoadToShowAd: the load for $adUnitId ended without an ad")
                }
                onSuccessListener?.onSuccess(false)
            }
        }
        handler.post(check)
    }

    @MainThread
    override fun showPreloadedAd(
        lifecycleOwner: LifecycleOwner,
        builder: NativeAdBuilder,
        @ValidateAdUnitId adUnitId: String,
        startVideoMuted: Boolean,
        onSuccessListener: ((success: Boolean) -> Unit)?,
    ) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- showPreloadedAd - Invalid Ad Unit ID provided: $adUnitId")
            hideShimmer(builder)
            onSuccessListener?.invoke(false)
            return
        }
        if (!Utilities.shouldShowAd(context)) {
            Log.d(TAG, "Monetization :- showPreloadedAd - Native Ad skipped (premium or no network) for unit: $adUnitId")
            hideShimmer(builder)
            onSuccessListener?.invoke(false)
            return
        }
        val listener = onSuccessListener?.let { callback -> OnSuccessListener<Boolean> { callback(it) } }
        val cached = getValidCachedEntry(adUnitId)
        when {
            cached != null -> {
                val shown = showCachedAd(
                    cached, builder, adUnitId, startVideoMuted, forceLoadNewAd = false, logTimerStart = false,
                )
                onSuccessListener?.invoke(shown)
            }
            isLoading(adUnitId) -> {
                Log.d(TAG, "Monetization :- showPreloadedAd - Native ad is already loading for unit: $adUnitId → waiting")
                showShimmer(builder)
                waitForLoadToShowAd(0L, builder, adUnitId, AD_TYPE, listener)
            }
            else -> {
                Log.d(TAG, "Monetization :- showPreloadedAd - Native Starting fresh load for unit: $adUnitId")
                loadAndShow(adUnitId, builder, false, 0L, startVideoMuted, listener)
            }
        }
    }

    private fun startBackgroundRefresh(adUnitId: String, builder: NativeAdBuilder, startVideoMuted: Boolean = true) {
        loadAd(adUnitId, 0L, true, startVideoMuted) { success, newAd ->
            if (success && newAd != null) {
                Log.d(TAG, "Monetization :- Background refresh successful for unit: $adUnitId → replacing current ad")
                hideShimmer(builder)
                displayNativeAd(newAd, builder, adUnitId, AD_TYPE)
            }
        }
    }

    // ---------------------------------------------------------------- destroy / query

    override fun destroy(adUnitId: String?) {
        if (adUnitId == null) {
            val cachedAds = synchronized(cacheLock) {
                Log.d(TAG, "Monetization :- Destroying all native ads. Cached ads count: ${adsCache.size}")
                adsCache.values.map { it.ad }.also {
                    adsCache.clear()
                    activeLoadingRequests.clear()
                }
            }
            cachedAds.forEach { it.destroy() }
            retiredAds.releaseAll()
            screenAds.clear()
            asyncScope.cancel()
            Log.d(TAG, "Monetization :- All native ads destroyed")
        } else {
            Log.d(TAG, "Monetization :- Destroying specific native ad for unit: $adUnitId")
            destroyById(adUnitId)
        }
    }

    fun destroyById(adUnitId: String) {
        Log.d(TAG, "Monetization :- Destroying specific ad for unit: $adUnitId")
        removeFromCache(adUnitId)
        retiredAds.releaseUnit(adUnitId)
    }

    override fun isAdLoaded(adUnitId: String): Boolean = isLoaded(adUnitId)

    /** Destroys the ad of [placementKey] even when the placement is disabled. */
    fun destroyForPlacement(placementKey: String) {
        val id = adController.placementId(placementKey)
        if (id.isNotEmpty()) destroyById(id)
    }

    // ---------------------------------------------------------------- placement variants

    @MainThread
    @JvmOverloads
    fun loadAdForPlacement(
        placementKey: String,
        timeoutMillis: Long = 0L,
        forceRefresh: Boolean = false,
        startVideoMuted: Boolean = true,
        point: String? = null,
        onSuccessListener: OnSuccessListenerNative<Boolean, NativeAd>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return run { onSuccessListener?.onSuccess(false, null) }
        loadAd(id, timeoutMillis, forceRefresh, startVideoMuted, onSuccessListener)
    }

    @MainThread
    @JvmOverloads
    fun loadFullScreenNativeAd(
        timeoutMillis: Long = 0L,
        forceRefresh: Boolean = false,
        startVideoMuted: Boolean = true,
        point: String? = null,
        onSuccessListener: OnSuccessListenerNative<Boolean, NativeAd>? = null,
    ) {
        loadAdForPlacement(
            AdPlacementKeys.FULL_SCREEN_NATIVE, timeoutMillis, forceRefresh, startVideoMuted, point, onSuccessListener,
        )
    }

    @MainThread
    @JvmOverloads
    fun showFullScreenNativeAd(
        lifecycleOwner: LifecycleOwner,
        builder: NativeAdBuilder,
        startVideoMuted: Boolean = true,
        point: String? = null,
        onSuccessListener: ((Boolean) -> Unit)? = null,
    ) {
        showPreloadedAdForPlacement(
            lifecycleOwner, builder, AdPlacementKeys.FULL_SCREEN_NATIVE, startVideoMuted, point, onSuccessListener,
        )
    }

    @MainThread
    @JvmOverloads
    fun loadAndShowForPlacement(
        placementKey: String,
        builder: NativeAdBuilder,
        forceLoadNewAd: Boolean = false,
        timeoutMillis: Long = 0L,
        startVideoMuted: Boolean = true,
        point: String? = null,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
        if (id == null) {
            hideShimmer(builder)
            builder.frameLayout?.visibility = View.GONE
            onSuccessListener?.onSuccess(false)
            return
        }
        loadAndShow(
            id, applyDesignColors(placementKey, builder), forceLoadNewAd, timeoutMillis, startVideoMuted,
            onSuccessListener,
        )
    }

    @MainThread
    @JvmOverloads
    fun showPreloadedAdForPlacement(
        lifecycleOwner: LifecycleOwner,
        builder: NativeAdBuilder,
        placementKey: String,
        startVideoMuted: Boolean = true,
        point: String? = null,
        onSuccessListener: ((Boolean) -> Unit)? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
        if (id == null) {
            hideShimmer(builder)
            builder.frameLayout?.visibility = View.GONE
            onSuccessListener?.invoke(false)
            return
        }
        showPreloadedAd(lifecycleOwner, applyDesignColors(placementKey, builder), id, startVideoMuted, onSuccessListener)
    }

    @JvmOverloads
    fun isAdLoadedForPlacement(placementKey: String, point: String? = null): Boolean {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG) ?: return false
        return isLoaded(id)
    }

    // ---------------------------------------------------------------- rendering

    private fun applyDesignColors(placementKey: String, builder: NativeAdBuilder): NativeAdBuilder =
        builder.withDefaultColors(
            adController.adConfig.nativeAdDesign.colorsFor(placementKey, isDarkTheme(builder.frameLayout?.context ?: context)),
            context.resources.displayMetrics.density,
        )

    /** Night mode of the container's context, so an app-chosen theme wins over the system setting. */
    private fun isDarkTheme(themedContext: Context): Boolean =
        (themedContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun setupNativeAdEventCallback(nativeAd: NativeAd, adUnitId: String, adType: String) {
        nativeAd.adEventCallback = object : NativeAdEventCallback {
            override fun onAdClicked() {
                Log.d(TAG, "Monetization :- $adType ad clicked")
                analytics("ad_clicked", adType)
            }

            override fun onAdImpression() {
                analytics("ad_shown", adType)
            }

            override fun onAdPaid(value: AdValue) {
                asyncOperationScope.launch(Dispatchers.IO) {
                    AdsAnalytics.logAppsFlyerRevenue(adUnitId, adType, value, context.applicationContext)
                }
            }
        }
    }

    /**
     * Shows [nativeAd] in the builder's container. False when the container's screen closed while the ad
     * was loading: attaching then would keep the closed Activity and the ad in memory for good, because
     * [onScreenDestroyed] has already run. The ad stays cached for the next screen.
     */
    private fun displayNativeAd(nativeAd: NativeAd, builder: NativeAdBuilder, adUnitId: String, adType: String): Boolean {
        if (builder.frameLayout?.context?.findActivity()?.isDestroyed == true) {
            Log.d(TAG, "Monetization :- $adType ad not shown, its screen is closed — kept for the next one ($adUnitId)")
            return false
        }
        val adView = inflateAdView(builder)
        populateNativeAdView(nativeAd, adView, builder, adUnitId)
        attachAdView(adView, nativeAd, builder)
        return true
    }

    /** The template root must be a Next-Gen [NativeAdView]. Uses the container's (themed) context. */
    private fun inflateAdView(builder: NativeAdBuilder): NativeAdView {
        val layoutId = if (builder.layout == 0) R.layout.admob_small_native_media else builder.layout
        val themedContext = builder.frameLayout?.context ?: context
        return LayoutInflater.from(themedContext).inflate(layoutId, null) as NativeAdView
    }

    /**
     * Puts [adView] in the builder's container. An ad it replaces there is destroyed if it was
     * retired and no other screen still shows it.
     */
    private fun attachAdView(adView: NativeAdView, nativeAd: NativeAd, builder: NativeAdBuilder) {
        val container = builder.frameLayout ?: return
        val replaced = (0 until container.childCount)
            .mapNotNull { container.getChildAt(it).getTag(R.id.raydiex_native_ad_tag) as? NativeAd }
            .filter { it !== nativeAd }
        adView.setTag(R.id.raydiex_native_ad_tag, nativeAd)
        container.removeAllViews()
        container.addView(adView)
        if (container.visibility == View.GONE) container.visibility = View.VISIBLE

        val screen = container.context.findActivity()
        if (screen != null) {
            screenCallbacks.registerWith(screen)
            screenAds.add(screen, nativeAd)
        }
        replaced.forEach { old ->
            screen?.let { screenAds.remove(it, old) }
            if (!screenAds.isHeld(old)) retiredAds.release(old)
        }
    }

    private fun showShimmer(builder: NativeAdBuilder) {
        builder.frameLayout?.visibility = View.GONE
        builder.shimmerFrameLayout?.startShimmer()
        builder.shimmerFrameLayout?.visibility = View.VISIBLE
    }

    private fun hideShimmer(builder: NativeAdBuilder) {
        builder.shimmerFrameLayout?.stopShimmer()
        builder.shimmerFrameLayout?.visibility = View.GONE
    }

    /** Any exception here (missing ad_media) leaves the ad unregistered. */
    @MainThread
    private fun populateNativeAdView(nativeAd: NativeAd, adView: NativeAdView, builder: NativeAdBuilder, adUnitId: String) {
        try {
            applyCustomStyling(adView, builder)
            val mediaView = configureAdViews(adView, nativeAd, builder)
            setupCloseButton(adView, nativeAd, adUnitId)
            setupVideoController(nativeAd)
            adView.registerNativeAd(nativeAd, mediaView)
        } catch (e: Exception) {
            Log.e(TAG, "Monetization :- Error populating ad view for unit: $adUnitId: ${e.message}", e)
        }
    }

    private fun applyCustomStyling(adView: NativeAdView, builder: NativeAdBuilder) {
        val card = adView.findViewById<View>(R.id.clAd)
        val bgColor = parseColorOrNull(builder.adBgColor)
        if (card != null && bgColor != null) {
            card.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = builder.adBgRadius.toFloat()
                if (builder.showBgStroke) {
                    setStroke(builder.strokeWidth, parseColorOrNull(builder.strokeColor) ?: DEFAULT_STROKE_COLOR)
                }
                setColor(bgColor)
            }
        }

        adView.findViewById<View>(R.id.ad_call_to_action)?.let { cta ->
            parseColorOrNull(builder.ctaBgColor)?.let {
                cta.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = builder.ctaRadius.toFloat()
                    setColor(it)
                }
            }
            parseColorOrNull(builder.ctaTextColor)?.let { (cta as? TextView)?.setTextColor(it) }
        }

        parseColorOrNull(builder.adTitleColor)?.let { adView.textViewOrNull(R.id.ad_headline)?.setTextColor(it) }
        parseColorOrNull(builder.adBodyColor)?.let { adView.textViewOrNull(R.id.ad_body)?.setTextColor(it) }

        findAdBadge(adView)?.let { badge ->
            val labelBgColor = parseColorOrNull(builder.adLabelBgColor)
            val labelStrokeColor = parseColorOrNull(builder.adLabelStrokeColor)
            if (labelBgColor != null || labelStrokeColor != null) {
                badge.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = builder.adLabelRadius.toFloat()
                    setColor(labelBgColor ?: 0)
                    labelStrokeColor?.let { setStroke(builder.strokeWidth, it) }
                }
            }
            parseColorOrNull(builder.adLabelTextColor)?.let { badge.setTextColor(it) }
        }
    }

    /** Null for a missing or malformed colour: that part keeps the template's own colour. */
    private fun parseColorOrNull(color: String?): Int? = try {
        color?.let(Color::parseColor)
    } catch (e: RuntimeException) {
        // Usually IllegalArgumentException; an empty string throws StringIndexOutOfBoundsException.
        Log.w(TAG, "Monetization :- Ignoring malformed colour '$color'")
        null
    }

    /** The "Ad" badge: `ad_label`, or the id a bundled template uses for it. */
    private fun findAdBadge(adView: NativeAdView): TextView? = AD_BADGE_IDS.firstNotNullOfOrNull { adView.textViewOrNull(it) }

    private fun View.textViewOrNull(id: Int): TextView? = findViewById<View>(id) as? TextView

    private fun configureAdViews(adView: NativeAdView, nativeAd: NativeAd, builder: NativeAdBuilder): MediaView {
        val mediaView = adView.findViewById<View>(R.id.ad_media) as? MediaView
        val mediaContainer = adView.findViewById<View>(R.id.constraintLayoutMedia)
        if (builder.showMedia) {
            mediaView?.visibility = View.VISIBLE
        } else {
            mediaView?.visibility = View.GONE
            mediaContainer?.visibility = View.GONE
        }

        adView.headlineView = adView.textViewOrNull(R.id.ad_headline)?.apply {
            isVisible = builder.showHeadline
            text = nativeAd.headline
        }
        adView.bodyView = adView.textViewOrNull(R.id.ad_body)?.apply {
            isVisible = builder.showBody && nativeAd.body != null
            text = nativeAd.body
        }
        adView.callToActionView = adView.findViewById<View>(R.id.ad_call_to_action)?.apply {
            isVisible = builder.showCallToAction && nativeAd.callToAction != null
            (this as? TextView)?.text = nativeAd.callToAction
        }
        adView.iconView = (adView.findViewById<View>(R.id.ad_app_icon) as? ImageView)?.apply {
            isVisible = builder.iconEnabled && nativeAd.icon != null
            setImageDrawable(nativeAd.icon?.drawable)
        }
        adView.priceView = adView.textViewOrNull(R.id.ad_price)?.apply {
            isVisible = builder.showPrice && nativeAd.price != null
            text = nativeAd.price
        }
        adView.storeView = adView.textViewOrNull(R.id.ad_store)?.apply {
            isVisible = builder.showStore && nativeAd.store != null
            text = nativeAd.store
        }
        adView.starRatingView = (adView.findViewById<View>(R.id.ad_stars) as? RatingBar)?.apply {
            isVisible = builder.showRating && nativeAd.starRating != null
            rating = nativeAd.starRating?.toFloat() ?: 0f
        }
        adView.advertiserView = adView.textViewOrNull(R.id.ad_advertiser)?.apply {
            isVisible = builder.showAdvertiser && nativeAd.advertiser != null
            text = nativeAd.advertiser
        }

        return requireNotNull(mediaView) { "Native ad layout is missing a MediaView with id ad_media" }
    }

    private fun setupCloseButton(adView: NativeAdView, nativeAd: NativeAd, adUnitId: String) {
        adView.findViewById<View>(R.id.ad_close)?.setOnClickListener {
            Log.d(TAG, "Monetization :- Ad close clicked for unit: $adUnitId")
            adView.visibility = View.GONE
            adView.removeAllViews()
            adView.destroy()
            when {
                retiredAds.isRetired(nativeAd) -> retiredAds.release(nativeAd)
                synchronized(cacheLock) { adsCache[adUnitId]?.ad === nativeAd } -> removeFromCache(adUnitId)
            }
        }
    }

    private fun setupVideoController(nativeAd: NativeAd) {
        nativeAd.mediaContent.takeIf { it.hasVideoContent }?.videoController?.videoLifecycleCallbacks =
            object : VideoController.VideoLifecycleCallbacks {
                override fun onVideoEnd() {
                    Log.d(TAG, "Monetization :- Video ad ended")
                }
            }
    }

    companion object {
        private const val TAG = "NativeAdLoader"
        private const val AD_TYPE = "Native"
        private const val POLL_INTERVAL_MS = 300L
        private const val DEFAULT_WAIT_TIMEOUT_MS = 20_000L
        private const val DEFAULT_STROKE_COLOR = 0xFF888888.toInt()

        /** "Ad" badge ids, in lookup order: `ad_label`, then the ids the bundled templates use. */
        private val AD_BADGE_IDS = listOf(R.id.ad_label, R.id.adText, R.id.tvAd, R.id.textView17)

        const val LOAD_TIMEOUT_MS = 10_000L
        const val DEFAULT_REFRESH_INTERVAL_MS = 0L
        private const val LIVE_CHECK_INTERVAL_MS = 3_000L
    }
}
