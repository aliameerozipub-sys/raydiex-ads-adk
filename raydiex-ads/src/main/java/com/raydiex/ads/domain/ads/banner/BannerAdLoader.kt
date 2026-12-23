package com.raydiex.ads.domain.ads.banner

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.MainThread
import com.raydiex.ads.domain.ads.listeners.OnSuccessListener
import com.raydiex.ads.domain.ads.type.BannerAdSizeType
import com.raydiex.ads.domain.ads.type.BannerType
import com.raydiex.ads.domain.analytics.AdsAnalytics
import com.raydiex.ads.domain.annotations.AdUnitIdValidator
import com.raydiex.ads.domain.annotations.ValidateAdUnitId
import com.raydiex.ads.domain.core.initGate
import com.raydiex.ads.domain.model.CachedBannerAdModel
import com.raydiex.ads.domain.utils.ActivityDestroyedCallbacks
import com.raydiex.ads.domain.utils.AdController
import com.raydiex.ads.domain.utils.AdGate
import com.raydiex.ads.domain.utils.AnalyticsManager
import com.raydiex.ads.domain.utils.OwnerRegistry
import com.raydiex.ads.domain.utils.PlacementResolver
import com.raydiex.ads.domain.utils.Utilities
import com.raydiex.ads.domain.utils.findActivity
import com.raydiex.ads.domain.utils.onMain
import com.facebook.shimmer.ShimmerFrameLayout
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRefreshCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Adaptive, medium-rectangle and collapsible banners. Loaded AdViews are cached per ad unit (4 h)
 * and re-attached when the same screen shows the same unit again with the same size. Every AdView
 * belongs to the screen it was created for and is destroyed when that screen is destroyed.
 */
class BannerAdLoader @JvmOverloads constructor(
    private val adController: AdController = AdController(),
) : IBannerAdLoader {

    val TAG: String = "BannerAdLoader"

    private val adsCache: MutableMap<String, CachedBannerAdModel> = LinkedHashMap()

    /** Ad unit -> the AdView of its in-flight load. */
    private val activeLoadingRequests: MutableMap<String, AdView> = LinkedHashMap()
    private val cacheLock = Any()

    /** Every AdView this loader created, grouped by the screen it was created for. */
    private val screenAdViews = OwnerRegistry<Activity, AdView>()
    private val screenCallbacks = ActivityDestroyedCallbacks(::onScreenDestroyed)

    // ---------------------------------------------------------------- cache

    private fun isLoaded(adUnitId: String): Boolean =
        synchronized(cacheLock) { adsCache[adUnitId]?.let { !it.isExpired() } ?: false }

    private fun getValidCachedAd(adUnitId: String): CachedBannerAdModel? {
        val expired = synchronized(cacheLock) {
            val cached = adsCache[adUnitId] ?: return null
            if (!cached.isExpired()) return cached
            cached
        }
        Log.d(TAG, "Monetization :- Banner ad expired for $adUnitId (older than 4 hours)")
        releaseAdView(expired.adView)
        return null
    }

    private fun cacheAd(adUnitId: String, adView: AdView, adSize: AdSize, sizeType: BannerAdSizeType?) =
        synchronized(cacheLock) {
            adsCache[adUnitId] = CachedBannerAdModel(adView, adSize.width, adSize.height, sizeType)
            finishLoading(adUnitId, adView)
        }

    private fun finishLoading(adUnitId: String, adView: AdView) = synchronized(cacheLock) {
        if (activeLoadingRequests[adUnitId] === adView) activeLoadingRequests.remove(adUnitId)
    }

    private fun removeFromCache(adUnitId: String) {
        val removed = synchronized(cacheLock) {
            activeLoadingRequests.remove(adUnitId)
            adsCache.remove(adUnitId)
        }
        removed?.let { releaseAdView(it.adView) }
    }

    private fun isLoadingFor(adUnitId: String, activity: Activity): Boolean =
        synchronized(cacheLock) { activeLoadingRequests[adUnitId]?.belongsTo(activity) == true }

    private fun AdView.belongsTo(activity: Activity): Boolean = context.findActivity() === activity

    /** Destroys [adView] and forgets it everywhere. */
    private fun releaseAdView(adView: AdView) {
        synchronized(cacheLock) {
            adsCache.values.removeAll { it.adView === adView }
            activeLoadingRequests.values.removeAll { it === adView }
        }
        screenAdViews.remove(adView)
        adView.detachFromParent()
        adView.destroy()
    }

    private fun onScreenDestroyed(activity: Activity) {
        val adViews = screenAdViews.removeOwner(activity)
        if (adViews.isEmpty()) return
        synchronized(cacheLock) {
            adsCache.values.removeAll { cached -> adViews.any { it === cached.adView } }
            activeLoadingRequests.values.removeAll { loading -> adViews.any { it === loading } }
        }
        adViews.forEach {
            it.detachFromParent()
            it.destroy()
        }
        Log.d(TAG, "Monetization :- Released ${adViews.size} banner(s) of destroyed ${activity.javaClass.simpleName}")
    }

    // ---------------------------------------------------------------- views

    private fun View.detachFromParent() {
        (parent as? ViewGroup)?.removeView(this)
    }

    private fun FrameLayout.destroyAdViews(except: AdView? = null) {
        for (i in childCount - 1 downTo 0) {
            val child = getChildAt(i)
            if (child is AdView && child != except) releaseAdView(child)
        }
    }

    private fun ShimmerFrameLayout?.hide() {
        this?.stopShimmer()
        this?.visibility = View.GONE
    }

    private fun attachCachedAdView(adView: AdView, frameLayout: FrameLayout, shimmerFrameLayout: ShimmerFrameLayout?) {
        val currentParent = adView.parent as? ViewGroup
        if (currentParent != null && currentParent != frameLayout) currentParent.removeView(adView)
        if (adView.parent == null) {
            frameLayout.destroyAdViews(except = adView)
            frameLayout.addView(adView)
        }
        shimmerFrameLayout.hide()
        frameLayout.visibility = View.VISIBLE
    }

    private fun skipDisabledPlacement(
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout?,
        onAdLoaded: OnSuccessListener<Boolean>?,
    ) {
        shimmerFrameLayout.hide()
        frameLayout.visibility = View.GONE
        onAdLoaded?.onSuccess(false)
    }

    // ---------------------------------------------------------------- core load

    private fun loadBanner(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout?,
        adUnitId: String,
        adSize: AdSize,
        buildRequest: () -> BannerAdRequest,
        onAdLoaded: OnSuccessListener<Boolean>?,
        bannerType: BannerType,
        sizeType: BannerAdSizeType? = null,
        timeoutMillis: Long = 0L,
    ) {
        val tag = bannerType.analyticsTag
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- Invalid Ad Unit ID provided: $adUnitId")
            shimmerFrameLayout.hide()
            frameLayout.visibility = View.GONE
            onAdLoaded?.onSuccess(false)
            return
        }
        if (!Utilities.shouldShowAd(activity)) {
            frameLayout.visibility = View.GONE
            shimmerFrameLayout.hide()
            if (AdGate.adsOff) {
                Log.d(TAG, "Monetization :- loadAd: $tag failed to load due to premium")
                onAdLoaded?.onSuccess(true)
            } else {
                Log.d(TAG, "Monetization :- loadAd: $tag failed to load due to no internet")
                onAdLoaded?.onSuccess(false)
            }
            return
        }
        if (initGate.defer {
                loadBanner(
                    activity, frameLayout, shimmerFrameLayout, adUnitId, adSize, buildRequest, onAdLoaded, bannerType,
                    sizeType, timeoutMillis,
                )
            }
        ) {
            shimmerFrameLayout?.startShimmer()
            shimmerFrameLayout?.visibility = View.VISIBLE
            return
        }
        if (activity.isDestroyed) {
            Log.d(TAG, "Monetization :- $tag skipped, the screen is closed ($adUnitId)")
            onAdLoaded?.onSuccess(false)
            return
        }
        screenCallbacks.registerWith(activity)

        val cached = getValidCachedAd(adUnitId)
        if (cached != null && cached.adView.belongsTo(activity)) {
            if (cached.matchesSize(adSize, sizeType)) {
                Log.d(TAG, "Monetization :- Showing cached $tag for $adUnitId")
                attachCachedAdView(cached.adView, frameLayout, shimmerFrameLayout)
                onAdLoaded?.onSuccess(true)
                return
            }
            Log.d(TAG, "Monetization :- Cached $tag size mismatch for $adUnitId → reloading")
            removeFromCache(adUnitId)
        }
        // A banner cached for another screen stays on that screen; this screen loads its own.

        if (isLoadingFor(adUnitId, activity)) {
            Log.d(TAG, "Monetization :- $tag already loading for $adUnitId → waiting")
            waitForLoadToAttach(
                activity, frameLayout, shimmerFrameLayout, adUnitId, adSize, buildRequest, bannerType, sizeType,
                timeoutMillis, onAdLoaded,
            )
            return
        }

        frameLayout.destroyAdViews()
        frameLayout.visibility = View.GONE
        shimmerFrameLayout?.startShimmer()
        shimmerFrameLayout?.visibility = View.VISIBLE
        val adView = AdView(activity)
        screenAdViews.add(activity, adView)
        frameLayout.addView(adView)
        synchronized(cacheLock) { activeLoadingRequests[adUnitId] = adView }

        var isTimedOut = false
        var isCallbackSent = false
        val handler = Handler(Looper.getMainLooper())
        var timeoutRunnable: Runnable? = null
        if (timeoutMillis > 0) {
            timeoutRunnable = Runnable {
                if (!isCallbackSent) {
                    isTimedOut = true
                    isCallbackSent = true
                    shimmerFrameLayout.hide()
                    frameLayout.visibility = View.GONE
                    onAdLoaded?.onSuccess(false)
                    Log.d(TAG, "Monetization :- $tag load timeout ($timeoutMillis ms)")
                }
            }.also { handler.postDelayed(it, timeoutMillis) }
        }

        val analytics = AnalyticsManager.getInstance(activity)
        adView.loadAd(buildRequest(), object : AdLoadCallback<BannerAd> {
            override fun onAdLoaded(ad: BannerAd) = onMain {
                timeoutRunnable?.let(handler::removeCallbacks)
                if (activity.isDestroyed) {
                    // The screen closed while loading; its AdViews were already released.
                    finishLoading(adUnitId, adView)
                    if (!isCallbackSent) {
                        isCallbackSent = true
                        onAdLoaded?.onSuccess(false)
                    }
                    return@onMain
                }
                cacheAd(adUnitId, adView, adSize, sizeType)
                ad.adEventCallback = object : BannerAdEventCallback {
                    override fun onAdImpression() = analytics.sendAnalytics("ad_impression", tag)

                    override fun onAdClicked() = analytics.sendAnalytics("ad_clicked", tag)

                    override fun onAdPaid(value: AdValue) {
                        CoroutineScope(Dispatchers.IO).launch {
                            AdsAnalytics.logAppsFlyerRevenue(adUnitId, bannerType.revenueType, value, activity.application)
                        }
                    }
                }
                ad.bannerAdRefreshCallback = object : BannerAdRefreshCallback {
                    override fun onAdRefreshed() {
                        Log.d(TAG, "Monetization :- $tag refreshed for $adUnitId")
                    }

                    override fun onAdFailedToRefresh(adError: LoadAdError) {
                        Log.d(TAG, "Monetization :- $tag failed to refresh: ${adError.message}")
                    }
                }
                if (!isTimedOut && !isCallbackSent) {
                    isCallbackSent = true
                    Log.d(TAG, "Monetization :- $tag loaded successfully")
                    shimmerFrameLayout.hide()
                    frameLayout.visibility = View.VISIBLE
                    adView.layoutParams?.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    adView.requestLayout()
                    frameLayout.requestLayout()
                    onAdLoaded?.onSuccess(true)
                    analytics.sendAnalytics("ad_loaded", tag)
                } else {
                    Log.d(TAG, "Monetization :- $tag loaded after timeout – cached for next call")
                    if (!isCallbackSent) {
                        isCallbackSent = true
                        onAdLoaded?.onSuccess(false)
                    }
                }
            }

            override fun onAdFailedToLoad(adError: LoadAdError) = onMain {
                timeoutRunnable?.let(handler::removeCallbacks)
                finishLoading(adUnitId, adView)
                Log.d(TAG, "Monetization :- $tag failed: ${adError.message}")
                frameLayout.visibility = View.GONE
                shimmerFrameLayout.hide()
                analytics.sendAnalytics("ad_failed", tag)
                if (!isCallbackSent) {
                    isCallbackSent = true
                    onAdLoaded?.onSuccess(false)
                }
            }
        })
    }

    private fun waitForLoadToAttach(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout?,
        adUnitId: String,
        adSize: AdSize,
        buildRequest: () -> BannerAdRequest,
        bannerType: BannerType,
        sizeType: BannerAdSizeType?,
        timeoutMillis: Long,
        onAdLoaded: OnSuccessListener<Boolean>?,
    ) {
        val tag = bannerType.analyticsTag
        var isSettled = false
        val effectiveTimeout = if (timeoutMillis > 0) timeoutMillis else DEFAULT_WAIT_TIMEOUT_MS
        val handler = Handler(Looper.getMainLooper())

        fun loadIndependently() = loadBanner(
            activity, frameLayout, shimmerFrameLayout, adUnitId, adSize, buildRequest, onAdLoaded, bannerType,
            sizeType, timeoutMillis,
        )

        val timeoutRunnable = Runnable {
            if (!isSettled) {
                isSettled = true
                Log.d(TAG, "Monetization :- Timed out waiting for in-flight $tag load for $adUnitId → loading independently")
                loadIndependently()
            }
        }
        handler.postDelayed(timeoutRunnable, effectiveTimeout)

        val checkRunnable = object : Runnable {
            override fun run() {
                if (isSettled) return
                val cached = getValidCachedAd(adUnitId)
                if (cached != null && cached.adView.belongsTo(activity) && cached.matchesSize(adSize, sizeType)) {
                    isSettled = true
                    handler.removeCallbacks(timeoutRunnable)
                    Log.d(TAG, "Monetization :- In-flight $tag became available → showing $adUnitId")
                    attachCachedAdView(cached.adView, frameLayout, shimmerFrameLayout)
                    onAdLoaded?.onSuccess(true)
                    return
                }
                if (!isLoadingFor(adUnitId, activity)) {
                    isSettled = true
                    handler.removeCallbacks(timeoutRunnable)
                    Log.d(
                        TAG,
                        "Monetization :- In-flight $tag load ended without a result for $adUnitId → loading independently"
                    )
                    loadIndependently()
                } else {
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                }
            }
        }
        handler.postDelayed(checkRunnable, POLL_INTERVAL_MS)
    }

    // ---------------------------------------------------------------- public API

    @MainThread
    override fun showAdaptiveBanner(
        activity: Activity,
        shimmerFrameLayout: ShimmerFrameLayout?,
        frameLayout: FrameLayout,
        @ValidateAdUnitId adUnitId: String,
        timeoutMillis: Long,
        adSizeType: BannerAdSizeType,
        inlineMaxHeightDp: Int,
        onAdLoaded: OnSuccessListener<Boolean>?,
    ) {
        val adSize = Utilities.getAdSize(activity, adSizeType, inlineMaxHeightDp)
        loadBanner(
            activity, frameLayout, shimmerFrameLayout, adUnitId, adSize,
            { BannerAdRequest.Builder(adUnitId, adSize).build() },
            onAdLoaded, BannerType.ADAPTIVE, adSizeType, timeoutMillis,
        )
    }

    @MainThread
    override fun showMemRecBanner(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout?,
        @ValidateAdUnitId adUnitId: String,
        timeoutMillis: Long,
        onAdLoaded: OnSuccessListener<Boolean>?,
    ) {
        val adSize = AdSize.MEDIUM_RECTANGLE
        loadBanner(
            activity, frameLayout, shimmerFrameLayout, adUnitId, adSize,
            { BannerAdRequest.Builder(adUnitId, adSize).build() },
            onAdLoaded, BannerType.MEDIUM_REC, null, timeoutMillis,
        )
    }

    @MainThread
    override fun showCollapsableBanner(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout?,
        @ValidateAdUnitId adUnitId: String,
        isTop: Boolean,
        timeoutMillis: Long,
        adSizeType: BannerAdSizeType,
        inlineMaxHeightDp: Int,
        onAdLoaded: OnSuccessListener<Boolean>?,
    ) {
        val effectiveType = if (adSizeType == BannerAdSizeType.INLINE_ADAPTIVE) {
            Log.w(TAG, "Monetization :- Collapsible banner needs an anchored size; $adSizeType → LARGE_ANCHORED")
            BannerAdSizeType.LARGE_ANCHORED
        } else {
            adSizeType
        }
        val adSize = Utilities.getAdSize(activity, effectiveType, inlineMaxHeightDp)
        loadBanner(
            activity, frameLayout, shimmerFrameLayout, adUnitId, adSize,
            {
                BannerAdRequest.Builder(adUnitId, adSize)
                    .setGoogleExtrasBundle(Bundle().apply { putString("collapsible", if (isTop) "top" else "bottom") })
                    .build()
            },
            onAdLoaded, BannerType.COLLAPSABLE, effectiveType, timeoutMillis,
        )
    }

    @MainThread
    @JvmOverloads
    fun showAdaptiveBannerForPlacement(
        activity: Activity,
        shimmerFrameLayout: ShimmerFrameLayout? = null,
        frameLayout: FrameLayout,
        placementKey: String,
        timeoutMillis: Long = 0L,
        point: String? = null,
        adSizeType: BannerAdSizeType = BannerAdSizeType.LARGE_ANCHORED,
        inlineMaxHeightDp: Int = 60,
        onAdLoaded: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return skipDisabledPlacement(frameLayout, shimmerFrameLayout, onAdLoaded)
        showAdaptiveBanner(
            activity, shimmerFrameLayout, frameLayout, id, timeoutMillis, adSizeType, inlineMaxHeightDp, onAdLoaded,
        )
    }

    @MainThread
    @JvmOverloads
    fun showMemRecBannerForPlacement(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout? = null,
        placementKey: String,
        timeoutMillis: Long = 0L,
        point: String? = null,
        onAdLoaded: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return skipDisabledPlacement(frameLayout, shimmerFrameLayout, onAdLoaded)
        showMemRecBanner(activity, frameLayout, shimmerFrameLayout, id, timeoutMillis, onAdLoaded)
    }

    @MainThread
    @JvmOverloads
    fun showCollapsableBannerForPlacement(
        activity: Activity,
        frameLayout: FrameLayout,
        shimmerFrameLayout: ShimmerFrameLayout? = null,
        placementKey: String,
        isTop: Boolean,
        timeoutMillis: Long = 0L,
        point: String? = null,
        adSizeType: BannerAdSizeType = BannerAdSizeType.LARGE_ANCHORED,
        inlineMaxHeightDp: Int = 60,
        onAdLoaded: OnSuccessListener<Boolean>? = null,
    ) {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG)
            ?: return skipDisabledPlacement(frameLayout, shimmerFrameLayout, onAdLoaded)
        showCollapsableBanner(
            activity, frameLayout, shimmerFrameLayout, id, isTop, timeoutMillis, adSizeType, inlineMaxHeightDp,
            onAdLoaded,
        )
    }

    override fun isAdLoaded(adUnitId: String): Boolean = isLoaded(adUnitId)

    @JvmOverloads
    fun isAdLoadedForPlacement(placementKey: String, point: String? = null): Boolean {
        val id = PlacementResolver.resolve(adController, placementKey, point, TAG) ?: return false
        return isLoaded(id)
    }

    override fun destroy(adUnitId: String) {
        removeFromCache(adUnitId)
        Log.d(TAG, "Monetization :- Banner ad destroyed for adUnitId: $adUnitId")
    }

    /** Destroys the banner of [placementKey] even when the placement is disabled. */
    fun destroyForPlacement(placementKey: String) {
        val id = adController.placementId(placementKey)
        if (id.isNotEmpty()) destroy(id)
    }

    override fun destroy() {
        synchronized(cacheLock) {
            adsCache.clear()
            activeLoadingRequests.clear()
        }
        screenAdViews.clear().forEach {
            it.detachFromParent()
            it.destroy()
        }
        Log.d(TAG, "Monetization :- All banner ads destroyed and cache cleared")
    }

    private companion object {
        const val DEFAULT_WAIT_TIMEOUT_MS = 8000L
        const val POLL_INTERVAL_MS = 300L
    }
}
