package com.binarywolf.ads.domain.ads.native_ad

import android.widget.FrameLayout
import com.binarywolf.ads.domain.remote_config.model.NativeAdColors
import com.facebook.shimmer.ShimmerFrameLayout
import kotlin.math.roundToInt

/**
 * Immutable rendering options for a native ad, created through [NativeAdBuilder.Builder].
 * Radii and stroke widths set here are raw pixels. Colours are `Color.parseColor` strings; any
 * colour left null is filled from the Remote Config `native_ad_design` palette for placement calls.
 */
class NativeAdBuilder private constructor(
    /** 0 means the SDK default layout `R.layout.admob_small_native_media`. */
    val layout: Int,
    val frameLayout: FrameLayout?,
    val shimmerFrameLayout: ShimmerFrameLayout?,
    val iconEnabled: Boolean,
    val showMedia: Boolean,
    val showRating: Boolean,
    val showPrice: Boolean,
    val showStore: Boolean,
    val showAdvertiser: Boolean,
    val showHeadline: Boolean,
    val showBody: Boolean,
    val showCallToAction: Boolean,
    /** Stored for API compatibility; the Next-Gen SDK draws AdChoices itself. */
    val showAdChoices: Boolean,
    val adBgColor: String?,
    val adBgRadius: Int = 0,
    val ctaBgColor: String?,
    val ctaTextColor: String?,
    val ctaRadius: Int = 64,
    val adTitleColor: String?,
    val adBodyColor: String?,
    val showBgStroke: Boolean = true,
    val strokeColor: String? = null,
    val strokeWidth: Int = 1,
    val adLabelBgColor: String? = null,
    val adLabelStrokeColor: String? = null,
    val adLabelTextColor: String? = null,
    val adLabelRadius: Int = 24,
) {

    /**
     * Returns a copy where every null colour is filled from [c]. Values set by the caller win.
     * The Remote Config corner radius is in dp and is converted with [density].
     */
    internal fun withDefaultColors(c: NativeAdColors, density: Float = 1f): NativeAdBuilder = NativeAdBuilder(
        layout = layout,
        frameLayout = frameLayout,
        shimmerFrameLayout = shimmerFrameLayout,
        iconEnabled = iconEnabled,
        showMedia = showMedia,
        showRating = showRating,
        showPrice = showPrice,
        showStore = showStore,
        showAdvertiser = showAdvertiser,
        showHeadline = showHeadline,
        showBody = showBody,
        showCallToAction = showCallToAction,
        showAdChoices = showAdChoices,
        adBgColor = adBgColor ?: c.backgroundColor,
        adBgRadius = if (adBgColor == null && adBgRadius == 0) (c.cornerRadiusDp * density).roundToInt() else adBgRadius,
        ctaBgColor = ctaBgColor ?: c.ctaButtonColor,
        ctaTextColor = ctaTextColor ?: c.ctaTextColor,
        ctaRadius = ctaRadius,
        adTitleColor = adTitleColor ?: c.headingColor,
        adBodyColor = adBodyColor ?: c.descriptionColor,
        showBgStroke = showBgStroke,
        strokeColor = strokeColor,
        strokeWidth = strokeWidth,
        adLabelBgColor = adLabelBgColor ?: c.adLabelBackgroundColor,
        adLabelStrokeColor = adLabelStrokeColor ?: c.adLabelStrokeColor,
        adLabelTextColor = adLabelTextColor ?: c.adLabelTextColor,
        adLabelRadius = adLabelRadius,
    )

    class Builder(
        private var layout: Int,
        private var frameLayout: FrameLayout,
        private var shimmerFrameLayout: ShimmerFrameLayout?,
    ) {
        private var iconEnabled = false
        private var showMedia = false
        private var showRating = false
        private var showPrice = false
        private var showStore = false
        private var showAdvertiser = false
        private var showHeadline = true
        private var showBody = false
        private var showCallToAction = true
        private var showAdChoices = false
        private var adBgColor: String? = null
        private var adBgRadius = 0
        private var ctaBgColor: String? = null
        private var ctaTextColor: String? = null
        private var ctaRadius = 64
        private var adTitleColor: String? = null
        private var adBodyColor: String? = null
        private var showBgStroke = true
        private var strokeColor: String? = null
        private var strokeWidth = 1
        private var adLabelBgColor: String? = null
        private var adLabelStrokeColor: String? = null
        private var adLabelTextColor: String? = null
        private var adLabelRadius = 24

        fun setLayout(layout: Int) = apply { this.layout = layout }
        fun setFrameLayout(frameLayout: FrameLayout) = apply { this.frameLayout = frameLayout }
        fun setShimmerFrameLayout(shimmerFrameLayout: ShimmerFrameLayout?) =
            apply { this.shimmerFrameLayout = shimmerFrameLayout }
        fun setIconEnabled(iconEnabled: Boolean) = apply { this.iconEnabled = iconEnabled }
        fun setShowMedia(showMedia: Boolean) = apply { this.showMedia = showMedia }
        fun setShowRating(showRating: Boolean) = apply { this.showRating = showRating }
        fun setShowPrice(showPrice: Boolean) = apply { this.showPrice = showPrice }
        fun setShowStore(showStore: Boolean) = apply { this.showStore = showStore }
        fun setShowAdvertiser(showAdvertiser: Boolean) = apply { this.showAdvertiser = showAdvertiser }
        fun setShowHeadline(showHeadline: Boolean) = apply { this.showHeadline = showHeadline }
        fun setShowBody(showBody: Boolean) = apply { this.showBody = showBody }
        fun setShowCallToAction(showCallToAction: Boolean) = apply { this.showCallToAction = showCallToAction }
        fun setShowAdChoices(showAdChoices: Boolean) = apply { this.showAdChoices = showAdChoices }
        fun setAdBgColor(adBgColor: String?) = apply { this.adBgColor = adBgColor }
        fun setCtaBgColor(ctaBgColor: String?) = apply { this.ctaBgColor = ctaBgColor }
        fun setCtaTextColor(ctaTextColor: String?) = apply { this.ctaTextColor = ctaTextColor }
        fun setCtaRadius(ctaRadius: Int) = apply { this.ctaRadius = ctaRadius }
        fun setAdTitleColor(adTitleColor: String?) = apply { this.adTitleColor = adTitleColor }
        fun setAdBodyColor(adBodyColor: String?) = apply { this.adBodyColor = adBodyColor }
        fun setShowBgStroke(showBgStroke: Boolean) = apply { this.showBgStroke = showBgStroke }
        fun setStrokeColor(strokeColor: String?) = apply { this.strokeColor = strokeColor }
        fun setStrokeWidth(strokeWidth: Int) = apply { this.strokeWidth = strokeWidth }
        fun setAdBgRadius(adBgRadius: Int) = apply { this.adBgRadius = adBgRadius }
        fun setAdLabelBgColor(adLabelBgColor: String?) = apply { this.adLabelBgColor = adLabelBgColor }
        fun setAdLabelStrokeColor(adLabelStrokeColor: String?) = apply { this.adLabelStrokeColor = adLabelStrokeColor }
        fun setAdLabelTextColor(adLabelTextColor: String?) = apply { this.adLabelTextColor = adLabelTextColor }
        fun setAdLabelRadius(adLabelRadius: Int) = apply { this.adLabelRadius = adLabelRadius }

        fun build(): NativeAdBuilder = NativeAdBuilder(
            layout = layout,
            frameLayout = frameLayout,
            shimmerFrameLayout = shimmerFrameLayout,
            iconEnabled = iconEnabled,
            showMedia = showMedia,
            showRating = showRating,
            showPrice = showPrice,
            showStore = showStore,
            showAdvertiser = showAdvertiser,
            showHeadline = showHeadline,
            showBody = showBody,
            showCallToAction = showCallToAction,
            showAdChoices = showAdChoices,
            adBgColor = adBgColor,
            adBgRadius = adBgRadius,
            ctaBgColor = ctaBgColor,
            ctaTextColor = ctaTextColor,
            ctaRadius = ctaRadius,
            adTitleColor = adTitleColor,
            adBodyColor = adBodyColor,
            showBgStroke = showBgStroke,
            strokeColor = strokeColor,
            strokeWidth = strokeWidth,
            adLabelBgColor = adLabelBgColor,
            adLabelStrokeColor = adLabelStrokeColor,
            adLabelTextColor = adLabelTextColor,
            adLabelRadius = adLabelRadius,
        )
    }
}
