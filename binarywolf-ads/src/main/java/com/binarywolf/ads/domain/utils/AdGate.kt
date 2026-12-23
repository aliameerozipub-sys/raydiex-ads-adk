package com.binarywolf.ads.domain.utils

/**
 * Process-wide switches that turn ads off. [premium] is the app's own flag for paying users.
 * [remoteAdsEnabled] mirrors the active Remote Config block's `ads_enabled` and follows every new
 * config, so ads come back when Remote Config enables them again, without touching [premium].
 */
internal object AdGate {
    @Volatile var premium: Boolean = false

    @Volatile var remoteAdsEnabled: Boolean = true

    /** True when ads are skipped as for a Premium user. */
    val adsOff: Boolean
        get() = premium || !remoteAdsEnabled
}
