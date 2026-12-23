---
name: raydiex-ads-integration
description: "Set up the Raydiex Ads SDK (com.raydiex:ads, package com.raydiex.ads) in an Android View/XML app — dependency, manifest app ID, AdMobManager initialization, Firebase Remote Config ad JSON and consent — before any ad format is added. Use when the user asks to add, integrate or set up ads / the Raydiex SDK / AdMobManager / the ad Remote Config in a View or XML app. Not for Jetpack Compose apps and not for modifying the SDK itself.\n"
---

# Raydiex Ads Integration — Setup

Integrates ads into a **consumer app** using the pre-built Raydiex Ads SDK
(`com.raydiex:ads`, built on Google's Mobile Ads **Next-Gen** SDK 1.5.0). You are not
writing an ad SDK here; you are wiring an existing one in.

This skill covers **setup**: dependency, manifest, Remote Config JSON, initialization and
consent. Each ad format has its own skill (Step 5). Jetpack Compose apps use
`raydiex-nextgen-compose-ads-integration` instead.

## Before writing any code — establish four things

Do not guess these. Getting them wrong produces code that compiles and shows no ads.

**1. SDK version.** Check the app's `build.gradle.kts` for `com.raydiex:ads` or
`com.github.aliameerozipub-sys.raydiex-ads-adk:ads`. If absent, add 2.0.1 (or the newest tag in the SDK
repo). Everything below is for 2.0.1; minSdk 24, Java 17.

**Upgrading from the old BinaryWolf name (1.x):** replace `com.binarywolf.ads` with `com.raydiex.ads` in
every import and XML file, and the old dependency with the one in Step 1. Class names, Remote Config keys
and layouts are the same. Never keep both artifacts in one app.

**2. UI toolkit.** This skill is for Views/XML (Activities and Fragments). Compose apps use the
`com.raydiex:ads-compose` module and `raydiex-nextgen-compose-ads-integration`.

**3. Firebase presence.** Is there an `app/google-services.json` and the
`com.google.gms.google-services` plugin? Without both, Remote Config is unavailable and the
SDK runs on the default JSON only. Say so rather than pretending it is wired.

**4. The Remote Config parameter name.** The SDK defaults to `ad_configuration`. Projects
often use another (e.g. `remote_config_json`). Ask, or find it in an existing
`initWithRemoteConfig(configKey = …)` call. A wrong name means the app runs on defaults
forever, and the SDK logs exactly that:

```
⚠️ '<key>' was NOT delivered by Firebase — the SDK is running on the bundled default JSON.
```

## Step 1 — Dependency and manifest

Where the SDK comes from:

- **JitPack** (repo `aliameerozipub-sys/raydiex-ads-adk`, tag = version). While the
  repo is private, JitPack needs a paid plan and an `authToken` in `~/.gradle/gradle.properties`; if
  the repo is public, leave out the `credentials` line:

  ```kotlin
  // settings.gradle.kts
  dependencyResolutionManagement {
      repositories {
          google()
          mavenCentral()
          maven {
              url = uri("https://jitpack.io")
              credentials { username = providers.gradleProperty("authToken").get() }
          }
      }
  }
  ```
  ```kotlin
  implementation("com.github.aliameerozipub-sys.raydiex-ads-adk:ads:2.0.1")
  ```

- **Local build** (free): in the SDK repo run
  `./gradlew :raydiex-ads:publishReleasePublicationToMavenLocal`, add `mavenLocal()` to
  the app's repositories, and use `implementation("com.raydiex:ads:2.0.1")`.

Also in the app module, always:

```kotlin
// Banner and native APIs take a ShimmerFrameLayout.
implementation("com.facebook.shimmer:shimmer:0.5.0")

// The Next-Gen and legacy Google ad SDKs cannot coexist in one APK.
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}
```

Manifest — always required (UMP consent reads it, and `initWithRemoteConfig` can read the
app ID from it):

```xml
<meta-data
    android:name="com.google.android.gms.ads.APPLICATION_ID"
    android:value="ca-app-pub-XXXXXXXX~YYYYYYYY" />
```

## Step 2 — Remote Config JSON

Every ad unit ID and all pacing come from one JSON parameter. **Never hard-code an ad unit
ID in app code.**

Ship your own copy in `app/src/main/assets/` and pass it as the default (Step 3). This is
not optional: the SDK's bundled fallback serves **Google test ads in the debug block and no
ads at all in the release block**, so a release build without your JSON shows nothing.
Paste the same JSON into the Firebase console under the parameter name from check 4, type
**JSON**.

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
    "app_open":            { "enable": true, "adId": "ca-app-pub-…/…" },
    "app_open_resume":     { "enable": true, "adId": "ca-app-pub-…/…" },
    "internal_app_interstitial": { "enable": true, "adId": "ca-app-pub-…/…", "points": [] }
  },
  "release_ad_configuration": { "…same keys with live IDs…" }
}
```

Both blocks must exist — `isDebug` picks between them. A placement is usable only with
`"enable": true` and an `adId` that starts with `ca-app-pub-` and contains `/` (an app ID
with `~` is rejected). `"ads_enabled": false` turns all ads off (treated like Premium) until
a later config sets it back to `true`; it does not change `isPremium`.

**`points` is a block-list of call sites.** You pass a `point` token at each call site; if
that token is in the placement's `points` array, that one spot is blocked while the
placement stays live elsewhere. Tokens are trimmed and lowercased; empty strings are ignored.
Every point a call site passes is logged once under the `AdPoints` tag.

The 29 placement keys, from `AdPlacementKeys`
(`com.raydiex.ads.domain.remote_config.model.AdPlacementKeys`):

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

Put every key the app uses in **both** blocks. Never invent a key: the JSON and the constant must
agree.

## Step 3 — Initialize once, in Application

```kotlin
import com.raydiex.ads.domain.core.AdMobManager
import com.raydiex.ads.domain.remote_config.RemoteConfigDefaults

class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AdMobManager.getInstance(this)               // first call MUST be on the main thread
            .setPremium(false)                       // your real premium flag
            .initWithRemoteConfig(
                appId = "ca-app-pub-XXXXXXXX~YYYYYYYY",  // required when passing configKey
                isDebug = BuildConfig.DEBUG,
                configKey = "remote_config_json",        // omit if "ad_configuration"
                defaults = RemoteConfigDefaults.Companion.Builder()
                    .setAdConfigurationAsset(this, "ads_config.json")
                    .build(),
            ) { fetched ->
                // Fires exactly once: true = fresh remote values, false = 8 s timeout or no
                // Firebase (the fetch keeps going in the background). Ads work either way.
            }
    }
}
```

Register it: `android:name=".MyApplication"` in the manifest.

Things that bite:

- **`RemoteConfigDefaults.Companion.Builder()`** — the `.Companion.` is required.
- **Do not also call `initialize()`** — `initWithRemoteConfig` already does.
- **The short form `initWithRemoteConfig(isDebug, defaults, onComplete)`** reads the app ID from
  the manifest but always uses the key `ad_configuration`; any other key needs the full form with `appId`.
- **The default config applies immediately**, so loads right after init use your asset's
  IDs; fetched values replace them when they arrive.
- **If Firebase is started manually after this call**, call `initWithRemoteConfig` again
  once Firebase is ready; the SDK picks it up then.

## Step 4 — Consent (EU/UK)

```kotlin
import com.raydiex.ads.domain.consent.AdsConsentManager

val consent = AdsConsentManager(this)
consent.preLoadConsent(this, isTest = BuildConfig.DEBUG)
consent.showPreLoadGDPRConsent(this, isTest = false) { _ -> startAds() }
```

Also call `requireConsent()` in `Application.onCreate`, before `initWithRemoteConfig`:

```kotlin
AdMobManager.getInstance(this).setPremium(false).requireConsent().initWithRemoteConfig(…)
```

From then on the SDK holds every ad request back until UMP's `canRequestAds()` is true; until then load
and show calls report `false`, so start ads from the consent callback. Without `requireConsent()` the hold
begins only with the first `AdsConsentManager` call, and an earlier preload or resume ad goes out before
consent. Apps that use neither are not gated.

**Call `requireConsent()` only if consent runs on every app start.** Nothing is requested until
`preLoadConsent` has run in that process, so an app that skips the consent step (for example behind a
Remote Config switch such as `show_consent: false`) gets no ads at all.

## Step 5 — Ads

With setup done, place the formats with their own skills:

| Format | Skill |
|---|---|
| Interstitial | `raydiex-ads-sdk-interstitial` |
| App open / resume | `raydiex-ads-sdk-app-open` |
| Banner | `raydiex-ads-sdk-banner` |
| Native | `raydiex-ads-sdk-native` |
| Rewarded | `raydiex-ads-sdk-rewarded` |
| Splash → language → onboarding journey | `raydiex-admob-navigation` |

## Step 6 — Verify on a device

```bash
adb logcat | grep -E "Monetization|AdsRemoteConfig|AdPoints"
```

Report the result honestly, including anything that did not fire:

- [ ] `Remote Config FETCH SUCCESS … source=REMOTE` — otherwise the parameter name is wrong
- [ ] No "Using the SDK's bundled ad configuration" warning in release
- [ ] `ads_enabled` / `isDebug` pick the block you expect (`logConfig` output)
- [ ] With consent used: no ad request before the consent form is answered, and ads do load after it

## Rules

1. **Never hard-code an ad unit ID.** Always a placement key resolved from Remote Config.
2. **Always ship your own ad JSON as the default** — the bundled release block has ads off.
3. **Never invent a placement key** — every key used must be in both config blocks.
4. **Use test ad unit IDs during development** (`ca-app-pub-3940256099942544/…`).
5. **Report what you could not verify.**
