package com.raydiex.ads.domain.core

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.raydiex.ads.domain.ads.app_open.AppOpenAdLoader
import com.raydiex.ads.domain.ads.banner.BannerAdLoader
import com.raydiex.ads.domain.ads.interstitial.InterstitialAdLoader
import com.raydiex.ads.domain.ads.native_ad.NativeAdLoader
import com.raydiex.ads.domain.ads.rewarded.RewardedAdLoader
import com.raydiex.ads.domain.ads.rewarded.RewardedInterstitialAdLoader
import com.raydiex.ads.domain.annotations.AdUnitIdValidator
import com.raydiex.ads.domain.annotations.ValidateAdUnitId
import com.raydiex.ads.domain.consent.ConsentGate
import com.raydiex.ads.domain.remote_config.AdsRemoteConfig
import com.raydiex.ads.domain.remote_config.RemoteConfigDefaults
import com.raydiex.ads.domain.remote_config.RemoteConfigKeys
import com.raydiex.ads.domain.remote_config.applyToAdMobManager
import com.raydiex.ads.domain.remote_config.model.AdEnvironmentConfig
import com.raydiex.ads.domain.remote_config.model.NativeAdColors
import com.raydiex.ads.domain.utils.AdController
import com.raydiex.ads.domain.utils.AdGate
import com.raydiex.ads.domain.utils.PlacementResolver
import com.raydiex.ads.domain.utils.TimeManager
import com.raydiex.ads.domain.utils.postToMain
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The single entry point of the Raydiex Ads SDK. Owns the shared [AdController], every ad
 * loader, the Remote Config bridge and the Next-Gen MobileAds initialization.
 *
 * Obtain it with [getInstance] — the first call must run on the main thread.
 */
open class AdMobManager(private val application: Application) {

    private val adController: AdController = AdController()

    @JvmField val interstitialAdLoader: InterstitialAdLoader = InterstitialAdLoader(application, adController)

    /** App-open/resume ads restart the interstitial pacing when they are dismissed. */
    @JvmField val appOpenAdLoader: AppOpenAdLoader =
        AppOpenAdLoader(application, adController) { interstitialAdLoader.resetFrequencyCap() }

    @JvmField val bannerAdLoader: BannerAdLoader = BannerAdLoader(adController)

    @JvmField val nativeAdLoader: NativeAdLoader = NativeAdLoader(application, adController)

    @JvmField val rewardedAdLoader: RewardedAdLoader = RewardedAdLoader(application, adController)

    @JvmField val rewardedInterstitialAdLoader: RewardedInterstitialAdLoader = RewardedInterstitialAdLoader(application, adController)

    val remoteConfig: AdsRemoteConfig by lazy { AdsRemoteConfig.getInstance().also { it.attachContext(application) } }

    /** Set once Google's SDK and its adapters are initialized. Guarded by [initCalls]. */
    private var isInitialized: Boolean = false

    /** Callbacks of the [initialize] calls waiting for the running initialization. */
    private val initCalls = ArrayList<InitCall>()

    private class InitCall(val onComplete: () -> Unit, val onFailed: (Throwable) -> Unit)

    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Ads SDK background work failed", e)
        }
    )

    /**
     * Holds every ad request back from now on until UMP's `canRequestAds()` is true. Call it in
     * `Application.onCreate` when the app asks for consent with `AdsConsentManager`: without it, ads
     * requested before the consent flow starts (an early preload, the first resume ad) are not held back.
     * Run the consent flow on every app start then: until it has run in this process, no ad is requested.
     */
    fun requireConsent(): AdMobManager = apply {
        val consentInformation = UserMessagingPlatform.getConsentInformation(application)
        ConsentGate.holdUntil { consentInformation.canRequestAds() }
    }

    /**
     * Initializes the GMA Next-Gen SDK on a background thread; callbacks run on the main thread. Ads can be
     * requested right after this call: the requests wait until the SDK is ready. A call made while an
     * initialization is running joins it.
     */
    @JvmOverloads
    fun initialize(
        appId: String,
        onInitializationComplete: () -> Unit = {},
        onInitializationFailed: (Throwable) -> Unit = {},
    ): AdMobManager {
        val alreadyInitialized: Boolean
        val alreadyRunning: Boolean
        synchronized(initCalls) {
            alreadyInitialized = isInitialized
            alreadyRunning = initCalls.isNotEmpty()
            if (!alreadyInitialized) initCalls.add(InitCall(onInitializationComplete, onInitializationFailed))
        }
        if (alreadyInitialized) onInitializationComplete()
        if (alreadyInitialized || alreadyRunning) return this
        TimeManager.getInstance().start()
        initGate.started()
        ioScope.launch {
            try {
                MobileAds.initialize(application, InitializationConfig.Builder(appId).build()) {
                    Log.d(TAG, "Monetization:- Next-Gen SDK initialized")
                    val calls = takeInitCalls(initialized = true)
                    postToMain { calls.forEach { it.onComplete() } }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Next-Gen SDK initialization failed", t)
                val calls = takeInitCalls(initialized = false)
                postToMain { calls.forEach { it.onFailed(t) } }
            } finally {
                // Ads may load as soon as initialize() has returned; only the adapters may still be starting.
                initGate.finished()
            }
        }
        return this
    }

    private fun takeInitCalls(initialized: Boolean): List<InitCall> = synchronized(initCalls) {
        isInitialized = initialized
        initCalls.toList().also { initCalls.clear() }
    }

    /**
     * Like [initialize] with an app id, using the AdMob app id declared in the manifest
     * (`com.google.android.gms.ads.APPLICATION_ID`). Throws [IllegalStateException] when there is none.
     */
    fun initialize(onInitializationComplete: () -> Unit = {}): AdMobManager =
        initialize(requireAppId(manifestAppId(application)), onInitializationComplete)

    fun setAppOpenAdResumeId(@ValidateAdUnitId appOpenAdResumeId: String): AdMobManager {
        requireValidAdUnitId(appOpenAdResumeId)
        adController.appOpenAdResumeId = appOpenAdResumeId
        return this
    }

    fun setAppOpenAdStartId(@ValidateAdUnitId appOpenAdStartId: String): AdMobManager {
        requireValidAdUnitId(appOpenAdStartId)
        adController.appOpenAdStartId = appOpenAdStartId
        return this
    }

    private fun requireValidAdUnitId(adUnitId: String) {
        if (!AdUnitIdValidator.isValidAdUnitId(adUnitId)) {
            Log.w(TAG, "Monetization :- Invalid Ad Unit ID provided: $adUnitId")
            throw IllegalArgumentException("Invalid Ad Unit ID provided: $adUnitId")
        }
    }

    /** Seconds. */
    fun setInterstitialAdMaxTime(interstitialAdMaxTime: Long): AdMobManager = apply {
        adController.interstitialAdMaxTime = interstitialAdMaxTime
    }

    /** Seconds. */
    fun setInterstitialAdMinTime(interstitialAdMinTime: Long): AdMobManager = apply {
        adController.interstitialAdMinTime = interstitialAdMinTime
    }

    fun setInterstitialCounter(interstitialCounter: Int): AdMobManager = apply {
        adController.interstitialCounter = interstitialCounter
    }

    /** Milliseconds. */
    fun setNativeAdRefreshTime(nativeAdRefreshTime: Long): AdMobManager = apply {
        adController.nativeAdRefreshTime = nativeAdRefreshTime
    }

    /** Seconds. */
    fun setOpenAdResumeTime(openAdResumeTime: Long): AdMobManager = apply {
        adController.openAdResumeTime = openAdResumeTime
    }

    fun setShouldShowResumeAd(shouldShowResumeAd: Boolean): AdMobManager = apply {
        adController.shouldShowResumeAd = shouldShowResumeAd
    }

    fun setPremium(isPremium: Boolean): AdMobManager = apply { AdMobManager.isPremium = isPremium }

    fun setSplash(isSplash: Boolean): AdMobManager = apply { adController.isSplash = isSplash }

    /**
     * Initializes ads and Remote Config. The bundled/default ad configuration applies at once;
     * a fetched configuration replaces it when it arrives. [onComplete] fires exactly once:
     * true when a fetch succeeded within [fetchTimeoutMillis].
     */
    @JvmOverloads
    fun initWithRemoteConfig(
        appId: String,
        isDebug: Boolean = false,
        defaults: RemoteConfigDefaults = RemoteConfigDefaults(),
        configKey: String = RemoteConfigKeys.AD_CONFIGURATION,
        fetchTimeoutMillis: Long = DEFAULT_RC_FETCH_TIMEOUT_MS,
        onComplete: ((Boolean) -> Unit)? = null,
    ): AdMobManager {
        initialize(appId)
        remoteConfig.setAdConfigurationKey(configKey)
        remoteConfig.attachDefaults(defaults)
        remoteConfig.applyToAdMobManager(this, isDebug)

        val completed = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                Log.w(
                    TAG,
                    "Remote Config not fetched within ${fetchTimeoutMillis}ms — continuing with defaults; " +
                        "fetch stays active in background"
                )
                onComplete?.invoke(false)
            }
        }
        if (fetchTimeoutMillis > 0) handler.postDelayed(timeoutRunnable, fetchTimeoutMillis)

        remoteConfig.initialize(application, isDebug, defaults) { initSuccess ->
            if (initSuccess) {
                remoteConfig.fetchAndActivate { fetchSuccess ->
                    if (fetchSuccess) remoteConfig.applyToAdMobManager(this, isDebug)
                    if (completed.compareAndSet(false, true)) {
                        handler.removeCallbacks(timeoutRunnable)
                        Log.d(TAG, "Remote Config fetch: $fetchSuccess")
                        onComplete?.invoke(fetchSuccess)
                    } else if (fetchSuccess) {
                        Log.d(TAG, "Remote Config arrived after timeout — fresh values are now active")
                    }
                }
            } else if (completed.compareAndSet(false, true)) {
                handler.removeCallbacks(timeoutRunnable)
                Log.d(TAG, "Remote Config not available, using bundled defaults")
                onComplete?.invoke(false)
            }
        }
        return this
    }

    /**
     * Like [initWithRemoteConfig] with an app id, using the AdMob app id declared in the manifest
     * (`com.google.android.gms.ads.APPLICATION_ID`). Throws [IllegalStateException] when there is none.
     */
    fun initWithRemoteConfig(
        isDebug: Boolean = false,
        defaults: RemoteConfigDefaults = RemoteConfigDefaults(),
        onComplete: ((Boolean) -> Unit)? = null,
    ): AdMobManager = initWithRemoteConfig(
        appId = requireAppId(manifestAppId(application)),
        isDebug = isDebug,
        defaults = defaults,
        onComplete = onComplete,
    )

    /** Makes [env] the active ad configuration. Its `ads_enabled` turns all ads off or back on. */
    fun attachActiveConfig(isDebug: Boolean, env: AdEnvironmentConfig): AdMobManager = apply {
        adController.isDebug = isDebug
        adController.adsEnabled = env.adsEnabled
        adController.adConfig = env
        if (!env.adsEnabled && AdGate.remoteAdsEnabled) {
            Log.w(TAG, "Remote Config ads_enabled=false — all ads are off until a config enables them again")
        }
        AdGate.remoteAdsEnabled = env.adsEnabled
    }

    /** The active block's ad unit id for [placementKey], "" when the key is missing. */
    fun adIdFor(placementKey: String): String = adController.placementId(placementKey)

    fun isEnabled(placementKey: String): Boolean = adController.isPlacementEnabled(placementKey)

    fun isEnabled(placementKey: String, point: String?): Boolean = adController.isPlacementEnabled(placementKey, point)

    /** Every "placementKey:point" seen so far. */
    fun observedPoints(): Set<String> = PlacementResolver.observedPoints()

    fun nativeColorsFor(placementKey: String, isDark: Boolean): NativeAdColors =
        remoteConfig.nativeColors(adController.isDebug, placementKey, isDark)

    fun applyRemoteConfig(): AdMobManager = apply { remoteConfig.applyToAdMobManager(this, adController.isDebug) }

    fun getRemoteString(key: String, defaultValue: String = ""): String = remoteConfig.getString(key, defaultValue)

    fun getRemoteBoolean(key: String, defaultValue: Boolean = false): Boolean = remoteConfig.getBoolean(key, defaultValue)

    fun getRemoteLong(key: String, defaultValue: Long = 0L): Long = remoteConfig.getLong(key, defaultValue)

    fun getRemoteInt(key: String, defaultValue: Int = 0): Int = remoteConfig.getInt(key, defaultValue)

    fun getRemoteDouble(key: String, defaultValue: Double = 0.0): Double = remoteConfig.getDouble(key, defaultValue)

    @JvmOverloads
    fun getRemoteJson(key: String, defaultValue: JSONObject? = null): JSONObject? = remoteConfig.getJson(key, defaultValue)

    @JvmOverloads
    fun getRemoteJsonArray(key: String, defaultValue: JSONArray? = null): JSONArray? =
        remoteConfig.getJsonArray(key, defaultValue)

    companion object {
        private const val TAG = "AdMobManager"
        const val DEFAULT_RC_FETCH_TIMEOUT_MS: Long = 8000L

        @Volatile private var instance: AdMobManager? = null

        /** Process-wide Premium flag: when true no ads load or show. Remote Config never changes it. */
        @JvmStatic
        var isPremium: Boolean
            get() = AdGate.premium
            set(value) {
                AdGate.premium = value
            }

        /** Returns the single instance; [application] is ignored after the first call. */
        @JvmStatic
        fun getInstance(application: Application): AdMobManager =
            instance ?: synchronized(this) { instance ?: AdMobManager(application).also { instance = it } }
    }
}
