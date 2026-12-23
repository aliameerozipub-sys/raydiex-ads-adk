---
name: raydiex-nextgen-compose-navigation
description: "Implement the config-driven Splash -> Language -> Onboarding -> Main / Premium journey of the Raydiex Ads SDK in a Jetpack Compose app (com.raydiex:ads-compose) with NavigationFlowManager, the navigation_configuration Remote Config key and a NavigationHost backed by a NavController. Use when the user asks to add or change the first-launch / second-launch flow, splash Get Started variants, the language/onboarding/premium navigation, or the ads between those screens, in a Compose project. Not for View/XML apps.\n"
---

# Raydiex NextGen Compose — Navigation Configuration

The SDK's `NavigationFlowManager` (package `com.raydiex.ads.domain.navigation`) decides **what
comes next**; the app performs it through a `NavigationHost`. In Compose the host wraps a
`NavController` and the Activity. Flow numbers come from the Remote Config key
**`navigation_configuration`** (no ad unit IDs in it).

The flow values, persisted state and policy notes are identical to the View skill
`raydiex-admob-navigation` — this skill shows the Compose wiring and repeats the reference.

## Prerequisites

Setup from `raydiex-nextgen-compose-ads-integration`.

## 1. Application

```kotlin
NavigationFlowManager.getInstance(this).setConfig(
    NavigationConfig(
        splash = SplashConfig(
            showConsent = true,
            firstLaunchGetStartedVariant = 3, secondLaunchGetStartedVariant = 0,
            firstLaunchFlow = 0, secondLaunchFlow = 3, firstLaunchScreens = 0,
            secondLaunchAdsFromLaunch = 3, secondLaunchPremiumEvery = 0,
        ),
        language = LanguageConfig(completionFlow = 0),
        onboarding = OnboardingConfig(completionFlow = 2),
        premium = PremiumConfig(closeFlow = 1),
    )
)
AdMobManager.getInstance(this).initWithRemoteConfig(appId = "ca-app-pub-…~…", isDebug = BuildConfig.DEBUG /*, defaults, configKey */) { _ ->
    NavigationFlowManager.getInstance(this).apply { loadFromRemoteConfig(); logConfig() }
}
```

Set the defaults **before** the fetch; load the remote values in its callback. Expose a "config
ready" flag (e.g. a `MutableStateFlow<Boolean>`) set in that callback so the splash can wait.

## 2. The host

Every ad callback **must** run its continuation, or the flow stalls.

```kotlin
class ComposeNavigationHost(
    private val activity: Activity,
    private val navController: NavController,
    private val interstitialPlacement: String = AdPlacementKeys.INTERNAL_APP_INTERSTITIAL,
) : NavigationHost {
    private val ads = AdMobManager.getInstance(activity.application)

    private fun go(route: String) = navController.navigate(route) {
        popUpTo(navController.graph.id) { inclusive = true }   // the journey screens leave the back stack
    }

    override fun openLanguage() = go("language?fromSplash=true")
    override fun openOnboarding() = go("onboarding")
    override fun openMain() = go("main")
    override fun openPremium(fromSplash: Boolean) = go("premium?fromSplash=$fromSplash")
    override fun close() { if (!navController.popBackStack()) activity.finish() }

    override fun showInterstitial(point: String?, onComplete: () -> Unit) {
        ads.interstitialAdLoader.loadAndShowAdForPlacement(
            activity, interstitialPlacement,
            showDialog = true, dialogTimeout = 1000, timeoutMillis = 8000,
            point = point, onSuccessListener = { onComplete() },   // always continue
        )
    }

    override fun showAppOpenAd(onComplete: (shown: Boolean) -> Unit) {
        ads.appOpenAdLoader.loadAppOpenAd(activity) { loaded ->
            if (loaded) ads.appOpenAdLoader.showAppOpenAdIfAvailable { shown -> onComplete(shown) }
            else onComplete(false)
        }
    }
}

@Composable
fun rememberNavigationHost(navController: NavController, placement: String = AdPlacementKeys.INTERNAL_APP_INTERSTITIAL): NavigationHost? {
    val activity = currentActivity() ?: return null
    return remember(activity, navController, placement) { ComposeNavigationHost(activity, navController, placement) }
}
```

Use `AdPlacementKeys.SPLASH_INTERSTITIAL` for the host the splash uses.

## 3. Screens

```kotlin
@Composable
fun SplashScreen(navController: NavController, configReady: Boolean) {
    SplashAdsEffect()
    val nav = rememberNavigationFlowManager()
    val host = rememberNavigationHost(navController, AdPlacementKeys.SPLASH_INTERSTITIAL) ?: return
    var continued by rememberSaveable { mutableStateOf(false) }
    fun proceed() { if (!continued) { continued = true; nav.onSplashContinue(host) } }  // ONCE per app start

    if (!configReady) { /* logo / progress */ return }
    val variant = if (nav.isFirstLaunch()) nav.config.splash.firstLaunchGetStartedVariant
                  else nav.config.splash.secondLaunchGetStartedVariant
    when (variant) {
        0 -> LaunchedEffect(Unit) { proceed() }                               // direct
        1 -> Column { GetStarted(::proceed); BannerAd(AdPlacementKeys.SPLASH_BANNER, point = "splash") }
        2 -> Column { GetStarted(::proceed); NativeAdCard(AdPlacementKeys.SPLASH_NATIVE, point = "splash") }
        else -> GetStarted(::proceed)
    }
}

// Language — fromSplash true in the journey (continues it), false from settings (closes)
Button(onClick = { nav.onLanguageSelected(host, fromSplash) }) { Text("Done") }

// Onboarding
Button(onClick = { nav.onOnboardingComplete(host) }) { Text("Start") }

// Premium — close and back both run the close flow with the fromSplash it was opened with
BackHandler { nav.onPremiumClose(host, fromSplash) }
IconButton(onClick = { nav.onPremiumClose(host, fromSplash) }) { Icon(Icons.Default.Close, null) }
```

Consent (`showConsent`): run `AdsConsentManager` on the splash before `proceed()` (see the setup
skill), and load ads only after it. If `Application` calls `requireConsent()`, run consent on **every**
start, whatever `showConsent` says; skipping it leaves the app without ads. Read `fromSplash` from the route arguments.

## Flow reference (`navigation_configuration`)

A user is **new** until the intro screens are done (or the first launch skipped them).

| Key | Values |
|---|---|
| `splash.first/second_launch_get_started_variant` | 0 direct · 1 button + banner · 2 button + native · 3 button only |
| `splash.first_launch_flow` (new user) | 0 intro · 1 Interstitial → intro · 2 Main (skip intro) · 3 App-open → intro · 4 Premium → intro · other = Main |
| `splash.first_launch_screens` | 0 Language → Onboarding · 1 Onboarding only · 2 Language only |
| `language.completion_flow` | 0 Onboarding · 1 Interstitial → Onboarding — only when Onboarding comes next (ignored with `first_launch_screens` 2) |
| `onboarding.completion_flow` | 0 Main · 1 Interstitial → Main · 2 Premium · 3 Interstitial → Premium |
| `splash.second_launch_flow` (returning) | 0 Main · 1 Interstitial → Main · 2 App-open (else Interstitial) → Main · 3 App-open → Main · 4 Premium · 5 Interstitial → Premium · 6 App-open → Premium |
| `splash.second_launch_ads_from_launch` | 0 always · N no ad before the app's Nth launch |
| `splash.second_launch_premium_every` | 0/1 every launch · N Premium only every Nth launch |
| `premium.close_flow` | 0 no ad · 1 Interstitial; then intro (Premium before it), Main (from the journey) or close |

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

Interstitial points the flow passes: `language`, `language_onboarding`, `splash_opt_1`,
`splash_opt_2`, `splash_opt_5`, `onboarding_opt_1`, `onboarding_opt_3`, `premium_close`.

**Premium users** (`setPremium(true)`) never see the Premium step: wherever a flow would open it,
they continue to the intro or Main as if they had closed it, without the close-flow ad.

**AdMob policy:** no interstitial right after the splash — avoid `first_launch_flow` 1 and
`second_launch_flow` 1, 2, 5; use app-open (3 or 6), and `second_launch_ads_from_launch` 3.
**Avoid** `first_launch_flow` 4 with `completion_flow` 2 or 3 (Premium twice).

Recommended: `first_launch_flow 0`, `completion_flow 2`, `close_flow 1`, `second_launch_flow 3`,
`second_launch_ads_from_launch 3`.

The published configuration is `docs/navigation_configuration.json` in the SDK repo
(`config_version` 3): new user Language → Onboarding → Premium → Home, returning user app-open ad →
Home. Paste it into Firebase Remote Config under `navigation_configuration`, type **JSON**.

`second_launch_ads_from_launch` and `second_launch_premium_every` may be left out: missing means 0
(an ad from the first returning launch, the Premium step on every returning launch). They change how
often, not where the user goes.


## State

`SharedPreferences` `com.raydiex.ads.navigation`: `language_selected`, `onboarding_done`,
`first_launch_done`, `launch_count`. `nav.resetLaunchState()` (or `adb shell pm clear`) to re-test
the first launch. `nav.logConfig()` prints the values and their source.

## Rules

1. **Every `NavigationHost` ad callback continues the flow.**
2. **`onSplashContinue` once per app start** — guard it against recomposition.
3. **Pass `onPremiumClose` the `fromSplash` the Premium screen was opened with.**
4. **Defaults before the fetch; remote values in its callback.**
5. **No interstitial on app load.**
6. **Report what you could not verify** — run the journey on a device.
