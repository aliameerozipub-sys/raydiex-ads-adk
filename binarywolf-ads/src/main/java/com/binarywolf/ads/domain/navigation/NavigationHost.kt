package com.binarywolf.ads.domain.navigation

/** Implemented by the app: performs the navigation and shows the ads the flow asks for. */
interface NavigationHost {
    fun openLanguage()
    fun openOnboarding()
    fun openMain()
    fun openPremium(fromSplash: Boolean)

    /** Pop / finish the current screen. */
    fun close()

    /** Must ALWAYS call [onComplete] (shown, skipped or failed), or the flow stalls. */
    fun showInterstitial(point: String? = null, onComplete: () -> Unit)

    fun showAppOpenAd(onComplete: (shown: Boolean) -> Unit)
}
