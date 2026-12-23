# Changelog

## 2.0.1 — 2026-12-23

### Fixed
- **Crash when ads are requested right after app start:** Google's SDK throws on every ad call until it is
  initialized. Requests made while `initialize` / `initWithRemoteConfig` is running now wait for it. If it was
  never called, or failed, they report `false`. A second `initialize` call joins the running one.
- **Consent form missing on first launch:** `showPreLoadGDPRConsent` called right after `preLoadConsent` got
  "No available form" from UMP. It now waits for the update (up to 10 s), unless ads are already allowed.
- **Failed interstitial preload:** `showAd…` no longer waits 8 seconds for a preload that has already failed, and the next
  `loadAd` starts a new one instead of reporting `false`. The resume ad recovers in the same way, and its load
  callback runs only once.
- **`showDialog = false` is respected** by `showAd`, `showAndLoadAd` and `showAdWithTimeAndCounter` when they
  first have to load an ad, and your `dialogModel` is used. Pass `showDialog = true` to keep the dialog there.
- `interstitialAdLoader.destroy()` ends only the SDK's own preloads, not those the app started itself.
- **Compose native ads keep the app's theme;** the device's light theme was applied over it, which could make
  template text unreadable in dark mode.
- An exception while logging ad revenue can no longer crash the app.

### Changed
- Collapsible banners use `setGoogleExtrasBundle`, the documented call. The request is the same.
- The UMP test device id is logged under `AdsConsentManager` instead of `Skype=`.

## 2.0.0 — 2026-12-23

### Changed — breaking
- **The SDK is now called Raydiex.** Apps upgrading from 1.x replace:

  | Was | Is |
  |---|---|
  | package `com.binarywolf.ads` | `com.raydiex.ads` |
  | Maven `com.binarywolf:ads`, `com.binarywolf:ads-compose` | `com.raydiex:ads`, `com.raydiex:ads-compose` |
  | modules `:binarywolf-ads`, `:binarywolf-ads-compose` | `:raydiex-ads`, `:raydiex-ads-compose` |
  | `binarywolfMavenUrl` / `User` / `Password` | `raydiexMavenUrl` / `User` / `Password` |

  Class names, Remote Config keys, layouts and JitPack coordinates are unchanged. The navigation state is now
  stored in `com.raydiex.ads.navigation`, so users of an app that shipped with 1.x see the first-launch flow
  once more after updating.

### Added
- `AdMobManager.requireConsent()`: holds every ad request back from app start until UMP allows ads.
  Call it before `initWithRemoteConfig` in apps that use `AdsConsentManager`; without it, ads requested
  before the consent flow starts are still not held back.

### Fixed
- **Interstitial double tap:** a second `loadAndShowAd` during a load no longer shows the same ad again, which
  answered one call twice and the other never. Both calls now get one callback when the ad closes, and
  waiting for another call's load always ends (after 20 s when no timeout is given).
- **Full-screen ads wait for their screen:** interstitial, rewarded, rewarded interstitial and app-open ads are
  shown only while the screen that asked for them is visible. Otherwise the callback reports `false` and the ad
  is kept for the next call; before, it was used up (Google's SDK refuses to show it in the background).
- **Native ads no longer leak a closed screen:** an ad that arrives after its screen was destroyed stays in
  the cache instead of being attached, and the callback reports `false`.
- **A malformed colour no longer blanks native ads:** bad `native_ad_design` colours fall back to the SDK
  defaults, and bad `NativeAdBuilder` colours are ignored.
- `getRemoteBoolean`, `getRemoteLong`, `getRemoteInt` and `getRemoteDouble` return the default you pass when
  Firebase has no value for the key, instead of `false` / `0`.

## 1.3.1 — 2026-12-13

### Changed
- **Premium users skip the Premium step** of the navigation flows (`first_launch_flow` 4,
  `onboarding.completion_flow` 2 and 3, `second_launch_flow` 4, 5 and 6): they continue to the
  intro or Main as if they had closed it, without the `premium.close_flow` ad.
- `docs/navigation_configuration.json` is the new published configuration (`config_version` 3:
  intro, then Premium; app-open ad then Main on returning launches).

## 1.3.0 — 2026-12-13

### Added
- **Jetpack Compose module** `binarywolf-ads-compose` (`com.binarywolf:ads-compose`): `BannerAd`,
  `NativeAdCard` and `NativeAd` composables (slots take no space when no ad is shown),
  `NativeAdTemplate`, `AdPlaceholder`, `SplashAdsEffect`, `PauseResumeAdsEffect`,
  `rememberAdMobManager`, `rememberNavigationFlowManager` and `currentActivity`.

### Changed
- Native ads pick the light or dark `native_ad_design` colours from the night mode of their
  container's context instead of the Application's, so a theme the app sets (AppCompat night mode,
  or the Compose module's `isDarkTheme`) is followed.

## 1.2.0 — 2026-12-10

### Added
- **Rewarded interstitial ads:** `rewardedInterstitialAdLoader`, with the same API and callbacks as
  `rewardedAdLoader` (`loadAd`, `showAd`, `loadAndShowAd` and their `…ForPlacement` versions), for
  ad units of Google's rewarded interstitial format. Use it with the existing
  `ON_ACTION_REWARDED_INTERSTITIAL` and `PREMIUM_ITEM_REWARDED_INTERSTITIAL` placements. Its events go
  to analytics as `rewarded_interstitial_ad`, and revenue as `ad_format = "Rewarded Interstitial"`.
- **More first- and second-launch flows** in `navigation_configuration` (template with help text:
  `docs/navigation_configuration.json`):
  - `first_launch_flow` 3 = App-open ad → intro, 4 = Premium → intro (closing Premium continues to
    the intro).
  - `first_launch_screens`: Language → Onboarding (default), Onboarding only, or Language only.
  - `language.completion_flow` 1: an interstitial between Language and Onboarding.
  - `second_launch_flow` 6 = App-open ad → Premium.
  - `second_launch_ads_from_launch`: no ad on returning launches before the app's Nth launch.
  - `second_launch_premium_every`: the Premium step only on every Nth launch.
- `NavigationFlowManager` counts app launches (in `onSplashContinue`).

### Changed
- `first_launch_flow` values 3 and 4 now have the meanings above (they went to Main before).
- `first_launch_flow` 2 (and other values that go to Main) now ends the first launch, so later
  launches run `second_launch_flow`. Before, such users stayed "new" forever.
- A new user counts as returning once the configured intro screens are done (for example after
  Onboarding alone with `first_launch_screens` 1).

## 1.1.0 — 2026-10-22

Bug fixes. The public API is the same as 1.0.0; check "Behaviour changes" below before upgrading.

### Fixed
- **Banners no longer keep closed screens in memory.** Each banner belongs to the screen it was
  created for and is destroyed when that screen is destroyed. A banner cached for one screen is no
  longer moved into another screen.
- **Native ads expire after one hour** (Google's limit) instead of four, and every show path checks
  expiry. `CachedNativeAdModel.isExpired()` now defaults to one hour.
- **The native ad on screen is no longer destroyed** by a failed refresh, or when a newer ad replaces
  it in the cache. A replaced ad is destroyed once it leaves the screen.
- **Two bundled native templates now earn.** `admob_native_banner_type` has a hidden `ad_media`, and
  `admob_native_fullscreen`'s media container no longer has to be a ConstraintLayout, so their ads
  register and impressions and clicks are counted.
- **Resume ads no longer stop** when a background screen (for example a finishing splash) is destroyed.
- **`ads_enabled: false` no longer sets the Premium flag.** Ads are off while the active Remote
  Config says so, and come back when a later config says `true`.
- **Release builds no longer show Google test ads** when no ad configuration arrives: the bundled
  release block now has ads off. A warning is logged when the bundled configuration is used.
- **Ad requests wait for consent.** Once the app uses `AdsConsentManager`, requests are held back
  until UMP's `canRequestAds()` is true. The hashed test-device id is now zero-padded, so it matches
  the id UMP prints.
- Interstitials loaded after a timeout are dropped after 55 minutes instead of being kept forever.
- `showPreloadedAd` no longer waits forever: waiting ends when the load fails, or after 20 seconds.
- Ad revenue is logged in the currency Google reports (it was always USD), plus the ad unit and
  precision.
- Ethernet and VPN connections count as online.
- Native styling: Remote Config "Ad" badge colours now reach the bundled templates; `corner_radius_dp`
  is converted from dp; the card corner radius also applies without a stroke; templates are inflated
  with the container's themed context, so Material components work; `ad_call_to_action`, `clAd` and
  `constraintLayoutMedia` can be any view type.
- `loadAppOpenAd` reports `true` when an ad is already loaded, and calls made during a load get that
  load's result.
- Interstitial pacing and resume-ad timing use a monotonic clock, so changing the phone's time no
  longer affects them.
- **`initialize()` and `initWithRemoteConfig()` without an app id no longer crash.** They read the
  app id from the manifest (`com.google.android.gms.ads.APPLICATION_ID`) and only throw, with
  instructions, when it is missing.
- **Remote Config picks up a Firebase that starts after the SDK.** The Firebase lookup is retried on
  later calls instead of giving up after the first miss.
- The rewarded loading dialog now shows `LoadingDialogModel.lottieUrl` animations.
- Ad unit ids must contain "/". An app id (with "~") is rejected with a clear log instead of failing
  later at Google.

### Behaviour changes
- `AdMobManager.isPremium` stays `false` when Remote Config disables ads.
- `Utilities.shouldShowAd` is also `false` while waiting for consent (only in apps that use
  `AdsConsentManager`).
- Native ads may look different where Remote Config colours and radii now apply.
- Release builds without your own ad configuration show no ads.
- `AdUnitIdValidator` rejects ids without "/", so `setAppOpenAdStartId` and `setAppOpenAdResumeId`
  now throw for them (for example when given the app id), and loaders skip them.

## 1.0.0 — 2026-10-22

First release.
