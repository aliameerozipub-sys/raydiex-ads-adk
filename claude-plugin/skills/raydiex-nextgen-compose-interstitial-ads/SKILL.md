---
name: raydiex-nextgen-compose-interstitial-ads
description: "Add interstitial ads to a Jetpack Compose app with the Raydiex Ads SDK Compose module (com.raydiex:ads-compose) at the spots the user names — between screens, on a button, on back-press — with preloading, pacing and Remote Config placements. Use when the user asks to add, implement or show interstitial ads / full-screen ads between screens / an ad on a button tap / an ad every N actions in a Compose screen. Not for View/XML apps and not for modifying the SDK.\n"
---

# Raydiex NextGen Compose Ads — Interstitial

Interstitials are imperative: call `ads.interstitialAdLoader` from an event handler with the
Activity from `currentActivity()`. The SDK shows its own loading dialog; no Compose overlay is
needed.

## Prerequisites

Setup from `raydiex-nextgen-compose-ads-integration`. **Do it first.**

## The call

```kotlin
import com.raydiex.ads.compose.currentActivity
import com.raydiex.ads.compose.rememberAdMobManager
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

@Composable
fun HomeScreen(navController: NavController) {
    val ads = rememberAdMobManager()
    val activity = currentActivity()

    // Warm one while this screen is shown.
    LaunchedEffect(Unit) {
        ads.interstitialAdLoader.loadAdForPlacement(AdPlacementKeys.INTERNAL_APP_INTERSTITIAL, point = "open_detail")
    }

    Button(onClick = {
        val act = activity ?: return@Button navController.navigate("detail")
        ads.interstitialAdLoader.showAdWithTimeAndCounterForPlacement(
            activity = act,
            placementKey = AdPlacementKeys.INTERNAL_APP_INTERSTITIAL,
            showDialog = true,
            dialogTimeout = 1000,
            point = "open_detail",
        ) { _ -> navController.navigate("detail") }   // ALWAYS continue
    }) { Text("Open") }
}
```

Back-press:

```kotlin
BackHandler {
    val act = activity ?: return@BackHandler onBack()
    ads.interstitialAdLoader.showAdForPlacement(act, AdPlacementKeys.BACKPRESS_INTERSTITIAL, point = "detail_back") { _ -> onBack() }
}
```

## Methods

| Method | Behaviour | Use for |
|---|---|---|
| `loadAdForPlacement(placementKey, point, onSuccessListener)` | preload; refills itself | warm early |
| `showAdForPlacement(activity, placementKey, showDialog, dialogTimeout, dialogModel, point, …)` | show a preloaded ad (loads one if none); stops the refill | one-off spots |
| `showAndLoadAdForPlacement(activity, placementKey, showDialog, dialogModel, timeOut, point, …)` | show and keep the next one loading | repeated spots |
| `showAdWithTimeAndCounterForPlacement(activity, placementKey, showDialog, dialogTimeout, dialogModel, showForcefully, point, …)` | like above, only when pacing allows | frequent actions |
| `loadAndShowAdForPlacement(activity, placementKey, showDialog = true, dialogTimeout, dialogModel, timeoutMillis, point, onSuccessListener, onAdLoadedListener)` | load then show behind the dialog | a tap with nothing warm |

**Pacing** (`interstitial_count`, `interstitial_delay_min_sec`, `_max_sec`) applies **only** to
`showAdWithTimeAndCounterForPlacement`; `showForcefully = true` bypasses it.

## Placement keys

```
splash_interstitial   internal_app_interstitial   language_interstitial
onboarding_interstitial   premium_close_interstitial
backpress_interstitial    resume_app_interstitial
```

`internal_app_interstitial` is the catch-all. Each key needs an entry in **both** config blocks.
Give each call site its own `point`.

## The callback contract

`true` after the ad closes, for Premium / ads off, and for a disabled or blocked placement;
`false` for no network, waiting for consent, held back by pacing, a failed load/show, or when the Activity
is no longer visible once the ad is ready (the ad is kept for the next call). **Continue whatever the
value** — never gate navigation on an ad. Navigate in the callback, not before the
call.

## AdMob policy

No interstitial on app load (right after the splash) or on exit — app-open ads there
(`raydiex-nextgen-compose-app-open-ads`). Between screens and after actions is fine.

## Verify on a device

```bash
adb logcat | grep -E "InterstitialAdLoader|AdsRemoteConfig|AdPoints"
```

- [ ] Ad at each named spot; navigation continues after closing it
- [ ] Pacing holds back repeated ads as configured
- [ ] Airplane mode / `setPremium(true)` → no ad, navigation continues
- [ ] Add the `point` to `points`, republish → that spot goes quiet
- [ ] Double tap → one ad; guard the navigation, since each call gets its callback
- [ ] Rotate during the loading dialog → no crash

## Rules

1. **Never block a user flow on an ad.**
2. **Never hard-code an ad unit ID; never invent a placement key.**
3. **No interstitial on app load or exit.**
4. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/1033173712`).
5. **Report what you could not verify.**
