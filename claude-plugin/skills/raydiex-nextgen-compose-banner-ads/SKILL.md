---
name: raydiex-nextgen-compose-banner-ads
description: "Add banner ads to a Jetpack Compose app with the Raydiex Ads SDK Compose module (com.raydiex:ads-compose, package com.raydiex.ads.compose). Places adaptive, medium-rectangle and collapsible banners with the BannerAd composable on the screens and positions the user names, from Firebase Remote Config placements. Use when the user asks to add, implement or show banner ads / adaptive banner / MREC / rectangle / collapsible banner / bottom banner in a Compose screen. Not for View/XML apps and not for modifying the SDK.\n"
---

# Raydiex NextGen Compose Ads — Banners

Banners are **declarative**: `BannerAd` loads when it enters the composition and takes no space
when nothing is shown.

## Prerequisites

Setup from `raydiex-nextgen-compose-ads-integration` (dependency, manifest, JSON, init). **Do it
first** — a banner before initialization shows nothing.

## The call

```kotlin
import com.raydiex.ads.compose.BannerAd
import com.raydiex.ads.domain.ads.type.BannerType
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

BannerAd(
    placementKey = AdPlacementKeys.HOME_BANNER,
    modifier = Modifier,
    type = BannerType.ADAPTIVE,           // ADAPTIVE | MEDIUM_REC | COLLAPSABLE
    point = "home",                       // call-site token for Remote Config's points block-list
    collapsibleAtTop = false,             // COLLAPSABLE only: true when anchored at the top
    sizeType = BannerAdSizeType.LARGE_ANCHORED,   // or ANCHORED_ADAPTIVE / INLINE_ADAPTIVE
    inlineMaxHeightDp = 60,
    timeoutMillis = 0L,
    placeholder = { AdPlaceholder(60.dp) },       // default; null = nothing while loading
    onLoaded = { loaded -> },
)
```

Spelling: the enum is **`COLLAPSABLE`**, the placement key is **`COLLAPSIBLE_BANNER`** — both
correct as written. `BannerAdSizeType` is in `com.raydiex.ads.domain.ads.type`.

| User says | `type` |
|---|---|
| banner, adaptive, bottom, anchored | `BannerType.ADAPTIVE` (default) |
| rectangle, MREC, in-content | `BannerType.MEDIUM_REC` (300×250) |
| collapsible, expandable | `BannerType.COLLAPSABLE` — at a screen edge, one per screen |

## Placement keys

```
splash_banner   language_banner   onboarding_banner   home_banner
internal_app_banner   collapsible_banner   list_items_banner   exit_app_banner
```

`internal_app_banner` is the catch-all. Each key used needs an entry in **both** config blocks.

## Patterns

```kotlin
// Bottom of a screen
Scaffold(bottomBar = { BannerAd(AdPlacementKeys.HOME_BANNER, point = "home") }) { padding -> … }

// In content
Column {
    Header()
    BannerAd(AdPlacementKeys.INTERNAL_APP_BANNER, type = BannerType.MEDIUM_REC, point = "article")
    Body()
}

// Collapsible at the bottom
Scaffold(bottomBar = {
    BannerAd(AdPlacementKeys.COLLAPSIBLE_BANNER, type = BannerType.COLLAPSABLE, point = "home")
}) { … }

// LazyColumn: its own item, every 10+ rows
LazyColumn {
    items(rows) { Row(it) }
    item { BannerAd(AdPlacementKeys.LIST_ITEMS_BANNER, type = BannerType.MEDIUM_REC, point = "feed") }
}
```

## Behaviour

- **`onLoaded`**: `true` when a banner is shown, and for Premium / ads off (nothing shown);
  `false` for a disabled or blocked placement, no network, waiting for consent, timeout or no fill.
  In every no-ad case the slot collapses to zero height.
- **Cache**: a loaded banner is kept for 4 hours for this Activity and reused when the composable
  re-enters (navigation back, scrolling). It is destroyed with the Activity.
- **One slot per ad unit at a time**: two visible `BannerAd`s with the same ad unit on one
  Activity share one banner — the second takes it. Use different placements.
- **Rotation** recreates the Activity and loads a fresh banner.
- **Premium needs no handling** — no `if (!isPremium)` around it.
- Previews (`@Preview`) show only the placeholder.

## Verify on a device

```bash
adb logcat | grep -E "BannerAdLoader|AdsRemoteConfig|AdPoints"
```

- [ ] Each banner logs loaded / "Showing cached"
- [ ] Adaptive fills the width; MREC is 300×250; collapsible expands from its edge
- [ ] Navigate away and back → reused, no duplicate
- [ ] No fill / airplane mode → no blank gap
- [ ] `setPremium(true)` → banners gone, no gap
- [ ] Add the `point` to `points`, republish → that spot goes quiet

## Rules

1. **Never hard-code an ad unit ID; never invent a placement key.**
2. **Collapsible only at a screen edge**, one per screen.
3. **In a `LazyColumn`, a banner is its own `item {}`.**
4. **No premium or visibility checks around `BannerAd`.**
5. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/9214589741`).
6. **Report what you could not verify.**
