package com.binarywolf.ads.domain.ads.type

enum class BannerType(val analyticsTag: String, val revenueType: String) {
    ADAPTIVE("banner_ad", "Banner"),
    MEDIUM_REC("banner_memrec_ad", "MemRecBanner"),
    COLLAPSABLE("banner_collapsable_ad", "CollapsableBanner"),
}
