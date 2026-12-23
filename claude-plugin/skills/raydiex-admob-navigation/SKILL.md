---
name: raydiex-admob-navigation
description: "Implement the config-driven Splash -> Language -> Onboarding -> Main / Premium journey of the Raydiex Ads SDK (com.raydiex:ads) using NavigationFlowManager, the navigation_configuration Remote Config key and a NavigationHost. Use when the user asks to add or change the first-launch / second-launch flow, splash Get Started variants, the language/onboarding/premium navigation, or the ads shown between those screens.\n"
metadata:
  target_sdk: "com.raydiex:ads:2.0.1"
  gma_sdk: "com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.5.0"
  min_sdk: 24
---

# Raydiex Navigation Configuration

A small, config-driven navigation layer for the **splash → language → onboarding → main /
premium** journey (package `com.raydiex.ads.domain.navigation`). It works the same with
Activities or Fragments.

- The SDK decides **what happens next**; your app performs the navigation and shows the ads
  through a `NavigationHost` implementation. The SDK never navigates or shows ads itself.
- Flow logic comes from one Remote Config key, **`navigation_configuration`**, holding flow
  numbers only — **no ad unit IDs** (those come from the ad configuration; see
  `raydiex-ads-integration`).
- It reuses the same Firebase fetch as the ad configuration.

Prerequisite: `AdMobManager` initialized with Remote Config (`raydiex-ads-integration`).

## Integration at a glance

| Where | What you call |
|---|---|
| `Application.onCreate` | 1. `nav.setConfig(defaults)` → 2. `initWithRemoteConfig(...)` → 3. in its callback `nav.loadFromRemoteConfig()` |
| Splash | wait for the fetch → `nav.isFirstLaunch()` picks the Get Started variant → `nav.onSplashContinue(host)` **once per app start** |
| Language | `nav.onLanguageSelected(host, fromSplash)` on Done |
| Onboarding | `nav.onOnboardingComplete(host)` when finished |
| Premium | `nav.onPremiumClose(host, fromSplash)` on close/back, with the `fromSplash` it was opened with |

## 1. Application class

Defaults **before** the fetch, so remote values override them:

```kotlin
import com.raydiex.ads.domain.core.AdMobManager
import com.raydiex.ads.domain.navigation.NavigationFlowManager
import com.raydiex.ads.domain.navigation.model.*

class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // (1) Navigation defaults — used offline / before the first fetch.
        NavigationFlowManager.getInstance(this).setConfig(
            NavigationConfig(
                splash = SplashConfig(
                    showConsent = true,
                    firstLaunchGetStartedVariant = 3,
                    secondLaunchGetStartedVariant = 0,
                    firstLaunchFlow = 0,
                    secondLaunchFlow = 3,
                    firstLaunchScreens = 0,
                    secondLaunchAdsFromLaunch = 3,
                    secondLaunchPremiumEvery = 0,
                ),
                language = LanguageConfig(completionFlow = 0),
                onboarding = OnboardingConfig(completionFlow = 2),
                premium = PremiumConfig(closeFlow = 1),
            )
        )

        // (2) Ads + the shared Remote Config fetch (see raydiex-ads-integration).
        AdMobManager.getInstance(this)
            .setPremium(false)
            .initWithRemoteConfig(appId = "ca-app-pub-…~…", isDebug = BuildConfig.DEBUG /*, defaults, configKey */) { _ ->
                // (3) The same fetch carries navigation_configuration.
                NavigationFlowManager.getInstance(this).apply {
                    loadFromRemoteConfig()
                    logConfig() // optional: prints the source and every value
                }
            }
    }
}
```

> The fetch is asynchronous. A splash that reads the config immediately still sees the
> defaults — wait for the callback above (a `@Volatile` ready flag plus waiters).

## 2. Splash screen

```kotlin
class SplashActivity : AppCompatActivity() {
    private val nav by lazy { NavigationFlowManager.getInstance(this) }
    private val ads by lazy { AdMobManager.getInstance(application) }
    private val consent by lazy { AdsConsentManager(this) }
    private val host by lazy { AppNavigationHost(this, AdPlacementKeys.SPLASH_INTERSTITIAL) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ads.setSplash(true)
        awaitRemoteConfig {
            if (isFinishing || isDestroyed) return@awaitRemoteConfig
            if (nav.config.splash.showConsent) {
                consent.preLoadConsent(this, isTest = BuildConfig.DEBUG)
                consent.showPreLoadGDPRConsent(this, isTest = false) { setupSplash() }
            } else setupSplash()
        }
    }

    override fun onDestroy() { ads.setSplash(false); super.onDestroy() }

    private fun setupSplash() {
        if (!nav.isFirstLaunch()) ads.appOpenAdLoader.loadAppOpenAd(this) {}   // preload after consent
        val variant = if (nav.isFirstLaunch()) nav.config.splash.firstLaunchGetStartedVariant
                      else nav.config.splash.secondLaunchGetStartedVariant
        when (variant) {
            0 -> nav.onSplashContinue(host)          // direct — no button
            1 -> { showGetStartedButton(); loadBanner() }
            2 -> { showGetStartedButton(); loadNative() }
            else -> showGetStartedButton()           // button only
        }
        btnGetStarted.setOnClickListener { nav.onSplashContinue(host) }
    }
}
```

If `Application` calls `requireConsent()`, run the consent block on **every** start: with
`show_consent: false` skipping it, the SDK never allows an ad request. Either ignore `showConsent`, or
leave `requireConsent()` out.

Call `onSplashContinue` **once per app start** — it also counts launches, which the
`second_launch_*` options use.

## 3. Implement `NavigationHost`

**Every ad callback must run its continuation** — even when skipped or Premium — or the
flow stalls.

```kotlin
class AppNavigationHost(
    private val activity: AppCompatActivity,
    private val interstitialPlacement: String = AdPlacementKeys.INTERNAL_APP_INTERSTITIAL,
) : NavigationHost {
    private val ads = AdMobManager.getInstance(activity.application)

    override fun openLanguage() {
        activity.startActivity(Intent(activity, LanguageActivity::class.java).putExtra(EXTRA_FROM_SPLASH, true))
        activity.finish()
    }
    override fun openOnboarding() { /* start OnboardingActivity, finish() */ }
    override fun openMain()       { /* start MainActivity (CLEAR_TASK), finish() */ }
    override fun openPremium(fromSplash: Boolean) {
        activity.startActivity(Intent(activity, PremiumActivity::class.java).putExtra(EXTRA_FROM_SPLASH, fromSplash))
        activity.finish()
    }
    override fun close() { activity.finish() }

    override fun showInterstitial(point: String?, onComplete: () -> Unit) {
        ads.interstitialAdLoader.loadAndShowAdForPlacement(
            activity,
            placementKey = interstitialPlacement,
            showDialog = true,
            dialogTimeout = 1000,
            timeoutMillis = 8000,
            point = point,
            onSuccessListener = { onComplete() },   // continuation always runs
        )
    }

    override fun showAppOpenAd(onComplete: (shown: Boolean) -> Unit) {
        // loadAppOpenAd reports true when an ad is ready, including one already loaded.
        ads.appOpenAdLoader.loadAppOpenAd(activity) { loaded ->
            if (loaded) ads.appOpenAdLoader.showAppOpenAdIfAvailable { shown -> onComplete(shown) }
            else onComplete(false)
        }
    }
}
```

The `point` the flow passes (`language`, `language_onboarding`, `splash_opt_1`,
`splash_opt_2`, `splash_opt_5`, `onboarding_opt_1`, `onboarding_opt_3`, `premium_close`)
lets Remote Config block one navigation step without touching the placement elsewhere.

## 4. Language / Onboarding / Premium screens

```kotlin
// LANGUAGE — fromSplash = true from the journey (continues it), false from settings (closes).
btnDone.setOnClickListener { nav.onLanguageSelected(host, fromSplash) }

// ONBOARDING
nav.onOnboardingComplete(host)

// PREMIUM — close and back both run the close flow, with the fromSplash it was opened with.
btnClose.setOnClickListener { nav.onPremiumClose(host, fromSplash) }
onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
    override fun handleOnBackPressed() { nav.onPremiumClose(host, fromSplash) }
})
```

## Flow reference (`navigation_configuration`)

A user is **new** until the configured intro screens are done (or the first launch skipped
the intro); every later launch is a **returning** one.

| Key | Values |
|---|---|
| `splash.first/second_launch_get_started_variant` | 0 direct (no button) · 1 button + banner · 2 button + native · 3 button only |
| `splash.first_launch_flow` (new user) | 0 intro · 1 Interstitial → intro · 2 Main (skip intro) · 3 App-open → intro · 4 Premium → intro (closing Premium continues to the intro) · other = Main |
| `splash.first_launch_screens` | 0 Language → Onboarding · 1 Onboarding only · 2 Language only |
| `language.completion_flow` | 0 Onboarding · 1 Interstitial → Onboarding — only when Onboarding comes next (ignored with `first_launch_screens` 2) |
| `onboarding.completion_flow` (end of intro) | 0 Main · 1 Interstitial → Main · 2 Premium · 3 Interstitial → Premium · other = Main |
| `splash.second_launch_flow` (returning user) | 0 Main · 1 Interstitial → Main · 2 App-open (else Interstitial) → Main · 3 App-open → Main · 4 Premium · 5 Interstitial → Premium · 6 App-open → Premium · other = Main |
| `splash.second_launch_ads_from_launch` | 0 always · N no ad before the app's Nth launch (the first launch is 1) |
| `splash.second_launch_premium_every` | 0/1 every launch · N Premium step only on every Nth launch |
| `premium.close_flow` | 0 no ad · 1 Interstitial; then the intro (Premium before it), Main (from the splash journey) or close |

**New-user journeys** — the values to set:

| Journey | `first_launch_flow` | `first_launch_screens` | `onboarding.completion_flow` |
|---|---|---|---|
| Language → Onboarding → Home | 0 | 0 | 0 |
| Language → Onboarding → Premium → Home | 0 | 0 | 2 |
| Onboarding → Home (skip Language) | 0 | 1 | 0 |
| Language → Home (skip Onboarding) | 0 | 2 | 0 |
| Straight to Home (skip both) | 2 | any | any |
| Premium → Language → Onboarding → Home | 4 | 0 | 0 or 1 |
| App-open ad → intro → … | 3 | any | any |

Adding ads: between Language and Onboarding → `language.completion_flow` 1; when the intro ends →
`onboarding.completion_flow` 1 or 3; when Premium closes → `premium.close_flow` 1. Returning users:
`second_launch_flow` alone covers every option (Home or Premium, with no ad, an app-open ad or an
interstitial).

**Premium users** (`setPremium(true)`) never see the Premium step: wherever a flow would open it,
they continue to the intro or Main as if they had closed it, without the close-flow ad.

**AdMob policy:** no interstitial right after the splash (app load), so avoid
`first_launch_flow` 1 and `second_launch_flow` 1, 2 and 5; use an app-open ad (3 or 6).
Google also advises the first app-open ad only after a few launches
(`second_launch_ads_from_launch` 3). Interstitials between two screens are allowed.

**Avoid** `first_launch_flow` 4 together with `completion_flow` 2 or 3 — a new user would
see Premium twice in one launch.

Recommended: `first_launch_flow 0`, `completion_flow 2`, `close_flow 1`,
`second_launch_flow 3`, `second_launch_ads_from_launch 3`.

## The published `navigation_configuration` JSON

`docs/navigation_configuration.json` in the SDK repo (`aliameerozipub-sys/raydiex-ads-adk`) is
the published configuration. Paste it into Firebase Remote Config (key `navigation_configuration`,
type **JSON**). Keys starting with `_` are help text and ignored by the parser; the object may be
wrapped in `"navigation_configuration"` or bare.

```json
{
  "navigation_configuration": {
    "config_version": 3,
    "splash": {
      "show_consent": true,
      "first_launch_get_started_variant": 3,
      "second_launch_get_started_variant": 0,
      "_get_started_variant": "0 = no button | 1 = button + banner | 2 = button + native | 3 = button only",
      "first_launch_flow": 0,
      "_first_launch_flow": "NEW USER: 0 = intro | 1 = interstitial → intro | 2 = Home (skip intro) | 3 = app-open ad → intro | 4 = Premium → intro",
      "first_launch_screens": 0,
      "_first_launch_screens": "INTRO: 0 = Language → Onboarding | 1 = Onboarding only (skip Language) | 2 = Language only (skip Onboarding)",
      "second_launch_flow": 3,
      "_second_launch_flow": "RETURNING USER: 0 = Home | 1 = interstitial → Home | 2 = app-open ad (if none, interstitial) → Home | 3 = app-open ad → Home | 4 = Premium | 5 = interstitial → Premium | 6 = app-open ad → Premium"
    },
    "language": {
      "completion_flow": 0,
      "_completion_flow": "AFTER LANGUAGE: 0 = Onboarding | 1 = interstitial → Onboarding"
    },
    "onboarding": {
      "completion_flow": 2,
      "_completion_flow": "AFTER INTRO: 0 = Home | 1 = interstitial → Home | 2 = Premium | 3 = interstitial → Premium"
    },
    "premium": {
      "close_flow": 0,
      "_close_flow": "CLOSING PREMIUM: 0 = no ad | 1 = interstitial"
    }
  }
}
```

With it a new user goes Language → Onboarding → Premium → Home, and a returning user sees an
app-open ad, then Home.

`second_launch_ads_from_launch` and `second_launch_premium_every` may be left out: missing means 0
(an ad from the first returning launch, the Premium step on every returning launch). They change how
often, not where the user goes.

Bump `config_version` on each change so `logConfig()` confirms the fetch picked it up.

## Verifying which values are used

```kotlin
NavigationFlowManager.getInstance(context).logConfig()
```

It prints every value, the `source` (`REMOTE CONFIG`, `APP DEFAULT (setConfig)` or
`APP DEFAULT (invalid remote JSON)`) and the persisted launch state. Read values in code via
`nav.config.splash.…` and `nav.configSource`.

## State the SDK persists

`SharedPreferences` file `com.raydiex.ads.navigation`:

- `language_selected` — set by `onLanguageSelected`
- `onboarding_done` — set by `onOnboardingComplete`
- `first_launch_done` — set when the intro ends (or the first launch skips it)
- `launch_count` — increased by `onSplashContinue`

`resetLaunchState()` clears all four (or `adb shell pm clear <package>`) to re-test the
first launch.

## Rules

1. **Every `NavigationHost` ad callback must continue the flow.**
2. **Call `onSplashContinue` once per app start.**
3. **Pass `onPremiumClose` the `fromSplash` your Premium screen was opened with.**
4. **Set defaults before the fetch; load remote values in the fetch callback.**
5. **No interstitial on app load** — app-open there.
6. **Never put ad unit IDs in `navigation_configuration`.**
7. **Report what you could not verify** — run the journey on a device.
