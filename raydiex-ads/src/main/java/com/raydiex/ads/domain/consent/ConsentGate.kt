package com.raydiex.ads.domain.consent

import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Locale

/**
 * Holds ad requests back until consent allows them. The gate closes once the app calls
 * `AdMobManager.requireConsent()` or starts the consent flow through [AdsConsentManager] in this
 * process; apps that do neither are not affected.
 */
internal object ConsentGate {
    @Volatile var consentFlowStarted: Boolean = false

    @Volatile var canRequestAds: () -> Boolean = { true }

    /** Closes the gate before the consent flow starts, so nothing is requested ahead of it. */
    fun holdUntil(canRequestAds: () -> Boolean) {
        this.canRequestAds = canRequestAds
        consentFlowStarted = true
    }

    fun allowsAdRequests(): Boolean = !consentFlowStarted || canRequestAds()
}

/** Lower-case, zero-padded MD5 hex of [s]: the format UMP uses for hashed test device ids. */
internal fun md5Hex(s: String): String = try {
    MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
        .joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xFF) }
} catch (e: NoSuchAlgorithmException) {
    ""
}
