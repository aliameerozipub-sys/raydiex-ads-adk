package com.binarywolf.ads.domain.annotations

import android.util.Log

object AdUnitIdValidator {
    private const val TAG = "AdUnitIdValidator"
    private const val REQUIRED_FORMAT_LENGTH = 38
    private const val AD_UNIT_PREFIX = "ca-app-pub-"

    /** Ad unit ids look like ca-app-pub-XXXXXXXXXXXXXXXX/NNNNNNNNNN; app ids use '~' instead. */
    private const val AD_UNIT_SEPARATOR = '/'

    @JvmStatic
    @JvmOverloads
    fun validateAdUnitId(adUnitId: String, throwOnInvalid: Boolean = false): Boolean {
        if (adUnitId.isEmpty()) {
            Log.w(TAG, "Empty Ad Unit ID provided - will be skipped")
            return false
        }
        if (!adUnitId.startsWith(AD_UNIT_PREFIX)) {
            return invalid("Invalid Ad Unit ID format. Must start with '$AD_UNIT_PREFIX'. Provided: $adUnitId", throwOnInvalid)
        }
        if (!adUnitId.contains(AD_UNIT_SEPARATOR)) {
            return invalid(
                "Invalid Ad Unit ID format. Must look like '${AD_UNIT_PREFIX}XXXXXXXXXXXXXXXX/NNNNNNNNNN' " +
                    "(an app id with '~' is not an ad unit id). Provided: $adUnitId",
                throwOnInvalid,
            )
        }
        if (adUnitId.length != REQUIRED_FORMAT_LENGTH) {
            Log.w(
                TAG,
                "Ad Unit ID has non-standard length. Expected: $REQUIRED_FORMAT_LENGTH, provided: ${adUnitId.length}. ID: $adUnitId"
            )
        }
        return true
    }

    private fun invalid(message: String, throwOnInvalid: Boolean): Boolean {
        Log.w(TAG, message)
        if (throwOnInvalid) throw IllegalArgumentException(message)
        return false
    }

    /** True for ids like ca-app-pub-XXXXXXXXXXXXXXXX/NNNNNNNNNN. */
    @JvmStatic
    fun isValidAdUnitId(adUnitId: String): Boolean =
        adUnitId.startsWith(AD_UNIT_PREFIX) && adUnitId.contains(AD_UNIT_SEPARATOR)

    @JvmStatic
    fun isTestAdUnitId(adUnitId: String): Boolean = adUnitId.contains("3940256099942544")
}
