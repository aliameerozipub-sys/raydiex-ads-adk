---
name: raydiex-ads-sdk-app-open
description: "Add app-open (splash) and automatic resume ads to an Android View/XML app using the Raydiex Ads SDK (com.raydiex:ads, package com.raydiex.ads.domain). Covers the splash open ad, resume ads when the user returns from the background, and pausing them around permission prompts, share sheets and payments. Use when the user asks to add app-open ads / splash ads / resume ads / an ad when the app comes back to the foreground, with the Raydiex SDK in a View or XML app. Not for Jetpack Compose apps and not for modifying the SDK.\n"
---

# Raydiex Ads SDK — App Open & Resume (View/XML)

Two kinds, both from `ads.appOpenAdLoader` in **`com.raydiex:ads`**:

- **App open (`app_open`)** — shown by the app on the splash.
- **Resume (`app_open_resume`)** — shown **automatically** by the SDK when the user returns after
  at least `resume_delay_sec` in the background. The SDK loads it when the app goes to the
  background; there is nothing to call.

## Prerequisites

The SDK set up and initialized with your ad JSON — `raydiex-ads-integration`. Both keys need
`"enable": true` and an `adId` in **both** config blocks, plus `"resume_delay_sec"`.

## Splash open ad

```kotlin
import com.raydiex.ads.domain.core.AdMobManager

class SplashActivity : AppCompatActivity() {
    private val ads by lazy { AdMobManager.getInstance(application) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ads.setSplash(true)                       // no resume ad over the splash
        ads.appOpenAdLoader.loadAppOpenAd(this) { loaded ->
            if (loaded) ads.appOpenAdLoader.showAppOpenAdIfAvailable { _ -> goToHome() }
            else goToHome()
        }
    }

    override fun onDestroy() {
        ads.setSplash(false)                      // ALWAYS clear it
        super.onDestroy()
    }
}
```

- `loadAppOpenAd(context, listener)` reports `true` when an ad is ready — including one already
  loaded — and `false` for Premium / ads off, no network, waiting for consent, disabled
  placement or failure. Calls made during a load get that load's result.
- `showAppOpenAdIfAvailable(listener)` reports whether an ad was shown; continue either way. If the
  screen is no longer visible it reports `false` and keeps the ad.
- `isStartAdAvailable()` tells whether a splash ad is ready.
- Put a time limit on the splash (e.g. 8–10 s) so a slow load never traps the user.

Google advises showing the first app-open ad only after a user has opened the app a few times;
with the navigation flow use `second_launch_ads_from_launch` (`raydiex-admob-navigation`).

## Resume ads

Automatic once initialized. Control them with:

```kotlin
ads.setShouldShowResumeAd(false)   // before a permission prompt, share sheet, camera, payment…
ads.setShouldShowResumeAd(true)    // after it
```

Otherwise the user gets a resume ad when they come back from that system screen.

Also available: `loadResumeAd(context, listener)`, `showResumeAdIfAvailable(listener)`,
`destroyAds()`.

A resume ad legitimately does **not** show when: away less than `resume_delay_sec`, `setSplash(true)`
is active, the user is returning from the ad's own `AdActivity` (a full-screen ad just closed),
Premium / ads off, or `app_open_resume` disabled. Each is logged under `AppOpenAdLoader`.

## Verify on a device

```bash
adb logcat | grep -E "AppOpenAdLoader|AdsRemoteConfig"
```

- [ ] Splash: open ad shows, then the app continues; with no fill the app still continues
- [ ] Background, wait past `resume_delay_sec`, return → resume ad
- [ ] Return before the delay → no ad
- [ ] Leaving and re-entering the splash fires no resume ad
- [ ] Closing an interstitial or rewarded ad fires no resume ad
- [ ] Share sheet / permission prompt wrapped in `setShouldShowResumeAd` → no ad on return
- [ ] `setPremium(true)` → no app-open or resume ads

## Rules

1. **Always pair `setSplash(true)` with `setSplash(false)`.**
2. **Continue the splash whatever the callbacks report**, and cap the splash time.
3. **No interstitial instead of an app-open ad on app load** (AdMob policy).
4. **Pause resume ads around flows that leave the app briefly.**
5. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/9257395921`).
6. **Report what you could not verify.**
