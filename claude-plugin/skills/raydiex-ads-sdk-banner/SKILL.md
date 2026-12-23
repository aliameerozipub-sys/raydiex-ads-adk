---
name: raydiex-ads-sdk-banner
description: "Add banner ads to an Android View/XML app using the Raydiex Ads SDK (com.raydiex:ads, package com.raydiex.ads.domain). Places adaptive, medium-rectangle and collapsible banners in the Activities, Fragments and positions the user names, resolved from Firebase Remote Config placements. Use when the user asks to add, implement or show banner ads / adaptive banner / rectangular banner / MREC / collapsible banner / bottom banner in an XML Activity or Fragment with the Raydiex SDK. Not for modifying the SDK itself.\n"
---

# Raydiex Ads SDK — Banners (View/XML)

Places banner ads in a View-based app using **`com.raydiex:ads`**
(`com.raydiex.ads.domain`).

Banners are **imperative**: you supply a `FrameLayout`, call one method, and the SDK
loads, sizes and inserts the ad. You never touch `AdView` directly.

## Prerequisites

`AdMobManager` initialized with Remote Config attached — that is the
`raydiex-ads-integration` skill; **do it first if it is not wired.** The app also needs
`implementation("com.facebook.shimmer:shimmer:0.5.0")`, because the banner API takes a
`ShimmerFrameLayout`.

## Step 1 — Container in the layout

```xml
<com.facebook.shimmer.ShimmerFrameLayout
    android:id="@+id/shimmer"
    android:layout_width="match_parent"
    android:layout_height="wrap_content">
    <include layout="@layout/shimmer_native_banner" />
</com.facebook.shimmer.ShimmerFrameLayout>

<FrameLayout
    android:id="@+id/adFrame"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

The shimmer is optional — the SDK shows it while loading and hides it on success **or**
failure. Use `wrap_content` on both; the SDK collapses the container when there is nothing
to show.

## Step 2 — One call per banner

```kotlin
import com.raydiex.ads.domain.core.AdMobManager
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

private val ads by lazy { AdMobManager.getInstance(application) }

ads.bannerAdLoader.showAdaptiveBannerForPlacement(
    activity = this,
    shimmerFrameLayout = binding.shimmer,
    frameLayout = binding.adFrame,
    placementKey = AdPlacementKeys.HOME_BANNER,
    point = "home",
)
```

## The three types

| User says | Method | Renders |
|---|---|---|
| banner, adaptive, bottom, anchored | `showAdaptiveBannerForPlacement` | anchored adaptive, screen width |
| rectangle, MREC, in-content | `showMemRecBannerForPlacement` | fixed 300×250 |
| collapsible, expandable | `showCollapsableBannerForPlacement` | anchored banner that expands |

Default to **adaptive** when the user just says "banner".

Signatures — the **parameter order differs** (shimmer and frame are swapped). Always use
named arguments:

```kotlin
showAdaptiveBannerForPlacement(
    activity, shimmerFrameLayout?, frameLayout, placementKey,
    timeoutMillis = 0L, point = null,
    adSizeType = BannerAdSizeType.LARGE_ANCHORED, inlineMaxHeightDp = 60, onAdLoaded = null)

showMemRecBannerForPlacement(
    activity, frameLayout, shimmerFrameLayout?, placementKey,
    timeoutMillis = 0L, point = null, onAdLoaded = null)

showCollapsableBannerForPlacement(
    activity, frameLayout, shimmerFrameLayout?, placementKey, isTop,
    timeoutMillis = 0L, point = null,
    adSizeType = BannerAdSizeType.LARGE_ANCHORED, inlineMaxHeightDp = 60, onAdLoaded = null)
```

`adSizeType` (`com.raydiex.ads.domain.ads.type.BannerAdSizeType`): `LARGE_ANCHORED`
(default), `ANCHORED_ADAPTIVE`, `INLINE_ADAPTIVE` (with `inlineMaxHeightDp`; for in-content
banners). Collapsible needs an anchored size; `INLINE_ADAPTIVE` is switched to
`LARGE_ANCHORED`.

**Collapsible takes `isTop`** — `false` for a bottom banner (usual), `true` at the top.
One collapsible per screen, at an edge.

Also available:

```kotlin
ads.bannerAdLoader.isAdLoadedForPlacement(placementKey, point)
ads.bannerAdLoader.destroyForPlacement(placementKey)
ads.bannerAdLoader.destroy()             // all banners
```

Raw-ID variants (`showAdaptiveBanner`, …) exist — do not use them; they need a hard-coded
ad unit ID.

## Placement keys

```
splash_banner   language_banner   onboarding_banner   home_banner
internal_app_banner   collapsible_banner   list_items_banner   exit_app_banner
```

`internal_app_banner` is the catch-all for ordinary inner screens. Note the spelling: the
**method** is `Collapsable`, the **key** is `COLLAPSIBLE_BANNER` — both are correct as written.

Every key used must exist in **both** config blocks:

```json
"home_banner": { "enable": true, "adId": "ca-app-pub-…/…", "points": [] }
```

Give each call site a distinct `point` so it can be blocked on its own.

## Behaviour to rely on

- **Callback:** `true` when the banner loaded (or was shown from cache) and also for
  Premium / ads disabled by Remote Config (container hidden); `false` for a disabled or
  blocked placement, no network, waiting for consent, timeout or no fill. In every non-ad
  case the shimmer is hidden and the `FrameLayout` set to `GONE`.
- **Cache:** a loaded banner is cached per ad unit for 4 hours. Showing the same unit again
  **on the same screen** reuses it; another screen loads its own.
- **Automatic cleanup:** each banner belongs to the screen that created it and is destroyed
  when that screen is destroyed. No leak if you forget teardown.
- **Premium needs no handling** — do not wrap calls in `if (!isPremium)`.
- **Refresh** follows the ad unit's refresh setting in AdMob.

## Teardown (optional)

Banners of a destroyed screen are released automatically. Call
`destroyForPlacement(key)` only to remove a banner from a screen that stays open.

## Lists and RecyclerView

Use `LIST_ITEMS_BANNER` as a **distinct view type** every 10+ items. Never call a show
method from `onBindViewHolder` on every bind.

## Verify on a device

```bash
adb logcat | grep -E "BannerAdLoader|AdsRemoteConfig|AdPoints"
```

- [ ] Each banner logs "loaded successfully" or "Showing cached"
- [ ] Adaptive fills the width; MREC renders 300×250
- [ ] Collapsible expands away from its edge (`isTop` correct)
- [ ] Shimmer disappears on success and failure; no empty gap on no-fill
- [ ] Re-enter the screen → served from cache
- [ ] Rotate → banner correct, no duplicate
- [ ] `setPremium(true)` → banners gone, no gap
- [ ] Add the `point` to `points`, republish → that spot goes quiet

## Rules

1. **Never hard-code an ad unit ID** — always `…ForPlacement`.
2. **Never invent a placement key.**
3. **Use named arguments** (shimmer/frame order differs).
4. **Set `isTop` to match the collapsible banner's edge.**
5. **Container height `wrap_content`**, never fixed.
6. **No premium or visibility checks around banner calls.**
7. **Never show from `onBindViewHolder`.**
8. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/…`).
9. **Report what you could not verify.**
