package com.raydiex.ads.domain.ads.rewarded

import android.app.Activity
import com.raydiex.ads.domain.ads.listeners.OnSuccessListener
import com.raydiex.ads.domain.model.LoadingDialogModel

/** Every show callback means "reward earned" (true) or "no reward" (false). */
interface IRewardedAdLoader {
    fun showAd(activity: Activity, onRewardEarned: OnSuccessListener<Boolean>? = null)

    fun loadAndShowAd(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean = true,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        timeoutMillis: Long = 0L,
        onRewardEarned: OnSuccessListener<Boolean>? = null,
    )

    fun isAdLoaded(): Boolean

    fun loadAd(
        activity: Activity,
        adUnitId: String,
        showDialog: Boolean = false,
        dialogModel: LoadingDialogModel? = LoadingDialogModel(),
        onLoaded: OnSuccessListener<Boolean>? = null,
    )
}
