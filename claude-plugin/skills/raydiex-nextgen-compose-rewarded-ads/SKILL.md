---
name: raydiex-nextgen-compose-rewarded-ads
description: "Add rewarded video and rewarded interstitial ads to a Jetpack Compose app with the Raydiex Ads SDK Compose module (com.raydiex:ads-compose). Wires watch-to-earn / watch-to-unlock flows at the spots the user names, with the reward granted only on a completed view. Use when the user asks to add, implement or show rewarded ads / rewarded video / rewarded interstitial / watch an ad to unlock / earn coins in a Compose screen. Not for View/XML apps and not for modifying the SDK.\n"
---

# Raydiex NextGen Compose Ads — Rewarded

Two loaders with the same API, called from an event handler with `currentActivity()`:

- `ads.rewardedAdLoader` — rewarded **video** ad units
- `ads.rewardedInterstitialAdLoader` — rewarded **interstitial** ad units

Use the loader that matches the ad unit's format in AdMob. The SDK shows its own loading dialog.

## Prerequisites

Setup from `raydiex-nextgen-compose-ads-integration`. **Do it first.**

## The callback contract — "earned", not "carry on"

| Situation | Reports |
|---|---|
| Watched to completion, then closed | `true` |
| Closed early | `false` |
| Premium / ads off by Remote Config | `true` |
| **Placement disabled or point blocked** | **`true`** — the reward is granted free |
| No network, waiting for consent, no fill, failure, timeout | `false` |
| Activity no longer visible when the ad is ready | `false`, the ad is kept for the next call |

**Grant the reward only on `true`.** Because a disabled placement grants the reward, hide the
"watch ad" button with `ads.isEnabled(placementKey)` if that must not happen.

## The call

```kotlin
import com.raydiex.ads.compose.currentActivity
import com.raydiex.ads.compose.rememberAdMobManager
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

@Composable
fun UnlockButton(onUnlocked: () -> Unit, onMessage: (String) -> Unit) {
    val ads = rememberAdMobManager()
    val activity = currentActivity()
    Button(onClick = {
        val act = activity ?: return@Button
        ads.rewardedAdLoader.loadAndShowAdForPlacement(
            activity = act,
            placementKey = AdPlacementKeys.ON_ACTION_REWARDED_VIDEO,
            point = "unlock_theme",
        ) { earned ->
            if (earned) onUnlocked()
            else onMessage("Watch the full ad to unlock this.")   // always explain
        }
    }) { Text("Watch ad to unlock") }
}
```

## Methods

```kotlin
loadAdForPlacement(activity, placementKey, showDialog = false, dialogModel = LoadingDialogModel(), point = null, onLoaded = null)
loadAndShowAdForPlacement(activity, placementKey, showDialog = true, dialogModel = LoadingDialogModel(), timeoutMillis = 0L, point = null, onRewardEarned = null)
showAd(activity, onRewardEarned)        // the last ad unit loaded on that loader
isAdLoadedForPlacement(placementKey, point)
isAdLoadingForPlacement(placementKey, point)
```

Prefetch, then enable the button:

```kotlin
var ready by remember { mutableStateOf(false) }
LaunchedEffect(activity) {
    activity?.let { ads.rewardedAdLoader.loadAdForPlacement(it, AdPlacementKeys.ON_ACTION_REWARDED_VIDEO, point = "shop") { ok -> ready = ok } }
}
Button(enabled = ready, onClick = { activity?.let { ads.rewardedAdLoader.showAd(it) { earned -> if (earned) grantCoins() } } }) { Text("Watch") }
```

`LoadingDialogModel(text, lottieUrl, cancelable = false)` customises the dialog.

## Placement keys

```
premium_item_rewarded_video          on_action_rewarded_video          → rewardedAdLoader
premium_item_rewarded_interstitial   on_action_rewarded_interstitial   → rewardedInterstitialAdLoader
```

Each key needs an entry in **both** config blocks.

## Behaviour

- Reported **once, after the ad closes**.
- Resume ads are suppressed while it is on screen.
- No pacing.
- A load that finishes after its timeout is kept for the next call for up to 55 minutes.
- Premium needs no handling.

## Verify on a device

- [ ] Tap → dialog → ad → back in the app
- [ ] **Watch to completion → reward granted exactly once**
- [ ] **Close early → no reward**, explanation shown
- [ ] Repeated taps → one ad per tap, no double reward
- [ ] Failure / no fill → the user sees why
- [ ] Closing the ad fires no resume ad

## Rules

1. **Grant the reward only on `true`.**
2. **Always tell the user why** when it is `false`.
3. **Use the loader matching the ad unit format.**
4. **A disabled placement grants the reward** — hide the button if that matters.
5. **Never hard-code an ad unit ID; never invent a placement key.**
6. **Use test ad unit IDs** (`ca-app-pub-3940256099942544/5224354917` video, `…/5354046379` rewarded interstitial).
7. **Report what you could not verify.**
