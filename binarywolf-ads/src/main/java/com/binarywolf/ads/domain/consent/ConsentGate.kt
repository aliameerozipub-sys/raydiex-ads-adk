package com.binarywolf.ads.domain.consent

import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Locale

/**
 * Holds ad requests back until consent allows them. The gate closes only once the app has started
 * the consent flow through [AdsConsentManager] in this process; apps that never use it are not
 * affected.
 */
internal object ConsentGate {
    @Volatile var consentFlowStarted: Boolean = false

    @Volatile var canRequestAds: () -> Boolean = { true }

    fun allowsAdRequests(): Boolean = !consentFlowStarted || canRequestAds()
}

/** Lower-case, zero-padded MD5 hex of [s]: the format UMP uses for hashed test device ids. */
internal fun md5Hex(s: String): String = try {
    MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
        .joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xFF) }
} catch (e: NoSuchAlgorithmException) {
    ""
}
