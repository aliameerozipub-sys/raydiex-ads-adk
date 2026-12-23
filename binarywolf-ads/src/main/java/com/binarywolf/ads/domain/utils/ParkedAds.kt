package com.binarywolf.ads.domain.utils

/** Full-screen ads expire about an hour after loading; parked ads are dropped a little earlier. */
internal const val PARKED_AD_MAX_AGE_MS = 3_300_000L

/**
 * Full-screen ads that finished loading after their caller gave up (timeout), kept for the next
 * call. An ad older than [maxAgeMs] is dropped and handed to [onExpired] instead of being returned.
 */
internal class ParkedAds<A : Any>(
    private val maxAgeMs: Long,
    private val clock: () -> Long,
    private val onExpired: (adUnitId: String, ad: A) -> Unit = { _, _ -> },
) {
    private class Parked<A>(val ad: A, val parkedAt: Long)

    private val ads = HashMap<String, Parked<A>>()

    @Synchronized
    fun put(adUnitId: String, ad: A) {
        ads[adUnitId] = Parked(ad, clock())
    }

    /** The parked ad of [adUnitId] without removing it, or null. */
    fun peek(adUnitId: String): A? = get(adUnitId, remove = false)

    /** The parked ad of [adUnitId], removed from the parking, or null. */
    fun take(adUnitId: String): A? = get(adUnitId, remove = true)

    @Synchronized
    fun remove(adUnitId: String) {
        ads.remove(adUnitId)
    }

    @Synchronized
    fun clear() {
        ads.clear()
    }

    private fun get(adUnitId: String, remove: Boolean): A? {
        var expired: A? = null
        val ad = synchronized(this) {
            val parked = ads[adUnitId] ?: return null
            if (clock() - parked.parkedAt > maxAgeMs) {
                ads.remove(adUnitId)
                expired = parked.ad
                null
            } else {
                if (remove) ads.remove(adUnitId)
                parked.ad
            }
        }
        expired?.let { onExpired(adUnitId, it) }
        return ad
    }
}
