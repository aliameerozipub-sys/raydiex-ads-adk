package com.binarywolf.ads.domain.analytics

import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.PrecisionType
import org.junit.Assert.assertEquals
import org.junit.Test

/** Ad revenue used to be logged as USD whatever currency Google reported. */
class AdsAnalyticsTest {
    @Test
    fun usesTheCurrencyGoogleReports() {
        val event = revenueEvent("ca-app-pub-1/2", "Interstitial", AdValue(PrecisionType.PRECISE, 1_250_000L, "EUR"))
        assertEquals(1.25, event.value, 0.0)
        assertEquals("EUR", event.currency)
        assertEquals("Interstitial", event.adFormat)
        assertEquals("ca-app-pub-1/2", event.adUnit)
        assertEquals("PRECISE", event.precision)
    }

    @Test
    fun fallsBackToUsdWhenNoCurrencyIsGiven() {
        val event = revenueEvent("ca-app-pub-1/2", "Banner", AdValue(PrecisionType.ESTIMATED, 500L, ""))
        assertEquals("USD", event.currency)
        assertEquals(0.0005, event.value, 1e-12)
    }
}
