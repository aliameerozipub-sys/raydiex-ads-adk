package com.binarywolf.ads.compose

import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** What an ad slot shows. */
internal enum class AdSlotState { LOADING, SHOWN, HIDDEN }

/** Whether the loader left an ad in [frame] after its callback. */
internal fun stateAfterCallback(frame: FrameLayout): AdSlotState =
    if (frame.visibility == View.VISIBLE && frame.childCount > 0) AdSlotState.SHOWN else AdSlotState.HIDDEN

/**
 * Hosts [frame] (the container the View SDK fills) and the placeholder. A hidden slot takes no
 * space. Leaving the composition removes the ad view from the frame; the loader keeps the ad
 * itself cached for the next time the slot is shown on this screen.
 */
@Composable
internal fun AdSlot(
    frame: FrameLayout,
    state: AdSlotState,
    modifier: Modifier,
    placeholder: (@Composable () -> Unit)?,
) {
    DisposableEffect(frame) {
        onDispose { frame.removeAllViews() }
    }
    Box(modifier.fillMaxWidth()) {
        AndroidView(
            factory = { frame },
            modifier = if (state == AdSlotState.SHOWN) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().height(0.dp),
        )
        if (state == AdSlotState.LOADING) placeholder?.invoke()
    }
}

/** The default placeholder: a faint block of [height] that keeps the layout from jumping. */
@Composable
fun AdPlaceholder(height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(Color.Gray.copy(alpha = 0.12f)),
    )
}
