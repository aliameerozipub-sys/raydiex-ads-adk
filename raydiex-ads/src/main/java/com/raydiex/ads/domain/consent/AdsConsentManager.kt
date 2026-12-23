package com.raydiex.ads.domain.consent

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.FormError
import com.google.android.ump.UserMessagingPlatform
import java.util.Locale

/**
 * Google UMP wrapper. Once the consent flow starts here, the SDK holds ad requests back until
 * [canRequestAds] is true.
 */
class AdsConsentManager(val context: Context) {
    private val TAG: String = AdsConsentManager::class.java.simpleName
    private val consentInformation: ConsentInformation = UserMessagingPlatform.getConsentInformation(context)

    init {
        val info = consentInformation
        ConsentGate.canRequestAds = { info.canRequestAds() }
    }

    /** With [isTest] the stored consent is reset on every call and the EEA geography is forced. */
    fun preLoadConsent(activity: Activity, isTest: Boolean) {
        ConsentGate.consentFlowStarted = true
        val params = ConsentRequestParameters.Builder().apply {
            if (isTest) {
                consentInformation.reset()
                val deviceId = hashedDeviceId(activity)
                Log.i(TAG, "UMP test device id: $deviceId")
                setConsentDebugSettings(
                    ConsentDebugSettings.Builder(activity)
                        .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
                        .setForceTesting(true)
                        .addTestDeviceHashedId(deviceId)
                        .build()
                )
            }
        }.build()
        consentUpdate.started()
        consentInformation.requestConsentInfoUpdate(
            activity,
            params,
            {
                Log.d(TAG, "Consent info updated successfully.")
                consentUpdate.finished()
            },
            { error ->
                Log.e(TAG, "Error updating consent info: ${error.errorCode} - ${error.message}")
                consentUpdate.finished()
            },
        )
    }

    /**
     * Shows the consent form when one is required. It can be called right after [preLoadConsent]: unless ads
     * are already allowed, it waits up to 10 seconds for that update, because UMP has no form before.
     * Callback true = no error (form shown or not required), false = UMP error. Continue either way.
     */
    fun showPreLoadGDPRConsent(activity: Activity, isTest: Boolean, onConsentFormLoaded: (Boolean) -> Unit) {
        ConsentGate.consentFlowStarted = true
        if (consentInformation.canRequestAds()) {
            showFormIfRequired(activity, onConsentFormLoaded)
        } else {
            consentUpdate.whenFinished(
                onTimeout = { giveUp -> Handler(Looper.getMainLooper()).postDelayed(giveUp, UPDATE_TIMEOUT_MS) },
            ) { showFormIfRequired(activity, onConsentFormLoaded) }
        }
    }

    private fun showFormIfRequired(activity: Activity, onConsentFormLoaded: (Boolean) -> Unit) {
        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
            if (formError != null) {
                Log.e(TAG, "Error loading consent form: ${formError.errorCode} - ${formError.message}")
                onConsentFormLoaded(false)
            } else {
                Log.d(TAG, "Consent form loaded and shown successfully.")
                onConsentFormLoaded(true)
            }
        }
    }

    @Deprecated("Use preLoadConsent and showPreLoadGDPRConsent instead for better performance.")
    fun showGDPRConsent(
        activity: Activity,
        isTest: Boolean,
        onConsentGatheringCompleteListener: (FormError?) -> Unit,
    ) {
        ConsentGate.consentFlowStarted = true
        val builder = ConsentRequestParameters.Builder().setTagForUnderAgeOfConsent(false)
        if (isTest) {
            consentInformation.reset()
            builder.setConsentDebugSettings(
                ConsentDebugSettings.Builder(activity)
                    .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
                    .addTestDeviceHashedId(hashedDeviceId(activity))
                    .build()
            )
        }
        consentInformation.requestConsentInfoUpdate(
            activity,
            builder.build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { err ->
                    Log.e(TAG, String.format("%s: %s", err?.errorCode, err?.message))
                    onConsentGatheringCompleteListener(err)
                }
            },
            { requestErr ->
                Log.w(TAG, String.format("%s: %s", requestErr.errorCode, requestErr.message))
                onConsentGatheringCompleteListener(requestErr)
            },
        )
    }

    val canRequestAds: Boolean
        get() = consentInformation.canRequestAds()

    fun reset() {
        consentInformation.reset()
    }

    /** The hashed test-device id in the format UMP prints (upper-case, zero-padded MD5). */
    private fun hashedDeviceId(activity: Activity): String {
        val androidId = Settings.Secure.getString(activity.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        return md5Hex(androidId).uppercase(Locale.ROOT)
    }

    private companion object {
        const val UPDATE_TIMEOUT_MS = 10_000L

        /** Shared, because the update and the form may be asked for through different instances. */
        val consentUpdate = ConsentUpdate()
    }
}
