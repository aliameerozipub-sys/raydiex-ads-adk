---
name: raydiex-ads-sdk-interstitial
description: "Add interstitial ads to an Android View/XML app using the Raydiex Ads SDK (com.raydiex:ads, package com.raydiex.ads.domain) at the spots the user names — between screens, on a button, on back-press — with preloading, pacing and Remote Config placements. Use when the user asks to add, implement or show interstitial ads / full-screen ads between screens / an ad on a button tap / an ad every N actions, in an XML Activity or Fragment with the Raydiex SDK. Not for Jetpack Compose apps and not for modifying the SDK.\n"
---

# Raydiex Ads SDK — Interstitial (View/XML)

Places interstitial ads with `ads.interstitialAdLoader` from **`com.raydiex:ads`**.

## Prerequisites

The SDK set up and initialized with your ad JSON — `raydiex-ads-integration`. **Do it first.**

## Pick the placement key and a point

```
splash_interstitial   internal_app_interstitial   language_interstitial
onboarding_interstitial   premium_close_interstitial
backpress_interstitial    resume_app_interstitial
```

Pick the key that matches the spot; `internal_app_interstitial` is the catch-all — use it and say
so rather than inventing a key. Each key needs `"enable": true` and an `adId` in **both** config
blocks. Give every call site its own `point` token (`"open_detail"`, `"settings"`): listing a
token in the placement's `points` array blocks that one spot.

## Pick the method

| Method | Behaviour | Use for |
|---|---|---|
| `loadAdForPlacement(placementKey, point, onSuccessListener)` | preload; refills itself | warm early (previous screen) |
| `showAdForPlacement(activity, placementKey, showDialog, dialogTimeout, dialogModel, point, …)` | show a preloaded ad (loads one if none); stops the refill | one-off spots |
| `showAndLoadAdForPlacement(activity, placementKey, showDialog, dialogModel, timeOut, point, …)` | show now and keep the next one loading | repeated spots |
| `showAdWithTimeAndCounterForPlacement(activity, placementKey, showDialog, dialogTimeout, dialogModel, showForcefully, point, …)` | like above, only when pacing allows | frequent actions |
| `loadAndShowAdForPlacement(activity, placementKey, showDialog = true, dialogTimeout, dialogModel, timeoutMillis, point, onSuccessListener, onAdLoadedListener)` | load then show behind a loading dialog | a tap with nothing warm |

Also: `isAdLoadedForPlacement(placementKey, point)`, `resetFrequencyCap()`.

**Pacing** (`interstitial_count`, `interstitial_delay_min_sec`, `interstitial_delay_max_sec`)
applies **only** to `showAdWithTimeAndCounterForPlacement`: an ad shows when (count reached AND
min time passed) OR max time passed. `showForcefully = true` bypasses it.

## Example

```kotlin
import com.raydiex.ads.domain.core.AdMobManager
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

private val ads by lazy { AdMobManager.getInstance(application) }

// Previous screen: warm it.
ads.interstitialAdLoader.loadAdForPlacement(AdPlacementKeys.INTERNAL_APP_INTERSTITIAL, point = "open_detail")

// At the spot.
binding.openButton.setOnClickListener {
    ads.interstitialAdLoader.showAdWithTimeAndCounterForPlacement(
        activity = this,
        placementKey = AdPlacementKeys.INTERNAL_APP_INTERSTITIAL,
        showDialog = true,
        dialogTimeout = 1000,
        point = "open_detail",
    ) { _ ->
        openDetail()          // ALWAYS continue, whatever the value
    }
}
```

Back-press with an ad:

```kotlin
onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
    override fun handleOnBackPressed() {
        ads.interstitialAdLoader.showAdForPlacement(
            this@DetailActivity, AdPlacementKeys.BACKPRESS_INTERSTITIAL, point = "detail_back",
        ) { _ -> finish() }
    }
})
```

## The callback contract

`true` after the ad is dismissed, for Premium / ads switched off by Remote Config, and for a
disabled or blocked placement. `false` for no network, waiting for consent, blocked by pacing, a
failed load/show, or when the screen is no longer visible once the ad is ready (the ad is kept for the
next call). Two quick `loadAndShow…` calls share one ad; each gets its callback when the ad closes. **Continue the user's flow in the callback whatever the value** — never gate
navigation on an ad.

`LoadingDialogModel(text, lottieUrl, cancelable = false, …)`
(`com.raydiex.ads.domain.model.LoadingDialogModel`) customises the loading dialog.

## AdMob policy

No interstitial on app load (right after the splash) or on app exit — use an app-open ad there
(`raydiex-ads-sdk-app-open`). Interstitials between two screens or after a user action are fine.
Do not show one in the middle of a task the user is doing.

## Verify on a device

```bash
adb logcat | grep -E "InterstitialAdLoader|AdsRemoteConfig|AdPoints"
```

- [ ] An ad appears at each named spot and the flow continues after closing it
- [ ] Repeated spots: pacing holds back ads as configured
- [ ] Airplane mode → no ad, flow still continues
- [ ] `setPremium(true)` → no ad, flow continues
- [ ] Add the `point` to `points`, republish → that spot goes quiet
- [ ] Double tap → one ad, the action runs once per call
- [ ] Press Home while it loads → no ad over the launcher, the next call shows it
- [ ] Closing the ad does not trigger a resume ad behind it

## Rules

1. **Never block a user flow on an ad** — every callback path continues.
2. **Never hard-code an ad unit ID; never invent a placement key.**
3. **No interstitial on app load or exit.**
4. **Use `showAdWithTimeAndCounterForPlacement` for frequent actions** so pacing applies.
5. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/1033173712`).
6. **Report what you could not verify.**
