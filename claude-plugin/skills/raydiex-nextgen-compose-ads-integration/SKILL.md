---
name: raydiex-nextgen-compose-ads-integration
description: "Set up the Raydiex Ads SDK in a Jetpack Compose app with its Compose module (com.raydiex:ads-compose, package com.raydiex.ads.compose, built on the GMA Next-Gen SDK) — dependency, manifest app ID, AdMobManager initialization, Firebase Remote Config ad JSON and consent — before any ad format is added. Use when the user asks to add, integrate or set up ads / the Raydiex SDK / NextGen Compose ads / AdMobManager / the ad Remote Config in a Compose project. Not for View/XML apps and not for modifying the SDK.\n"
---

# Raydiex NextGen Compose Ads — Setup

The Compose module `com.raydiex:ads-compose` wraps the Raydiex View SDK
(`com.raydiex:ads`, Google Mobile Ads **Next-Gen** 1.5.0) and brings it in with it. Banner and
native are composables; interstitial, rewarded and app-open use the SDK's loaders with the
Activity from `currentActivity()`.

This skill covers **setup**. Each format has its own skill:

| Format | Skill |
|---|---|
| Banner | `raydiex-nextgen-compose-banner-ads` |
| Native | `raydiex-nextgen-compose-native-ads` |
| Interstitial | `raydiex-nextgen-compose-interstitial-ads` |
| Rewarded | `raydiex-nextgen-compose-rewarded-ads` |
| App open / resume | `raydiex-nextgen-compose-app-open-ads` |
| Splash → language → onboarding journey | `raydiex-nextgen-compose-navigation` |

## Establish these first

1. **SDK version** — look for `com.raydiex:ads-compose` in the app's Gradle files; add it if absent.
   This skill is for 2.0.1. An app on the old `com.binarywolf` name (1.x): replace `com.binarywolf.ads`
   with `com.raydiex.ads` in every import and XML file and swap the dependency; never keep both.
2. **Firebase** — `app/google-services.json` **and** the `com.google.gms.google-services` plugin.
   Without both the app runs on the JSON you ship (Step 2) and nothing is remotely controllable.
   Say so rather than implying it is wired.
3. **The Remote Config parameter name** — default `ad_configuration`. Ask, or find an existing
   `initWithRemoteConfig(configKey = …)`.

## Step 1 — Dependency and manifest

From a local build of the SDK repo (free): run
`./gradlew :raydiex-ads:publishReleasePublicationToMavenLocal :raydiex-ads-compose:publishReleasePublicationToMavenLocal`,
add `mavenLocal()` to the app's repositories, then:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("com.raydiex:ads-compose:2.0.1")
}

// The Next-Gen and legacy Google ad SDKs cannot coexist in one APK.
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}
```

From JitPack: `com.github.aliameerozipub-sys.raydiex-ads-adk:ads-compose:2.0.1` (tag = version). While
the repo is private this needs a paid JitPack plan and an `authToken`, see the SDK README.

Do **not** add `ads-mobile-sdk` or `com.raydiex:ads` yourself — they come with the module.
minSdk 24, Java 17.

Manifest — required:

```xml
<application android:name=".MyApplication" …>
    <meta-data
        android:name="com.google.android.gms.ads.APPLICATION_ID"
        android:value="ca-app-pub-XXXXXXXX~YYYYYYYY" />
</application>
```

## Step 2 — Remote Config JSON

Every ad unit ID and all pacing come from one JSON parameter. **Never hard-code an ad unit ID.**
Ship a copy in `app/src/main/assets/` (the SDK's own fallback has **no ads in release**) and paste
the same JSON into the Firebase console under the parameter name, type **JSON**.

```json
{
  "config_version": 1,
  "debug_ad_configuration": {
    "ads_enabled": true,
    "native_ad_refresh_time": 15,
    "interstitial_count": 2,
    "interstitial_delay_min_sec": 15,
    "interstitial_delay_max_sec": 45,
    "resume_delay_sec": 5,
    "app_open":        { "enable": true, "adId": "ca-app-pub-…/…" },
    "app_open_resume": { "enable": true, "adId": "ca-app-pub-…/…" },
    "home_banner":     { "enable": true, "adId": "ca-app-pub-…/…", "points": [] }
  },
  "release_ad_configuration": { "…same keys with live IDs…" }
}
```

Both blocks must exist (`isDebug` picks one). A placement is used only with `"enable": true` and an
`adId` containing `/`. `points` is a block-list of call-site tokens. `"ads_enabled": false` turns
all ads off. Placement keys come from `AdPlacementKeys`
(`com.raydiex.ads.domain.remote_config.model`) — never invent one:

```
app open      app_open  app_open_resume
interstitial  splash_ / internal_app_ / language_ / onboarding_ / premium_close_ /
              backpress_ / resume_app_interstitial
banner        splash_ / language_ / onboarding_ / home_ / internal_app_ / collapsible_ /
              list_items_ / exit_app_banner
native        splash_ / language_ / onboarding_ / home_ / internal_app_ / exit_app_ /
              list_items_ / full_screen_native
rewarded      premium_item_ / on_action_rewarded_video
              premium_item_ / on_action_rewarded_interstitial
```

## Step 3 — Initialize in Application

```kotlin
import com.raydiex.ads.domain.core.AdMobManager
import com.raydiex.ads.domain.remote_config.RemoteConfigDefaults

class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AdMobManager.getInstance(this)                  // first call on the main thread
            .setPremium(false)                          // your real premium flag
            .initWithRemoteConfig(
                appId = "ca-app-pub-XXXXXXXX~YYYYYYYY", // required when passing configKey
                isDebug = BuildConfig.DEBUG,
                configKey = "ad_configuration",
                defaults = RemoteConfigDefaults.Companion.Builder()
                    .setAdConfigurationAsset(this, "ads_config.json")
                    .build(),
            ) { fetched -> /* once: true = remote values, false = timeout / no Firebase */ }
    }
}
```

- `RemoteConfigDefaults.Companion.Builder()` — the `.Companion.` is required.
- Do **not** also call `initialize()`.
- The short form `initWithRemoteConfig(isDebug, defaults, onComplete)` reads the app ID from the
  manifest but always uses the key `ad_configuration`; any other key needs `appId`.
- The shipped JSON applies at once; fetched values replace it when they arrive.

## Step 4 — Consent (EU/UK), on the splash

```kotlin
@Composable
fun SplashScreen(onContinue: () -> Unit) {
    val activity = currentActivity()                    // com.raydiex.ads.compose
    LaunchedEffect(activity) {
        val act = activity ?: return@LaunchedEffect
        val consent = AdsConsentManager(act)            // com.raydiex.ads.domain.consent
        consent.preLoadConsent(act, isTest = BuildConfig.DEBUG)
        consent.showPreLoadGDPRConsent(act, isTest = false) { _ -> /* start ads, then */ onContinue() }
    }
}
```

Also call `requireConsent()` in `Application.onCreate`, before `initWithRemoteConfig`
(`AdMobManager.getInstance(this).setPremium(false).requireConsent().initWithRemoteConfig(…)`). Every ad
request then waits until consent allows ads; until then ad calls report `false`. Without it the hold
begins only with the first `AdsConsentManager` call, and an earlier preload or resume ad goes out before
consent.

**Call `requireConsent()` only if consent runs on every app start.** Nothing is requested until
`preLoadConsent` has run in that process, so an app that skips the consent step (for example behind a
Remote Config switch such as `show_consent: false`) gets no ads at all.

## Helpers in `com.raydiex.ads.compose`

| Helper | |
|---|---|
| `rememberAdMobManager()` | the `AdMobManager` |
| `currentActivity()` | the hosting Activity (null in previews) |
| `rememberNavigationFlowManager()` | the navigation manager |
| `SplashAdsEffect()` / `PauseResumeAdsEffect(paused)` | splash and resume-ad control |

## Verify

```bash
adb logcat | grep -E "Monetization|AdsRemoteConfig|AdPoints"
```

- [ ] `Remote Config FETCH SUCCESS … source=REMOTE` — otherwise the parameter name is wrong
- [ ] No "bundled ad configuration" warning in release
- [ ] With consent used: no ad request before the form is answered

## Rules

1. **Never hard-code an ad unit ID**; ship your own JSON as the default.
2. **Never invent a placement key** — keys must be in both config blocks.
3. **No `com.google.android.libraries.ads.mobile.sdk.*` calls in app code** — go through the SDK.
4. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/…`).
5. **Report what you could not verify.**
