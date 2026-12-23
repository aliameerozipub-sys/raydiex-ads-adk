package com.raydiex.ads.domain.core

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.raydiex.ads.R
import com.raydiex.ads.domain.ads.native_ad.NativeAdBuilder
import com.raydiex.ads.domain.ads.type.BannerAdSizeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentHashMap

class TestActivity : Activity()

/**
 * Google's SDK throws on every ad call until it is initialized. Calls made before and right after
 * [AdMobManager.initialize] must not crash the app, and each must be answered (offline: with false).
 * Uses Google's public test ad units.
 */
@RunWith(AndroidJUnit4::class)
class AdsBeforeInitDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val answers = ConcurrentHashMap<String, Boolean>()

    @Test
    fun adCallsAroundInitializationAreAnsweredAndDoNotThrow() {
        val activity = instrumentation.startActivitySync(
            Intent(app, TestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        lateinit var ads: AdMobManager
        instrumentation.runOnMainSync {
            ads = AdMobManager.getInstance(app).setAppOpenAdStartId("$UNIT/9257395921").setAppOpenAdResumeId("$UNIT/9257395921")
            assertFalse(MobileAds.isInitialized)
            queryAndDestroy(ads)
            loadEverything(ads, activity, "never")
        }
        assertEquals(FORMATS.associateWith { false }, answersFor("never"))

        instrumentation.runOnMainSync {
            ads.initialize("ca-app-pub-3940256099942544~3347511713")
            assertFalse(MobileAds.isInitialized)
            queryAndDestroy(ads)
            loadEverything(ads, activity, "early")
        }
        val deadline = System.currentTimeMillis() + 40_000
        while (answersFor("early").size < FORMATS.size && System.currentTimeMillis() < deadline) Thread.sleep(200)
        android.util.Log.i("AdsBeforeInit", "answers: ${answersFor("early")}")
        assertEquals(FORMATS, answersFor("early").keys)
    }

    private fun answersFor(run: String): Map<String, Boolean> =
        answers.filterKeys { it.startsWith("$run ") }.mapKeys { it.key.substringAfter(' ') }

    private fun queryAndDestroy(ads: AdMobManager) {
        assertFalse(ads.interstitialAdLoader.isAdLoaded("$UNIT/1033173712"))
        assertFalse(ads.rewardedAdLoader.isAdLoaded("$UNIT/5224354917"))
        assertFalse(ads.rewardedInterstitialAdLoader.isAdLoaded("$UNIT/5354046379"))
        ads.interstitialAdLoader.destroy()
        ads.appOpenAdLoader.showResumeAdIfAvailable { }
        ads.appOpenAdLoader.destroyAds()
    }

    private fun loadEverything(ads: AdMobManager, activity: Activity, run: String) {
        val frame = FrameLayout(activity)
        activity.setContentView(FrameLayout(activity).apply { addView(frame) })
        val nativeFrame = FrameLayout(activity)
        fun answer(format: String): (Boolean) -> Unit = { answers["$run $format"] = it }
        ads.interstitialAdLoader.loadAd("$UNIT/1033173712", answer("interstitial"))
        ads.appOpenAdLoader.loadAppOpenAd(app, answer("app-open"))
        ads.appOpenAdLoader.loadResumeAd(app, answer("resume"))
        ads.rewardedAdLoader.loadAd(activity, "$UNIT/5224354917", false, null, answer("rewarded"))
        ads.rewardedInterstitialAdLoader.loadAd(activity, "$UNIT/5354046379", false, null, answer("rewarded interstitial"))
        ads.bannerAdLoader.showCollapsableBanner(
            activity, frame, null, "$UNIT/2014213617", false, 0L, BannerAdSizeType.LARGE_ANCHORED, 60, answer("banner"),
        )
        ads.nativeAdLoader.loadAndShow(
            "$UNIT/2247696110",
            NativeAdBuilder.Builder(R.layout.admob_large_native_media, nativeFrame, null).build(),
            false, 0L, true, answer("native"),
        )
    }

    private companion object {
        const val UNIT = "ca-app-pub-3940256099942544"
        val FORMATS = setOf(
            "interstitial", "app-open", "resume", "rewarded", "rewarded interstitial", "banner", "native",
        )
    }
}
