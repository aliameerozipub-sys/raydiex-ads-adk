package com.binarywolf.ads.domain.ads.interstitial

import android.app.Activity
import com.binarywolf.ads.domain.ads.listeners.OnSuccessListener
import com.binarywolf.ads.domain.model.LoadingDialogModel

interface IInterstitialAdLoader {
    fun loadAd(adUnitId: String, onSuccessListener: OnSuccessListener<Boolean>? = null)

    fun loadAdWithTimeOut(adUnitId: String, timeOut: Long, onSuccessListener: OnSuccessListener<Boolean>? = null)

    fun showAd(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean = false,
        dialogTimeout: Long = 0L,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    )

    fun showAndLoadAd(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean? = false,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        timeOut: Long = 0L,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    )

    fun showAdWithTimeAndCounter(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean = false,
        dialogTimeout: Long = 0L,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        showForcefully: Boolean = false,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
    )

    fun loadAndShowAd(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean = true,
        dialogTimeout: Long = 0L,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        timeoutMillis: Long = 0L,
        onSuccessListener: OnSuccessListener<Boolean>? = null,
        onAdLoadedListener: OnSuccessListener<Boolean>? = null,
    )

    fun isAdLoaded(adUnitId: String): Boolean

    fun destroy()

    fun destroy(adUnitId: String)
}
