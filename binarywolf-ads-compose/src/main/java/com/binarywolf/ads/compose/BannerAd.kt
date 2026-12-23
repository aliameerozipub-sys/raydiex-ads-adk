package com.binarywolf.ads.compose

import android.widget.FrameLayout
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
import com.binarywolf.ads.domain.ads.type.BannerAdSizeType
import com.binarywolf.ads.domain.ads.type.BannerType

/**
 * A banner for [placementKey], loaded when it enters the composition.
 *
 * - [type]: [BannerType.ADAPTIVE] (default), [BannerType.MEDIUM_REC] (300×250) or
 *   [BannerType.COLLAPSABLE] (put it at a screen edge; set [collapsibleAtTop] for the top edge).
 * - [sizeType] / [inlineMaxHeightDp]: the adaptive size, as in the View SDK.
 * - [placeholder]: shown while loading. Pass null for none.
 * - [onLoaded]: the View SDK's result — true when a banner is shown, and also for Premium or
 *   ads switched off (nothing shown); false for a disabled or blocked placement, no network,
 *   waiting for consent, timeout or no fill.
 *
 * The slot takes no space whenever no banner is shown. A loaded banner is cached for this screen
 * (Activity), so leaving and re-entering the composition reuses it. Show one banner per ad unit at
 * a time: a second slot with the same ad unit on the same screen takes the banner from the first.
 */
@Composable
fun BannerAd(
    placementKey: String,
    modifier: Modifier = Modifier,
    type: BannerType = BannerType.ADAPTIVE,
    point: String? = null,
    collapsibleAtTop: Boolean = false,
    sizeType: BannerAdSizeType = BannerAdSizeType.LARGE_ANCHORED,
    inlineMaxHeightDp: Int = 60,
    timeoutMillis: Long = 0L,
    placeholder: (@Composable () -> Unit)? = {
        AdPlaceholder(if (type == BannerType.MEDIUM_REC) 250.dp else 60.dp)
    },
    onLoaded: ((Boolean) -> Unit)? = null,
) {
    if (LocalInspectionMode.current) {
        placeholder?.invoke()
        return
    }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return
    val ads = rememberAdMobManager()
    val frame = remember(activity) { FrameLayout(activity) }
    var state by remember(frame) { mutableStateOf(AdSlotState.LOADING) }
    val currentOnLoaded by rememberUpdatedState(onLoaded)

    LaunchedEffect(frame, placementKey, point, type, collapsibleAtTop, sizeType, inlineMaxHeightDp) {
        state = AdSlotState.LOADING
        val callback: (Boolean) -> Unit = { loaded ->
            state = stateAfterCallback(frame)
            currentOnLoaded?.invoke(loaded)
        }
        val loader = ads.bannerAdLoader
        when (type) {
            BannerType.ADAPTIVE -> loader.showAdaptiveBannerForPlacement(
                activity = activity,
                shimmerFrameLayout = null,
                frameLayout = frame,
                placementKey = placementKey,
                timeoutMillis = timeoutMillis,
                point = point,
                adSizeType = sizeType,
                inlineMaxHeightDp = inlineMaxHeightDp,
                onAdLoaded = callback,
            )
            BannerType.MEDIUM_REC -> loader.showMemRecBannerForPlacement(
                activity = activity,
                frameLayout = frame,
                shimmerFrameLayout = null,
                placementKey = placementKey,
                timeoutMillis = timeoutMillis,
                point = point,
                onAdLoaded = callback,
            )
            BannerType.COLLAPSABLE -> loader.showCollapsableBannerForPlacement(
                activity = activity,
                frameLayout = frame,
                shimmerFrameLayout = null,
                placementKey = placementKey,
                isTop = collapsibleAtTop,
                timeoutMillis = timeoutMillis,
                point = point,
                adSizeType = sizeType,
                inlineMaxHeightDp = inlineMaxHeightDp,
                onAdLoaded = callback,
            )
        }
    }

    AdSlot(frame, state, modifier, placeholder)
}
