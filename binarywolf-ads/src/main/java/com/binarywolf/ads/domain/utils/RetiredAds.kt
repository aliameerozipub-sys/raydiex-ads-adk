package com.binarywolf.ads.domain.utils

import java.util.IdentityHashMap

/**
 * Ads that were replaced in a cache while they may still be on screen. An ad that was never shown
 * is destroyed at once; a shown ad is destroyed by [release] once it has left the screen (its
 * container shows another ad, or its screen is destroyed), so the user never sees a dead ad.
 */
internal class RetiredAds<A : Any>(private val destroy: (A) -> Unit) {
    /** Retired ad -> its ad unit. */
    private val retired = IdentityHashMap<A, String>()

    fun retire(ad: A, adUnitId: String, wasShown: Boolean) {
        if (!wasShown) {
            destroy(ad)
            return
        }
        synchronized(this) { retired[ad] = adUnitId }
    }

    @Synchronized
    fun isRetired(ad: A): Boolean = retired.containsKey(ad)

    /** Destroys [ad] if it is retired. An ad that is still the current one is left alone. */
    fun release(ad: A) {
        val wasRetired = synchronized(this) { retired.remove(ad) != null }
        if (wasRetired) destroy(ad)
    }

    /** Destroys every retired ad of [adUnitId]. */
    fun releaseUnit(adUnitId: String) {
        val ads = synchronized(this) {
            retired.entries.filter { it.value == adUnitId }.map { it.key }.onEach { retired.remove(it) }
        }
        ads.forEach(destroy)
    }

    fun releaseAll() {
        val ads = synchronized(this) { retired.keys.toList().also { retired.clear() } }
        ads.forEach(destroy)
    }
}
