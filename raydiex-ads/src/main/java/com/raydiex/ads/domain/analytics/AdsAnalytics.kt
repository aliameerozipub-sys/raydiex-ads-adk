package com.raydiex.ads.domain.analytics

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.raydiex.ads.domain.annotations.ValidateAdUnitId
import com.raydiex.ads.domain.utils.AnalyticsManager
import com.google.android.libraries.ads.mobile.sdk.common.AdValue

object AdsAnalytics {
    /**
     * Logs the Firebase event "ad_revenue_sdk" (value, currency, ad_format, ad_unit_name, precision).
     * The name is kept for API compatibility; nothing is sent to AppsFlyer. Never throws: it runs in the
     * background after an ad was paid, where an exception would end the app.
     */
    fun logAppsFlyerRevenue(@ValidateAdUnitId adId: String, adType: String, adValue: AdValue, context: Context) {
        try {
            val event = revenueEvent(adId, adType, adValue)
            val bundle = Bundle().apply {
                putDouble("value", event.value)
                putString("currency", event.currency)
                putString("ad_format", event.adFormat)
                putString("ad_unit_name", event.adUnit)
                putString("precision", event.precision)
            }
            AnalyticsManager.getInstance(context).sendEvent("ad_revenue_sdk", bundle)
        } catch (e: Exception) {
            Log.e("AdsAnalytics", "Monetization :- Failed to log ad revenue ($adType)", e)
        }
    }
}

internal data class RevenueEvent(
    val value: Double,
    val currency: String,
    val adFormat: String,
    val adUnit: String,
    val precision: String,
)

/** Revenue in the currency Google reports for the ad; USD only when none is given. */
internal fun revenueEvent(adId: String, adType: String, adValue: AdValue): RevenueEvent = RevenueEvent(
    value = adValue.valueMicros / 1_000_000.0,
    currency = adValue.currencyCode.takeIf { it.isNotBlank() } ?: "USD",
    adFormat = adType,
    adUnit = adId,
    precision = adValue.precisionType.name,
)
