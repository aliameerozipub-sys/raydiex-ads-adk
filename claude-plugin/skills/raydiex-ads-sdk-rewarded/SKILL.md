---
name: raydiex-ads-sdk-rewarded
description: "Add rewarded video and rewarded interstitial ads to an Android View/XML app using the Raydiex Ads SDK (com.raydiex:ads, package com.raydiex.ads.domain). Wires watch-to-earn / watch-to-unlock flows in the Activities and Fragments the user names, with the reward granted only on a completed view. Use when the user asks to add, implement or show rewarded ads / rewarded video / rewarded interstitial / watch an ad to unlock / earn coins, or to gate a feature behind a rewarded ad, with the Raydiex SDK. Not for modifying the SDK itself.\n"
---

# Raydiex Ads SDK — Rewarded (View/XML)

Adds rewarded ads to a View-based app using **`com.raydiex:ads`**
(`com.raydiex.ads.domain`). Two loaders with the same API:

- `ads.rewardedAdLoader` — rewarded **video** ad units
- `ads.rewardedInterstitialAdLoader` — rewarded **interstitial** ad units

Use the loader that matches the ad unit's format in AdMob; a unit of the other format is
rejected by Google.

## Prerequisites

`AdMobManager` initialized with Remote Config attached — the `raydiex-ads-integration`
skill; **do it first.**

## The callback contract — "earned", not "carry on"

`true` means **grant the reward**. It is not "you may proceed".

| Situation | Reports |
|---|---|
| Watched to completion, then closed | `true` |
| Closed early | `false` |
| Premium user, or ads disabled by Remote Config | `true` (nothing to watch) |
| **Placement disabled or point blocked** | **`true`** — the reward is granted free |
| No network, waiting for consent | `false` |
| No fill, load failure, timeout, failed to show | `false` |
| Screen no longer visible when the ad is ready | `false`, the ad is kept for the next call |
| `showAd` with nothing loaded | `false` |

**Grant the reward only on `true`.** Note the disabled-placement row: switching a rewarded
placement off in Remote Config gives the reward away. If that is not acceptable, keep the
placement enabled, or check `ads.isEnabled(placementKey)` and hide the "watch ad" button
when it is `false`.

## The placement methods

```kotlin
loadAdForPlacement(activity, placementKey, showDialog = false, dialogModel = LoadingDialogModel(),
                   point = null, onLoaded = null)

loadAndShowAdForPlacement(activity, placementKey, showDialog = true, dialogModel = LoadingDialogModel(),
                          timeoutMillis = 0L, point = null, onRewardEarned = null)

isAdLoadedForPlacement(placementKey, point = null)
isAdLoadingForPlacement(placementKey, point = null)
```

`loadAndShowAdForPlacement` is the default: it shows a ready ad, waits for one already
loading, or loads one behind the loading dialog.

```kotlin
import com.raydiex.ads.domain.core.AdMobManager
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

private val ads by lazy { AdMobManager.getInstance(application) }

binding.unlockButton.setOnClickListener {
    ads.rewardedAdLoader.loadAndShowAdForPlacement(
        activity = this,
        placementKey = AdPlacementKeys.ON_ACTION_REWARDED_VIDEO,
        point = "unlock_theme",
    ) { earned ->
        if (earned) unlockTheme()
        else toast("Watch the full ad to unlock this.")   // always explain
    }
}
```

## Prefetch, then show

```kotlin
ads.rewardedAdLoader.loadAdForPlacement(this, AdPlacementKeys.ON_ACTION_REWARDED_VIDEO, point = "shop") { ready ->
    binding.watchButton.isEnabled = ready
}
binding.watchButton.setOnClickListener {
    ads.rewardedAdLoader.showAd(this) { earned -> if (earned) grantCoins() }
}
```

`showAd(activity, onRewardEarned)` and `isAdLoaded()` use the **last ad unit loaded** on that
loader. With two placements on one screen, use `loadAndShowAdForPlacement` for each, or
`isAdLoadedForPlacement(key)` to check a specific one.

## Placement keys

```
premium_item_rewarded_video          on_action_rewarded_video          → rewardedAdLoader
premium_item_rewarded_interstitial   on_action_rewarded_interstitial   → rewardedInterstitialAdLoader
```

Each key must exist in **both** config blocks:

```json
"on_action_rewarded_video": { "enable": true, "adId": "ca-app-pub-…/…", "points": [] }
```

## The loading dialog

Shown by `loadAndShowAdForPlacement` by default. Customise with
`dialogModel = LoadingDialogModel(text = "Loading your reward…", lottieUrl = "https://…", cancelable = false)`
(`com.raydiex.ads.domain.model.LoadingDialogModel`). Keep `cancelable = false`.

## Behaviour to rely on

- **The reward is reported once, after the ad closes.**
- **Resume ads are suppressed while the ad is on screen.**
- **No pacing** — rewarded ignores the interstitial counter/time rules.
- **A late ad is kept**: if a load finishes after its timeout, the ad is kept for the next
  call for up to 55 minutes.
- **Premium needs no handling.**

## Verify on a device

```bash
adb logcat | grep -E "RewardedAdLoader|RewardedInterstitialAdLoader|AdsRemoteConfig"
```

- [ ] Tap → loading dialog → ad → dialog gone
- [ ] **Watch to completion → reward granted exactly once** ("The user earned the reward")
- [ ] **Close early → no reward**, with an explanation shown
- [ ] Repeated taps → one ad per tap, no double reward
- [ ] Failure / no fill → dialog clears and the user sees why
- [ ] `setPremium(true)` → no ad, reward granted
- [ ] Closing the ad → no app-open/resume ad behind it

## Rules

1. **Grant the reward only on `true`.**
2. **Never copy an interstitial callback** into a rewarded one.
3. **Always tell the user why** when `earned` is `false`.
4. **Use the loader matching the ad unit format** (video vs rewarded interstitial).
5. **Remember a disabled placement grants the reward** — hide the button if that matters.
6. **Never hard-code an ad unit ID; never invent a placement key.**
7. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/5224354917` rewarded,
   `…/5354046379` rewarded interstitial).
8. **Report what you could not verify** — the earned / not-earned split needs a real device.
