package com.binarywolf.ads.domain.ads.native_ad

import android.app.Application
import android.widget.FrameLayout
import com.binarywolf.ads.domain.remote_config.model.NativeAdColors
import org.junit.Assert.assertEquals
import org.junit.Test

/** Remote Config `corner_radius_dp` is in dp; it used to be applied as pixels. */
class NativeAdBuilderTest {
    private fun builder() = NativeAdBuilder.Builder(0, FrameLayout(Application()), null)

    @Test
    fun remoteConfigRadiusIsConvertedFromDp() {
        val styled = builder().build().withDefaultColors(NativeAdColors(cornerRadiusDp = 12), density = 3f)
        assertEquals(36, styled.adBgRadius)
        assertEquals(NativeAdColors().backgroundColor, styled.adBgColor)
    }

    @Test
    fun valuesSetByTheAppWin() {
        val styled = builder().setAdBgColor("#000000").setAdBgRadius(5).build()
            .withDefaultColors(NativeAdColors(cornerRadiusDp = 12), density = 3f)
        assertEquals(5, styled.adBgRadius)
        assertEquals("#000000", styled.adBgColor)
    }
}
