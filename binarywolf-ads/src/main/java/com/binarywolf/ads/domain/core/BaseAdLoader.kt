package com.binarywolf.ads.domain.core

interface BaseAdLoader {
    fun loadAd(adUnitId: String)
    fun isAdLoaded(): Boolean
}
