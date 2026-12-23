# Raydiex Ads SDK

An Android ads manager built on the **Google Mobile Ads Next-Gen SDK** (`ads-mobile-sdk` 1.5.0).
Every ad unit, pacing value and native-ad colour comes from **Firebase Remote Config**, so you can
change placements without shipping a new build.

- Interstitial, app-open (splash + automatic resume), adaptive / MREC / collapsible banner, native and rewarded ads
- One `ad_configuration` JSON drives 29 named placements, with debug and release blocks
- Per-call-site "points" let you block a placement on chosen screens from the console
- Built-in loading dialog (Lottie), shimmer placeholders, ad caching and in-flight de-duplication
- Firebase Analytics events and an `ad_revenue_sdk` paid event for every format
- Google UMP consent helper and a config-driven Splash → Language → Onboarding → Main/Premium flow

| | |
|---|---|
| Package | `com.raydiex.ads` |
| JitPack | `com.github.aliameerozipub-sys.raydiex-ads-adk:ads:2.0.1` |
| Maven (local build) | `com.raydiex:ads:2.0.1` |
| Compose module | `com.raydiex:ads-compose:2.0.1` (optional) |
| minSdk / compileSdk | 24 / 35 |
| Language | Kotlin 2.3, Java 17 |

What changed in each version: [CHANGELOG.md](CHANGELOG.md).

---

## 1. Install

### From JitPack

JitPack builds the SDK on demand from a Git tag of
https://github.com/aliameerozipub-sys/raydiex-ads-adk (tag `2.0.1` = version 2.0.1). The first
request for a new tag starts the build, so it can take a few minutes; if it fails, read the log at
https://jitpack.io/#aliameerozipub-sys/raydiex-ads-adk.

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

JitPack is free only for public repositories. While this repository is private, JitPack needs a
paid plan and an access token (sign in at https://jitpack.io with GitHub and authorize private
repositories): put the token in
`~/.gradle/gradle.properties` as `authToken=...` and add
`credentials { username = providers.gradleProperty("authToken").get() }` to the `maven { }` block.

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("com.github.aliameerozipub-sys.raydiex-ads-adk:ads:2.0.1")
    // Compose apps use this instead (it brings in the core module):
    // implementation("com.github.aliameerozipub-sys.raydiex-ads-adk:ads-compose:2.0.1")
    // The banner and native APIs take a ShimmerFrameLayout:
    implementation("com.facebook.shimmer:shimmer:0.5.0")
}

// The legacy Google Mobile Ads SDK must never resolve next to the Next-Gen SDK.
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}
```

### From a local build

```bash
./gradlew :raydiex-ads:publishReleasePublicationToMavenLocal
```

Then add `mavenLocal()` to your repositories and depend on `com.raydiex:ads:2.0.1`.

### App setup

1. Add your AdMob application id to the app manifest (the UMP consent SDK reads it):
   ```xml
   <meta-data
       android:name="com.google.android.gms.ads.APPLICATION_ID"
       android:value="ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY" />
   ```
2. Add `google-services.json` and apply the `com.google.gms.google-services` plugin.
   Without Firebase the SDK logs a warning and runs on the bundled defaults.

---

## 2. Initialize

Call once from `Application.onCreate()` — the first `getInstance` call **must** run on the main thread.

```kotlin
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AdMobManager.getInstance(this).initWithRemoteConfig(
            appId = "ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY",
            isDebug = BuildConfig.DEBUG,
            defaults = RemoteConfigDefaults.Companion.Builder()
                .setAdConfigurationAsset(this, "ad_configuration.json") // your real ids
                .build(),
        ) { fetched -> Log.d("App", "Remote Config fetched: $fetched") }
    }
}
```

`initWithRemoteConfig` applies the default configuration immediately, so ads work before any fetch;
the fetched values replace it when they arrive. Ads requested before Google's SDK is ready wait for it. `onComplete` fires exactly once (`false` after the
8 s timeout, the fetch keeps going in the background).

You can leave out `appId` (`initWithRemoteConfig(isDebug = ...)` or `initialize()`): the SDK then
reads it from the `com.google.android.gms.ads.APPLICATION_ID` meta-data in your manifest.

If your app starts Firebase itself after this call, call `initWithRemoteConfig` again once Firebase
is ready; the SDK picks it up then.

The ad configuration is taken from, in order:
1. the Firebase parameter `ad_configuration` (or the `configKey` you pass),
2. `RemoteConfigDefaults.adConfigurationJson` (your asset),
3. the SDK's bundled `ads_remote_config_defaults.json` — **Google test ads in debug, ads off in release**,
4. an empty config (every placement disabled).

> Ship your real ids through Remote Config or `setAdConfigurationAsset`; otherwise release builds show no ads
> (the SDK logs a warning when it falls back to its bundled configuration).

Premium users: `AdMobManager.getInstance(app).setPremium(true)` stops all loading and showing.
Remote Config never changes this flag.

---

## 3. The `ad_configuration` JSON

```json
{
  "config_version": 1,
  "debug_ad_configuration":   { "...": "BLOCK" },
  "release_ad_configuration": {
    "ads_enabled": true,
    "native_ad_refresh_time": 15,
    "interstitial_count": 1,
    "interstitial_delay_min_sec": 10,
    "interstitial_delay_max_sec": 30,
    "resume_delay_sec": 5,
    "home_banner": { "enable": true, "adId": "ca-app-pub-XXXX/YYYY", "points": ["settings"] },
    "native_ad_design": {
      "default":   { "light": { "cta_button_color": "#486AEC" }, "dark": { "background_color": "#1C1C24" } },
      "overrides": { "home_native": { "light": { "corner_radius_dp": 8 } } }
    }
  }
}
```

| Key | Default | Meaning |
|---|---|---|
| `ads_enabled` | `true` | `false` turns all ads off (handled like Premium) until a config sets it back to `true`; `isPremium` is not changed |
| `native_ad_refresh_time` | `15` | seconds before a shown native ad is replaced on the next show call |
| `interstitial_count` | `1` | calls to `showAdWithTimeAndCounter` before an ad may show |
| `interstitial_delay_min_sec` / `_max_sec` | `10` / `30` | pacing: show when (count met AND min elapsed) OR max elapsed |
| `resume_delay_sec` | `5` | seconds in background before a resume ad |
| `<placement>.enable` / `.adId` | `false` / `""` | a placement is usable only when enabled with a well-formed `ca-app-pub-…/…` id |
| `<placement>.points` | `[]` | call-site tokens on which this placement is blocked |

Placement keys live in `AdPlacementKeys` (`APP_OPEN`, `APP_OPEN_RESUME`, `HOME_BANNER`, `HOME_NATIVE`,
`SPLASH_INTERSTITIAL`, `ON_ACTION_REWARDED_VIDEO`, … 29 in total). Each point a call site passes is
logged once under the `AdPoints` tag so you know what to put in `points`.

---

## 4. Showing ads

```kotlin
val ads = AdMobManager.getInstance(application)
```

### Interstitial
```kotlin
ads.interstitialAdLoader.loadAdForPlacement(AdPlacementKeys.INTERNAL_APP_INTERSTITIAL)

ads.interstitialAdLoader.showAdWithTimeAndCounterForPlacement(
    activity, AdPlacementKeys.INTERNAL_APP_INTERSTITIAL, showDialog = true, dialogTimeout = 1000, point = "save",
) { done -> continueFlow() }   // true after dismiss, or when skipped for Premium / disabled placement
```

### App open and resume
```kotlin
// Splash
ads.setSplash(true)
ads.appOpenAdLoader.loadAppOpenAd(activity) { loaded ->
    if (loaded) ads.appOpenAdLoader.showAppOpenAdIfAvailable { openMain() } else openMain()
}
// in the splash activity's onDestroy:
ads.setSplash(false)
```
The resume ad shows automatically when the app returns to the foreground after `resume_delay_sec`.
Wrap system dialogs, permission prompts and share sheets with `setShouldShowResumeAd(false)` / `(true)`.

### Banner
```kotlin
ads.bannerAdLoader.showAdaptiveBannerForPlacement(
    activity = this,
    shimmerFrameLayout = binding.bannerShimmer,
    frameLayout = binding.bannerContainer,
    placementKey = AdPlacementKeys.HOME_BANNER,
    point = "home",
)
ads.bannerAdLoader.showCollapsableBannerForPlacement(
    activity = this, frameLayout = binding.bannerContainer,
    placementKey = AdPlacementKeys.COLLAPSIBLE_BANNER, isTop = false,
)
```
Use named arguments: the adaptive variant takes `(shimmer, frame)`, the MREC / collapsible variants `(frame, shimmer)`.

Each banner belongs to the screen that shows it and is destroyed automatically when that screen is
destroyed. Showing the same unit again on the same screen reuses the loaded banner; another screen
loads its own.

### Native
```kotlin
val builder = NativeAdBuilder.Builder(R.layout.admob_large_native_media, binding.nativeContainer, binding.nativeShimmer)
    .setShowMedia(true)
    .setShowBody(true)
    .setIconEnabled(true)
    .build()

ads.nativeAdLoader.loadAndShowForPlacement(AdPlacementKeys.HOME_NATIVE, builder)
```
Colours you leave unset come from `native_ad_design` for the placement and the current light/dark theme.
Write them as `#RRGGBB` or `#AARRGGBB`; a malformed Remote Config colour is replaced by the SDK default.
Remote Config's `corner_radius_dp` is in dp; radii and stroke widths you set on the builder are pixels.

Native ads are cached for up to an hour (Google's native ads expire after an hour). When a newer ad
replaces one that is on screen, the old one stays alive until its container shows another ad or its
screen is destroyed. A failed refresh keeps the current ad.

Custom templates need a Next-Gen `NativeAdView` root and a `MediaView` with id `ad_media` (hide it
for layouts without media). Optional ids: `clAd`, `ad_headline`, `ad_body`, `ad_call_to_action`,
`ad_app_icon`, `ad_price`, `ad_store`, `ad_stars`, `ad_advertiser`, `ad_close`,
`constraintLayoutMedia`, and the "Ad" badge `ad_label` (the bundled templates use `adText`, `tvAd` or
`textView17`, which are styled too). Templates are inflated with the container's context, so they use
your screen's theme and can contain Material components.

### Rewarded
```kotlin
ads.rewardedAdLoader.loadAndShowAdForPlacement(activity, AdPlacementKeys.ON_ACTION_REWARDED_VIDEO) { earned ->
    if (earned) unlockFeature()
}
```

Rewarded interstitials work the same way, on their own placements:

```kotlin
ads.rewardedInterstitialAdLoader.loadAndShowAdForPlacement(activity, AdPlacementKeys.ON_ACTION_REWARDED_INTERSTITIAL) { earned ->
    if (earned) unlockFeature()
}
```

---

## 5. Consent (UMP)

Run consent on the splash screen and start ads from its callback:

```kotlin
val consent = AdsConsentManager(this)
consent.preLoadConsent(this, isTest = BuildConfig.DEBUG)
consent.showPreLoadGDPRConsent(this, isTest = false) { _ -> startAds() }
```

The second call waits for the first (up to 10 s), unless ads are already allowed.

Also call `requireConsent()` in `Application.onCreate()`, before `initWithRemoteConfig`:

```kotlin
AdMobManager.getInstance(this).requireConsent().initWithRemoteConfig(…)
```

From then on the SDK holds every ad request back until UMP's `canRequestAds()` is true; until then load
and show calls report `false`. Without `requireConsent()` this starts only with the first
`AdsConsentManager` call, so ads requested earlier (an early preload, the first resume ad) go out before
consent. Apps that use neither are not affected. The Mobile Ads SDK itself is still initialized at startup.

With `requireConsent()`, run the consent flow on every app start: nothing is requested until `preLoadConsent`
has run in that process, so skipping it (for example with `show_consent: false`) means no ads at all.

## 6. First-run navigation flow

Implement `NavigationHost` in your splash/onboarding screens and let `NavigationFlowManager` decide the route:

```kotlin
val flow = NavigationFlowManager.getInstance(this)
flow.loadFromRemoteConfig()            // optional "navigation_configuration" parameter
flow.onSplashContinue(host)            // then onLanguageSelected / onOnboardingComplete / onPremiumClose
```

`showInterstitial(point, onComplete)` in your host must always call `onComplete`. Call
`onSplashContinue` once per app start (it also counts launches), and pass `onPremiumClose` the
`fromSplash` value your Premium screen was opened with.

The flows are set in the `navigation_configuration` Remote Config parameter.
[docs/navigation_configuration.json](docs/navigation_configuration.json) is a ready-to-paste template
with a short help line for each flow. It leaves out `second_launch_ads_from_launch` and
`second_launch_premium_every`, which then read as 0 (ads from the first returning launch, the
Premium step on every returning launch). In short:

| Key | Values |
|---|---|
| `splash.first_launch_flow` (new user) | 0 intro · 1 Interstitial → intro · 2 Main · 3 App-open → intro · 4 Premium → intro |
| `splash.first_launch_screens` | 0 Language → Onboarding · 1 Onboarding only · 2 Language only |
| `language.completion_flow` | 0 Onboarding · 1 Interstitial → Onboarding |
| `onboarding.completion_flow` (end of the intro) | 0 Main · 1 Interstitial → Main · 2 Premium · 3 Interstitial → Premium |
| `splash.second_launch_flow` (returning user) | 0 Main · 1 Interstitial → Main · 2 App-open (else Interstitial) → Main · 3 App-open → Main · 4 Premium · 5 Interstitial → Premium · 6 App-open → Premium |
| `splash.second_launch_ads_from_launch` | 0 always · N no ad before the app's Nth launch |
| `splash.second_launch_premium_every` | 0/1 every launch · N Premium only on every Nth launch |
| `premium.close_flow` | 0 no ad · 1 Interstitial; then the intro, Main or finish |

Premium users (`setPremium(true)`) never see the Premium step: wherever a flow would open it, the
SDK goes on as if they had closed it (to the intro or Main), without the close-flow ad.

AdMob does not allow an interstitial right after the splash (app load), so avoid
`first_launch_flow` 1 and `second_launch_flow` 1, 2 and 5 there; an app-open ad is the allowed
format. Google also advises showing the first app-open ad only after a few launches
(`second_launch_ads_from_launch`). Interstitials between two screens (after Language, after
Onboarding, after closing Premium) are allowed.

---

## 7. Jetpack Compose (`raydiex-ads-compose`)

An optional second module with composables for banner and native ads and small helpers for the
rest. It depends on the main SDK, so it is the only dependency a Compose app needs (plus the
`play-services-ads` exclusion above).

```kotlin
implementation("com.raydiex:ads-compose:2.0.1")   // local build: also publish :raydiex-ads-compose
// JitPack: com.github.aliameerozipub-sys.raydiex-ads-adk:ads-compose:<tag>
```

| API | What it does |
|---|---|
| `BannerAd(placementKey, type = BannerType.ADAPTIVE / MEDIUM_REC / COLLAPSABLE, point, …)` | loads a banner when it enters the composition; takes no space when nothing is shown |
| `NativeAdCard(placementKey, showMedia, isDarkTheme, …)` | the bundled large/small template, coloured from `native_ad_design` |
| `NativeAd(placementKey, layout, isDarkTheme, configure = { … })` | any `NativeAdTemplate` or your own XML layout, with `NativeAdBuilder.Builder` settings |
| `rememberAdMobManager()`, `rememberNavigationFlowManager()`, `currentActivity()` | the SDK singletons and the hosting Activity |
| `SplashAdsEffect()` | `setSplash(true)` while on screen, `false` when it leaves |
| `PauseResumeAdsEffect(paused)` | no resume ads while on screen (camera, share sheet, payment) |

Interstitial, rewarded, app-open and navigation use the same loaders as Views, with the Activity
from `currentActivity()`:

```kotlin
val ads = rememberAdMobManager()
val activity = currentActivity()
Button(onClick = {
    activity?.let {
        ads.interstitialAdLoader.showAdWithTimeAndCounterForPlacement(
            it, AdPlacementKeys.INTERNAL_APP_INTERSTITIAL, point = "open_detail",
        ) { _ -> navController.navigate("detail") }
    }
}) { Text("Open") }

Scaffold(bottomBar = { BannerAd(AdPlacementKeys.HOME_BANNER, point = "home") }) { … }
```

`isDarkTheme` picks the light or dark native colours; leave it null to follow the system. Native ads
in the View SDK now also follow the night mode of their container's context.

---

## Callback conventions

| Situation | show-type callback | load-type callback |
|---|---|---|
| Premium user, or `ads_enabled: false` in Remote Config | `true` (carry on); native and app-open `false` | `true`; native and app-open `false` |
| No network, or waiting for consent | `false` | `false` |
| Placement disabled / blocked | `true` (rewarded: reward granted); banner, native and app-open `false` | `false` |
| The screen is no longer visible when the ad is ready (user left the app, another screen opened) | `false`, the ad is kept for the next call | – |

`loadAppOpenAd` reports `true` when an ad is ready, including one that was already loaded; a call
made while a load is running gets that load's result.

Callbacks are delivered on the main thread. Log tags: `AdMobManager`, `AdsRemoteConfig`,
`InterstitialAdLoader`, `AppOpenAdLoader`, `StartAdManager`, `ResumeAdManager`, `BannerAdLoader`,
`NativeAdLoader`, `RewardedAdLoader`, `AdPoints`.

## Firebase Analytics events

| Event | `content_type` values |
|---|---|
| `Interstitial_ad` | ad_loaded, ad_failed, ad_shown, ad_clicked, ad_dismissed |
| `OpenAd_Start` / `OpenAd_Resume` | ad_shown, ad_dismissed |
| `banner_ad` / `banner_memrec_ad` / `banner_collapsable_ad` | ad_loaded, ad_failed, ad_impression, ad_clicked |
| `Native` | ad_loaded, ad_failed, ad_shown, ad_clicked |
| `rewarded_ad` | ad_loaded, ad_failed, showing_ad, ad_clicked, ad_dismissed |
| `ad_revenue_sdk` | params: value, currency (as reported by Google), ad_format, ad_unit_name, precision |

---

## Building

```bash
./gradlew :raydiex-ads:assembleRelease      # AAR in raydiex-ads/build/outputs/aar
./gradlew :raydiex-ads:testReleaseUnitTest  # unit tests (no device needed)
```

To publish to a private Maven repository, set `raydiexMavenUrl`, `raydiexMavenUser` and
`raydiexMavenPassword` in `~/.gradle/gradle.properties` (never commit them) and run
`./gradlew :raydiex-ads:publish`.

---

## License

```
Copyright 2026 Raydiex

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```

See [LICENSE](LICENSE) for the full text.
