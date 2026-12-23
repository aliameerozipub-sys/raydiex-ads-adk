package com.binarywolf.ads.domain.ads.app_open

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.binarywolf.ads.domain.ads.listeners.OnSuccessListener
import com.binarywolf.ads.domain.utils.AdController
import com.binarywolf.ads.domain.utils.AdGate
import com.google.android.libraries.ads.mobile.sdk.common.AdActivity

/**
 * Owns the splash/start app-open ad ([StartAdManager], placement "app_open") and the
 * automatic resume ad ([ResumeAdManager], placement "app_open_resume").
 * Must be created on the main thread (it observes [ProcessLifecycleOwner]).
 */
class AppOpenAdLoader(
    private val application: Application,
    private val adController: AdController,
    private val onFullScreenAdShown: () -> Unit = {},
) : BaseObserver(application), DefaultLifecycleObserver, IAppOpenAdLoader {

    private val resumeAdManager = ResumeAdManager(application, adController, onFullScreenAdShown)
    private val startAdManager = StartAdManager(application, adController, onFullScreenAdShown)

    /** True while a start/resume ad is on screen. */
    @JvmField var isShowingAd: Boolean = false

    /** [SystemClock.elapsedRealtime] at the last process pause; 0 when none is pending. */
    private var startTime: Long = 0L

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    private fun isPremium(): Boolean = AdGate.adsOff

    override fun onResume(owner: LifecycleOwner) {
        super.onResume(owner)
        handleAppResume()
    }

    override fun onPause(owner: LifecycleOwner) {
        super.onPause(owner)
        handleAppPause()
    }

    override fun loadResumeAd(context: Context, onSuccessListener: OnSuccessListener<Boolean>?) {
        resumeAdManager.loadAd(context, onSuccessListener)
    }

    override fun loadAppOpenAd(context: Context, onSuccessListener: OnSuccessListener<Boolean>?) {
        startAdManager.loadAd(context, onSuccessListener)
    }

    override fun showResumeAdIfAvailable(onShowAdCompleteListener: OnSuccessListener<Boolean>) {
        if (isShowingAd) {
            log("SHOW SKIPPED: another app-open/resume ad is already on screen (isShowingAd=true).")
            onShowAdCompleteListener.onSuccess(false)
            return
        }
        log("requesting show on activity=${currentActivity?.javaClass?.simpleName}")
        resumeAdManager.showAd(currentActivity, onShowAdCompleteListener) { showing -> isShowingAd = showing }
    }

    override fun showAppOpenAdIfAvailable(onShowAdCompleteListener: OnSuccessListener<Boolean>) {
        if (isShowingAd) {
            onShowAdCompleteListener.onSuccess(false)
        } else {
            startAdManager.showAd(currentActivity, onShowAdCompleteListener) { showing -> isShowingAd = showing }
        }
    }

    override fun destroyAds() {
        resumeAdManager.destroy()
        startAdManager.destroy()
        isShowingAd = false
        startTime = 0L
        Log.d(TAG, "Monetization :- OpenAd - destroyAds.")
    }

    override fun isStartAdAvailable(): Boolean = startAdManager.isAdAvailable()

    private fun handleAppResume() {
        log("===== onResume (app foregrounded) =====")
        val activity = currentActivity
        when {
            isPremium() -> log("SKIPPED: premium user or ads disabled by Remote Config.")
            !adController.shouldShowResumeAd -> log("SKIPPED: blocked via setShouldShowResumeAd(false).")
            activity == null -> log("SKIPPED: no current activity (nothing started yet).")
            !shouldShowResumeAd(activity) -> if (adController.isSplash) {
                log(
                    "SKIPPED: isSplash=true. Clear it in the splash activity's onDestroy via setSplash(false), " +
                        "or resume ads never fire."
                )
            } else {
                log(
                    "SKIPPED: foreground activity is the ad's own AdActivity (returning from a full-screen ad, " +
                        "not a real background)."
                )
            }
            else -> handleResumeAdLogic(activity)
        }
    }

    private fun shouldShowResumeAd(activity: Activity): Boolean =
        activity::class.java.simpleName != AdActivity::class.java.simpleName && !adController.isSplash

    private fun handleResumeAdLogic(activity: Activity) {
        val currentTime = SystemClock.elapsedRealtime()
        if (startTime <= 0L) {
            log("no pause timestamp recorded (startTime=0) — nothing to evaluate this resume.")
            return
        }
        val timeDiff = (currentTime - startTime) / 1000
        val remoteTimer = adController.openAdResumeTime
        logResumeTiming(startTime, currentTime, timeDiff, remoteTimer)
        if (timeDiff >= remoteTimer) {
            log("THRESHOLD MET (${timeDiff}s >= ${remoteTimer}s) — will try to show.")
            if (isShowingAd) {
                log("aborting: an app-open/resume ad is already showing.")
                startTime = 0L
                return
            }
            showResumeAdIfAvailable { shown ->
                startTime = 0L
                if (shown) {
                    log("SHOWN. Next preload will be requested on the next onPause.")
                } else {
                    log("NOT SHOWN (no ad in buffer) — requesting one for the next resume.")
                    loadResumeAd(activity, null)
                }
            }
        } else {
            log("BELOW THRESHOLD (${timeDiff}s < ${remoteTimer}s) — no ad this resume.")
            startTime = 0L
            if (!resumeAdManager.isAdAvailable()) {
                log("buffer empty — preloading for the next background.")
                loadResumeAd(activity, null)
            } else {
                log("ad already in buffer, ready for the next background.")
            }
        }
    }

    private fun handleAppPause() {
        startTime = SystemClock.elapsedRealtime()
        log(
            "===== onPause (app backgrounded) ===== pause clock started; threshold to beat on return = " +
                "${adController.openAdResumeTime}s"
        )
        when {
            isPremium() -> log("not preloading: premium user or ads disabled by Remote Config.")
            !adController.shouldShowResumeAd -> log("not preloading: blocked via setShouldShowResumeAd(false).")
            resumeAdManager.isAdAvailable() -> log("not preloading: an ad is already in the buffer.")
            else -> {
                log("preloading now so an ad is ready on return.")
                loadResumeAd(application, null)
            }
        }
    }

    private fun logResumeTiming(startTime: Long, currentTime: Long, diff: Long, remoteTimer: Long) {
        log(
            "TIMING backgrounded=${diff}s | required=${remoteTimer}s (openAdResumeTime, from Remote Config) | " +
                "pausedAtMs=$startTime resumedAtMs=$currentTime | adInBuffer=${resumeAdManager.isAdAvailable()}"
        )
    }

    private fun log(message: String) = Log.d(TAG, "Monetization :- OpenAd Resume - $message")

    companion object {
        private const val TAG = "AppOpenAdLoader"
    }
}
