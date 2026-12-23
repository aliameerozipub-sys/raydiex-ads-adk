package com.binarywolf.ads.domain.remote_config.model

data class NativeAdDesign(
    val default: NativeThemePair = NativeThemePair(),
    val overrides: Map<String, NativeThemePair> = emptyMap(),
) {
    fun colorsFor(placementKey: String, isDark: Boolean): NativeAdColors =
        (overrides[placementKey] ?: default).forTheme(isDark)
}

data class NativeThemePair(
    val light: NativeAdColors = NativeAdColors(),
    val dark: NativeAdColors = NativeAdColors(),
) {
    fun forTheme(isDark: Boolean): NativeAdColors = if (isDark) dark else light
}

/** Colours are plain strings; whoever applies them must `Color.parseColor()` them. */
data class NativeAdColors(
    val ctaButtonColor: String = "#486AEC",
    val backgroundColor: String = "#FFFFFF",
    val ctaTextColor: String = "#FFFFFF",
    val headingColor: String = "#000000",
    val descriptionColor: String = "#111111",
    val cornerRadiusDp: Int = 12,
    val adLabelBackgroundColor: String = "#486AEC",
    val adLabelStrokeColor: String = "#FFFFFF",
    val adLabelTextColor: String = "#FFFFFF",
)
