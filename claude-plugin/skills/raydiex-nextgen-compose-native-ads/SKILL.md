---
name: raydiex-nextgen-compose-native-ads
description: "Add native ads to a Jetpack Compose app with the Raydiex Ads SDK Compose module (com.raydiex:ads-compose, package com.raydiex.ads.compose). Places the ready-styled NativeAdCard or a NativeAd with a bundled or custom XML template on the screens the user names, coloured from Firebase Remote Config per light/dark theme. Use when the user asks to add, implement or show native ads / native ad card / custom native layout / full-screen native in a Compose screen, or to style native ad colours. Not for View/XML apps and not for modifying the SDK.\n"
---

# Raydiex NextGen Compose Ads — Native

Native ads are **declarative**: the composable loads when it enters the composition and takes no
space when nothing is shown. The ad itself is drawn from an **XML template** (a Next-Gen
`NativeAdView`) inside the composable, so impressions and clicks are registered by Google's SDK
exactly as in a View app — no Compose slot wiring is needed.

## Prerequisites

Setup from `raydiex-nextgen-compose-ads-integration`. **Do it first.**

## Default: `NativeAdCard`

```kotlin
import com.raydiex.ads.compose.NativeAdCard
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

NativeAdCard(
    placementKey = AdPlacementKeys.HOME_NATIVE,
    modifier = Modifier,
    point = "home",
    showMedia = true,          // false = compact template, no media
    isDarkTheme = null,        // null = follow the system; pass the app theme's choice if selectable
    placeholder = { AdPlaceholder(300.dp) },   // default; null = nothing while loading
    onLoaded = { shown -> },
)
```

## Other templates or your own layout: `NativeAd`

```kotlin
import com.raydiex.ads.compose.NativeAd
import com.raydiex.ads.compose.NativeAdTemplate

NativeAd(
    placementKey = AdPlacementKeys.INTERNAL_APP_NATIVE,
    layout = NativeAdTemplate.BANNER.layout,      // SMALL | LARGE | BANNER | FULL_SCREEN, or R.layout.my_native
    point = "settings",
    isDarkTheme = LocalIsDarkTheme.current,
    startVideoMuted = true,
    timeoutMillis = 0L,
) {
    // NativeAdBuilder.Builder settings — which assets to show
    setShowMedia(false)
    setIconEnabled(true)
    setShowBody(true)
    setShowRating(true)
}
```

Builder settings: `setShowMedia setIconEnabled setShowHeadline setShowBody setShowCallToAction
setShowAdvertiser setShowRating setShowPrice setShowStore`; headline and CTA are on by default.

**Your own layout**: an XML file whose root is
`com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView` (Next-Gen, not
`com.google.android.gms…`), using these ids:

| id | |
|---|---|
| `ad_media` (Next-Gen `MediaView`) | **required** — without it the ad never registers; hide it when unused |
| `ad_headline`, `ad_body`, `ad_advertiser`, `ad_price`, `ad_store` | `TextView` |
| `ad_call_to_action` | `Button` / `TextView` |
| `ad_app_icon` | `ImageView` |
| `ad_stars` | `RatingBar` |
| `clAd` | card background |
| `ad_label` | the "Ad" badge (required by AdMob policy) |

AdChoices is drawn by Google's SDK itself.

## Colours come from Remote Config

`native_ad_design` holds `light` and `dark` colour sets (plus per-placement `overrides`):
`background_color`, `heading_color`, `description_color`, `cta_button_color`, `cta_text_color`,
`corner_radius_dp`, `ad_label_background_color`, `ad_label_stroke_color`, `ad_label_text_color`.
Write colours as `#RRGGBB` or `#AARRGGBB`; a malformed one falls back to the SDK default.
`isDarkTheme` picks the set (and the template's night resources). Builder colour setters
(`setAdBgColor`, `setCtaBgColor`, … radii in **px**) override Remote Config — use them only for a
deliberately fixed look.

## Placement keys

```
splash_native   language_native   onboarding_native   home_native
internal_app_native   exit_app_native   list_items_native   full_screen_native
```

`internal_app_native` is the catch-all. Each key needs an entry in **both** config blocks.

## Patterns

```kotlin
Column { Header(); NativeAdCard(AdPlacementKeys.HOME_NATIVE, point = "home"); Body() }

LazyColumn {
    items(rows) { Row(it) }
    item { NativeAdCard(AdPlacementKeys.LIST_ITEMS_NATIVE, point = "feed", showMedia = false) }
}

// Full screen
NativeAd(AdPlacementKeys.FULL_SCREEN_NATIVE, Modifier.fillMaxSize(), layout = NativeAdTemplate.FULL_SCREEN.layout)
```

## Behaviour

- **`onLoaded`**: `true` when an ad is shown; `false` for Premium / ads off, no network, waiting
  for consent, disabled or blocked placement, no fill. The slot collapses in every no-ad case.
- **Cache**: one ad per ad unit, kept up to 1 hour, reused when the composable re-enters.
- **Refresh**: after `native_ad_refresh_time` seconds, the **next** time a slot for that ad unit
  enters the composition loads a replacement. There is no timer while it stays on screen.
- **One NativeAd shows in one place**: two slots of the same ad unit at once share one ad.
- **Video starts muted** by default.
- **Premium needs no handling.** Previews show only the placeholder.

## Verify on a device

```bash
adb logcat | grep -E "NativeAdLoader|AdsRemoteConfig|AdPoints"
```

- [ ] "Native ad preloaded successfully" / "Showing cached native ad"
- [ ] No "Error populating ad view" (missing `ad_media`) and no "Ignoring malformed colour"
- [ ] Colours match the JSON for the active theme; switching the app theme follows it
- [ ] Tap the CTA → the ad opens; "Ad" badge and AdChoices visible
- [ ] `setPremium(true)` → no ad, no gap
- [ ] Add the `point` to `points`, republish → that spot goes quiet

## Rules

1. **Never hard-code an ad unit ID or invent a placement key.**
2. **Prefer `NativeAdCard`**; use `NativeAd` for other templates or a custom XML layout.
3. **Custom layouts: Next-Gen `NativeAdView` root, `ad_media` present, `ad_label` badge shown.**
4. **Pass `isDarkTheme` when the app's theme is selectable.**
5. **In a `LazyColumn`, a native ad is its own `item {}`, every 10+ rows.**
6. **No premium or visibility checks around native composables.**
7. **Use test ad unit IDs while developing** (`ca-app-pub-3940256099942544/2247696110`).
8. **Report what you could not verify** — the CTA click needs a real device.
