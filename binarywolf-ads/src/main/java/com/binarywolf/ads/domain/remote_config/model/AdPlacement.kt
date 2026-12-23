package com.binarywolf.ads.domain.remote_config.model

import java.util.Locale

data class AdPlacement(
    val enable: Boolean = false,
    val adId: String = "",
    /** Block-list of call-site tokens, trimmed and lowercased. */
    val points: Set<String> = emptySet(),
) {
    fun isUsable(): Boolean = enable && adId.startsWith("ca-app-pub-") && adId.contains("/")

    fun isUsableAt(point: String?): Boolean =
        isUsable() && (point == null || point.trim().lowercase(Locale.ROOT) !in points)
}
