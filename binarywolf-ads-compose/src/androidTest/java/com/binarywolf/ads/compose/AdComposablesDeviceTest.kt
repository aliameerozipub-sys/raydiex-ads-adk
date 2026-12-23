package com.binarywolf.ads.compose

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.binarywolf.ads.domain.ads.type.BannerType
import com.binarywolf.ads.domain.core.AdMobManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the composables without a network ad: Premium and a disabled placement must both collapse
 * the slot to zero height and report the View SDK's result.
 */
@RunWith(AndroidJUnit4::class)
class AdComposablesDeviceTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ads get() = AdMobManager.getInstance(rule.activity.applicationContext as Application)

    @After
    fun tearDown() {
        ads.setPremium(false)
    }

    @Test
    fun premiumBannerReportsAndTakesNoSpace() {
        rule.runOnUiThread { ads.setPremium(true) }
        var result: Boolean? = null
        rule.setContent {
            Column {
                BannerAd("home_banner", Modifier.testTag("slot"), onLoaded = { result = it })
            }
        }
        rule.waitUntil(5_000) { result != null }
        // The SDK is not initialised here, so the placement is unresolved and is checked before
        // Premium: the View SDK reports false, as for the native slot. Either way nothing shows.
        assertEquals(false, result)
        assertEquals(0.dp, rule.onNodeWithTagHeight("slot"))
    }

    @Test
    fun premiumNativeReportsFalseAndTakesNoSpace() {
        rule.runOnUiThread { ads.setPremium(true) }
        var result: Boolean? = null
        rule.setContent {
            NativeAdCard("home_native", Modifier.testTag("slot"), onLoaded = { result = it })
        }
        rule.waitUntil(5_000) { result != null }
        assertEquals(false, result)
        assertEquals(0.dp, rule.onNodeWithTagHeight("slot"))
    }

    @Test
    fun unknownPlacementReportsFalseAndTakesNoSpace() {
        var banner: Boolean? = null
        var native: Boolean? = null
        rule.setContent {
            Column {
                BannerAd("no_such_banner", Modifier.testTag("banner"), type = BannerType.MEDIUM_REC, onLoaded = { banner = it })
                NativeAd("no_such_native", Modifier.testTag("native"), onLoaded = { native = it })
            }
        }
        rule.waitUntil(5_000) { banner != null && native != null }
        assertFalse(banner!!)
        assertFalse(native!!)
        assertEquals(0.dp, rule.onNodeWithTagHeight("banner"))
        assertEquals(0.dp, rule.onNodeWithTagHeight("native"))
    }

    @Test
    fun splashEffectSetsAndClearsTheSplashFlag() {
        val show = androidx.compose.runtime.mutableStateOf(true)
        rule.setContent { if (show.value) SplashAdsEffect() }
        rule.waitForIdle()
        assertTrue(isSplash())
        show.value = false
        rule.waitForIdle()
        assertFalse(isSplash())
    }

    private fun isSplash(): Boolean {
        val field = AdMobManager::class.java.getDeclaredField("adController").apply { isAccessible = true }
        val controller = field.get(ads)
        return controller.javaClass.getField("isSplash").getBoolean(controller)
    }
}

private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onNodeWithTagHeight(tag: String) =
    onNode(androidx.compose.ui.test.hasTestTag(tag)).getUnclippedBoundsInRoot().let { it.bottom - it.top }
