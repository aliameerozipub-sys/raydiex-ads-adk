package com.binarywolf.ads.domain.model

import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** Google's native ads expire an hour after loading; the cache used to keep them for four. */
class CachedNativeAdModelTest {
    private val ad = Proxy.newProxyInstance(NativeAd::class.java.classLoader, arrayOf(NativeAd::class.java)) { _, method, _ ->
        when (method.name) {
            "hashCode" -> 0
            "toString" -> "FakeNativeAd"
            "equals" -> false
            else -> null
        }
    } as NativeAd

    private val minute = 60_000L

    @Test
    fun expiresAfterOneHour() {
        val now = System.currentTimeMillis()
        assertFalse(CachedNativeAdModel(ad, loadedTime = now - 59 * minute).isExpired())
        assertTrue(CachedNativeAdModel(ad, loadedTime = now - 61 * minute).isExpired())
    }

    @Test
    fun refreshClockStartsOnFirstShow() {
        val now = System.currentTimeMillis()
        assertFalse(CachedNativeAdModel(ad, firstShownTime = 0L).needsRefresh(15_000L))
        assertTrue(CachedNativeAdModel(ad, firstShownTime = now - 20_000L).needsRefresh(15_000L))
        assertFalse(CachedNativeAdModel(ad, firstShownTime = now - 20_000L).needsRefresh(0L))
    }
}
