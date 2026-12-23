package com.raydiex.ads.compose

import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.view.ContextThemeWrapper
import android.widget.FrameLayout
import androidx.annotation.LayoutRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.raydiex.ads.R
import com.raydiex.ads.domain.ads.native_ad.NativeAdBuilder

/** The native templates bundled with the SDK. */
enum class NativeAdTemplate(@LayoutRes val layout: Int) {
    /** Icon, headline and CTA in a compact row; no media. */
    SMALL(R.layout.admob_small_native_media),

    /** Media on top, then icon, headline, body and CTA. */
    LARGE(R.layout.admob_large_native_media),

    /** A banner-sized strip. */
    BANNER(R.layout.admob_native_banner_type),

    /** Fills the screen; for the full_screen_native placement. */
    FULL_SCREEN(R.layout.admob_native_fullscreen),
}

/**
 * The ready-styled native ad: [NativeAdTemplate.LARGE] with media, or [NativeAdTemplate.SMALL]
 * without. Colours and corner radius come from Remote Config's `native_ad_design`.
 */
@Composable
fun NativeAdCard(
    placementKey: String,
    modifier: Modifier = Modifier,
    point: String? = null,
    showMedia: Boolean = true,
    isDarkTheme: Boolean? = null,
    placeholder: (@Composable () -> Unit)? = { AdPlaceholder(if (showMedia) 300.dp else 90.dp) },
    onLoaded: ((Boolean) -> Unit)? = null,
) {
    NativeAd(
        placementKey = placementKey,
        modifier = modifier,
        layout = if (showMedia) NativeAdTemplate.LARGE.layout else NativeAdTemplate.SMALL.layout,
        point = point,
        isDarkTheme = isDarkTheme,
        placeholder = placeholder,
        onLoaded = onLoaded,
    ) {
        setShowMedia(showMedia)
        setIconEnabled(true)
        setShowBody(true)
        setShowAdvertiser(true)
    }
}

/**
 * A native ad for [placementKey] in an XML [layout] — one of [NativeAdTemplate] or your own, whose
 * root is the Next-Gen `NativeAdView` and which uses the SDK's view ids (`ad_media` is required).
 *
 * - [configure]: the [NativeAdBuilder.Builder] settings — which assets to show, and fixed colours
 *   if you do not want Remote Config's. Read once per load.
 * - [isDarkTheme]: picks the light or dark `native_ad_design` colours and the night resources of
 *   the layout. Null follows the system; pass your app theme's choice when it is selectable.
 * - [onLoaded]: true when an ad is shown; false for Premium or ads switched off, no network,
 *   waiting for consent, a disabled or blocked placement, or no fill. The slot takes no space then.
 *
 * A loaded ad is cached for up to an hour and reused when the slot is shown again. It is replaced
 * after `native_ad_refresh_time` the next time a slot for that ad unit enters the composition.
 */
@Composable
fun NativeAd(
    placementKey: String,
    modifier: Modifier = Modifier,
    @LayoutRes layout: Int = NativeAdTemplate.LARGE.layout,
    point: String? = null,
    isDarkTheme: Boolean? = null,
    startVideoMuted: Boolean = true,
    timeoutMillis: Long = 0L,
    placeholder: (@Composable () -> Unit)? = { AdPlaceholder(300.dp) },
    onLoaded: ((Boolean) -> Unit)? = null,
    configure: NativeAdBuilder.Builder.() -> Unit = { setShowMedia(true); setIconEnabled(true); setShowBody(true) },
) {
    if (LocalInspectionMode.current) {
        placeholder?.invoke()
        return
    }
    val context = LocalContext.current
    if (context.findActivity() == null) return
    val dark = isDarkTheme ?: isSystemInDarkTheme()
    val ads = rememberAdMobManager()
    // The frame's context carries the chosen night mode: the SDK reads it to pick the colours and
    // inflates the layout with it.
    val frame = remember(context, dark) { FrameLayout(context.withNightMode(dark)) }
    var state by remember(frame) { mutableStateOf(AdSlotState.LOADING) }
    val currentOnLoaded by rememberUpdatedState(onLoaded)
    val currentConfigure by rememberUpdatedState(configure)

    LaunchedEffect(frame, placementKey, point, layout, startVideoMuted) {
        state = AdSlotState.LOADING
        val builder = NativeAdBuilder.Builder(layout, frame, null).apply(currentConfigure).build()
        ads.nativeAdLoader.loadAndShowForPlacement(
            placementKey = placementKey,
            builder = builder,
            timeoutMillis = timeoutMillis,
            startVideoMuted = startVideoMuted,
            point = point,
        ) { shown ->
            state = stateAfterCallback(frame)
            currentOnLoaded?.invoke(shown)
        }
    }

    AdSlot(frame, state, modifier, placeholder)
}

/**
 * This context in the given night mode, with its own theme. A plain ContextThemeWrapper(this, 0) would put the
 * device's default light theme over the app's, so template text could be dark on dark.
 */
internal fun android.content.Context.withNightMode(dark: Boolean): android.content.Context {
    val config = Configuration(resources.configuration)
    config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
        (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
    val themed = object : ContextThemeWrapper(this, 0) {
        // The theme already is a copy of the app's here; rebase() picks its values for the new night mode.
        override fun onApplyThemeResource(theme: Resources.Theme, resid: Int, first: Boolean) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) theme.rebase()
        }
    }
    return themed.apply { applyOverrideConfiguration(config) }
}
