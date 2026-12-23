---
name: raydiex-nextgen-compose-app-open-ads
description: "Add app-open (splash) and automatic resume ads to a Jetpack Compose app with the Raydiex Ads SDK Compose module (com.raydiex:ads-compose). Covers the splash open ad with SplashAdsEffect, resume ads when the user returns from the background, and PauseResumeAdsEffect around camera, share sheets and payments. Use when the user asks to add app-open ads / splash ads / resume ads in a Compose project. Not for View/XML apps and not for modifying the SDK.\n"
---

# Raydiex NextGen Compose Ads — App Open & Resume

- **App open (`app_open`)** — shown by the app on the splash.
- **Resume (`app_open_resume`)** — shown **automatically** when the user returns after at least
  `resume_delay_sec` in the background. The SDK loads it when the app goes to the background.

## Prerequisites

Setup from `raydiex-nextgen-compose-ads-integration`. Both keys need `"enable": true` and an
`adId` in **both** config blocks, plus `"resume_delay_sec"`.

## Splash

```kotlin
import com.raydiex.ads.compose.SplashAdsEffect
import com.raydiex.ads.compose.currentActivity
import com.raydiex.ads.compose.rememberAdMobManager

@Composable
fun SplashScreen(onContinue: () -> Unit) {
    SplashAdsEffect()                         // no resume ad over the splash; cleared on leave
    val ads = rememberAdMobManager()
    val activity = currentActivity()
    var done by remember { mutableStateOf(false) }
    fun finish() { if (!done) { done = true; onContinue() } }

    LaunchedEffect(activity) {
        val act = activity ?: return@LaunchedEffect finish()
        ads.appOpenAdLoader.loadAppOpenAd(act) { loaded ->
            if (loaded) ads.appOpenAdLoader.showAppOpenAdIfAvailable { _ -> finish() } else finish()
        }
    }
    LaunchedEffect(Unit) { delay(10_000); finish() }   // never trap the user

    // splash UI…
}
```

- `loadAppOpenAd` reports `true` when an ad is ready (already loaded counts); `false` for Premium /
  ads off, no network, waiting for consent, disabled placement or failure.
- `showAppOpenAdIfAvailable` reports whether one was shown — continue either way. If the Activity is no
  longer visible it reports `false` and keeps the ad.
- Google advises the first app-open ad only after a few launches (`second_launch_ads_from_launch`
  in `raydiex-nextgen-compose-navigation`).

## Resume ads

Automatic. Turn them off around flows that leave the app for a moment:

```kotlin
@Composable
fun CameraScreen() {
    PauseResumeAdsEffect()                    // off while this screen is shown, back on when it leaves
    …
}

// or conditionally
PauseResumeAdsEffect(paused = isPickingPhoto)
```

Imperative equivalents: `ads.setShouldShowResumeAd(false/true)`; also `loadResumeAd`,
`showResumeAdIfAvailable`, `destroyAds()`.

A resume ad does **not** show when: away less than `resume_delay_sec`, the splash effect is active,
the user returns from the ad's own `AdActivity`, Premium / ads off, or `app_open_resume` disabled.
Each is logged under `AppOpenAdLoader`.

## Verify on a device

```bash
adb logcat | grep -E "AppOpenAdLoader|AdsRemoteConfig"
```

- [ ] Splash: open ad, then the app continues; with no fill it still continues within 10 s
- [ ] Background past `resume_delay_sec`, return → resume ad; sooner → none
- [ ] No resume ad over the splash, or after closing an interstitial/rewarded ad
- [ ] Camera / share sheet behind `PauseResumeAdsEffect` → no ad on return
- [ ] `setPremium(true)` → no app-open or resume ads

## Rules

1. **Use `SplashAdsEffect()` on the splash** (it clears itself).
2. **Continue whatever the callbacks report; cap the splash time.**
3. **No interstitial instead of an app-open ad on app load.**
4. **Use test ad unit IDs** (`ca-app-pub-3940256099942544/9257395921`).
5. **Report what you could not verify.**
