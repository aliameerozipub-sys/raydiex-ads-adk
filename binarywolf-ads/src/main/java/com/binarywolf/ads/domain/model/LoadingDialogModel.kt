package com.binarywolf.ads.domain.model

import androidx.annotation.FontRes
import com.binarywolf.ads.R

data class LoadingDialogModel @JvmOverloads constructor(
    val text: String = "Loading Ad...",
    val textColor: Int? = -1,
    val textSizeSp: Float? = 20f,
    @param:FontRes val textFontRes: Int? = null,
    val lottieRes: Int? = R.raw.circle_loading_animation,
    val lottieUrl: String? = null,
    val lottieWidthDp: Int? = 120,
    val lottieHeightDp: Int? = 120,
    val backgroundDimAmount: Float = 0.5f,
    val cancelable: Boolean = false,
)
