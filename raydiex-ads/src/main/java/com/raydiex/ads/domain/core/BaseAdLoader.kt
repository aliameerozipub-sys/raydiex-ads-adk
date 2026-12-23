package com.raydiex.ads.domain.core

interface BaseAdLoader {
    fun loadAd(adUnitId: String)
    fun isAdLoaded(): Boolean
}
