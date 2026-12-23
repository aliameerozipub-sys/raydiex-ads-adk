package com.binarywolf.ads.compose

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.binarywolf.ads.domain.core.AdMobManager
import com.binarywolf.ads.domain.navigation.NavigationFlowManager

/** The app's [AdMobManager]. */
@Composable
fun rememberAdMobManager(): AdMobManager {
    val application = LocalContext.current.applicationContext as Application
    return remember(application) { AdMobManager.getInstance(application) }
}

/** The app's [NavigationFlowManager]. */
@Composable
fun rememberNavigationFlowManager(): NavigationFlowManager {
    val context = LocalContext.current.applicationContext
    return remember(context) { NavigationFlowManager.getInstance(context) }
}

/**
 * The Activity hosting this composition, or null (for example in a preview). Pass it to the
 * interstitial, rewarded and app-open loaders.
 */
@Composable
fun currentActivity(): Activity? {
    val context = LocalContext.current
    return remember(context) { context.findActivity() }
}

/**
 * Marks the splash as on screen while this is in the composition, so no resume ad covers it, and
 * clears the mark when it leaves.
 */
@Composable
fun SplashAdsEffect() {
    val ads = rememberAdMobManager()
    DisposableEffect(ads) {
        ads.setSplash(true)
        onDispose { ads.setSplash(false) }
    }
}

/**
 * Turns resume ads off while this is in the composition and [paused] is true, for example around a
 * camera, share sheet or payment flow that sends the user out of the app for a moment.
 */
@Composable
fun PauseResumeAdsEffect(paused: Boolean = true) {
    val ads = rememberAdMobManager()
    DisposableEffect(ads, paused) {
        if (paused) ads.setShouldShowResumeAd(false)
        onDispose { if (paused) ads.setShouldShowResumeAd(true) }
    }
}

internal fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current != null) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
