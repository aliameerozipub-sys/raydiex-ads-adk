---
name: raydiex-ads-sdk-native
description: "Add native ads to an Android View/XML app using the Raydiex Ads SDK (com.raydiex:ads, package com.raydiex.ads.domain). Places native ads on the screens the user names via NativeAdBuilder and a caller-supplied layout, with colours and corner radii resolved from Firebase Remote Config per light/dark theme. Use when the user asks to add, implement or show native ads / native ad layout / full-screen native / list native ads in an XML Activity or Fragment, or to style native ad colours, with the Raydiex SDK. Not for modifying the SDK itself.\n"
---

# Raydiex Ads SDK — Native (View/XML)

Places native ads in a View-based app using **`com.raydiex:ads`**
(`com.raydiex.ads.domain`).

Native is **layout-driven**: you supply an XML layout with well-known view IDs, describe it
with a `NativeAdBuilder`, and the SDK inflates, populates, styles and registers it.

## Prerequisites

`AdMobManager` initialized with Remote Config attached — the `raydiex-ads-integration`
skill; **do it first.** The app needs `implementation("com.facebook.shimmer:shimmer:0.5.0")`.

## Step 1 — The layout

Root must be the **Next-Gen** `com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView`
(not `com.google.android.gms…`). The SDK fills views **by ID**:

| ID | Type | |
|---|---|---|
| `ad_media` | Next-Gen `MediaView` | **required** — without it the ad never registers (no impressions or clicks). Hide it for layouts without media. |
| `ad_headline` | `TextView` | |
| `ad_body` | `TextView` | |
| `ad_call_to_action` | any view (text set if it is a `TextView`/`Button`) | |
| `ad_app_icon` | `ImageView` | |
| `ad_advertiser` / `ad_price` / `ad_store` | `TextView` | |
| `ad_stars` | `RatingBar` | |
| `clAd` | any view | card background target |
| `constraintLayoutMedia` | any view | media container, hidden with media |
| `ad_label` | `TextView` | the "Ad" badge (bundled layouts use `adText`, `tvAd`, `textView17`, also styled) |
| `ad_close` | any view | optional close button |

Templates are inflated with the container's context, so they use your screen's theme and
may contain Material components.

Bundled layouts you can use as-is: `admob_small_native_media` (the default when the
builder's layout is 0), `admob_large_native_media`, `admob_native_banner_type`,
`admob_native_fullscreen`; `shimmer_native_banner` for loading.

## Step 2 — Container in the host layout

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

## Step 3 — Build and load

`NativeAdBuilder.Builder` takes the layout, container and shimmer **in its constructor**:

```kotlin
import com.raydiex.ads.R as AdsR
import com.raydiex.ads.domain.ads.native_ad.NativeAdBuilder
import com.raydiex.ads.domain.core.AdMobManager
import com.raydiex.ads.domain.remote_config.model.AdPlacementKeys

private val ads by lazy { AdMobManager.getInstance(application) }

val builder = NativeAdBuilder.Builder(AdsR.layout.admob_large_native_media, binding.adFrame, binding.shimmer)
    .setShowMedia(true)
    .setShowBody(true)
    .setIconEnabled(true)
    .build()

ads.nativeAdLoader.loadAndShowForPlacement(
    placementKey = AdPlacementKeys.HOME_NATIVE,
    builder = builder,
    point = "home",
) { shown -> /* optional */ }
```

## The methods

| Method | Behaviour |
|---|---|
| `loadAndShowForPlacement(placementKey, builder, forceLoadNewAd=false, timeoutMillis=0, startVideoMuted=true, point, listener)` | show a cached ad or load and show — **the default** |
| `loadAdForPlacement(placementKey, timeoutMillis=0, forceRefresh=false, startVideoMuted=true, point, listener)` | preload |
| `showPreloadedAdForPlacement(lifecycleOwner, builder, placementKey, startVideoMuted=true, point, onSuccess)` | show a preloaded ad; waits for an in-flight load (up to 20 s) or loads |
| `loadFullScreenNativeAd(...)` / `showFullScreenNativeAd(lifecycleOwner, builder, ...)` | the same for `FULL_SCREEN_NATIVE` |
| `isAdLoadedForPlacement(placementKey, point)` | is one cached |
| `destroyForPlacement(placementKey)` | release it |

Prefetch pattern:

```kotlin
// Previous screen
ads.nativeAdLoader.loadAdForPlacement(AdPlacementKeys.HOME_NATIVE, point = "home")
// Target screen
ads.nativeAdLoader.showPreloadedAdForPlacement(viewLifecycleOwner, builder, AdPlacementKeys.HOME_NATIVE, point = "home")
```

## Step 4 — Colours: leave them to Remote Config

`…ForPlacement` methods fill every colour you did **not** set from `native_ad_design`
(light or dark by the device's night mode, with per-placement `overrides`). Colours you set
on the builder win. Set them only for a deliberately non-tunable look:

```kotlin
setAdBgColor setAdBgRadius setAdTitleColor setAdBodyColor
setCtaBgColor setCtaTextColor setCtaRadius
setShowBgStroke setStrokeColor setStrokeWidth
setAdLabelBgColor setAdLabelStrokeColor setAdLabelTextColor setAdLabelRadius
```

Builder radii and stroke widths are **pixels**; Remote Config's `corner_radius_dp` is **dp**.
Remote Config design keys (both `light` and `dark`): `background_color`, `heading_color`,
`description_color`, `cta_button_color`, `cta_text_color`, `corner_radius_dp`,
`ad_label_background_color`, `ad_label_stroke_color`, `ad_label_text_color`. Write
colours as `#RRGGBB` or `#AARRGGBB`; a malformed one is logged and replaced by the SDK default.

## Step 5 — Which assets to show

```kotlin
setShowMedia setIconEnabled setShowHeadline setShowBody
setShowCallToAction setShowAdvertiser setShowRating setShowPrice setShowStore
```

Defaults: headline and CTA on, everything else off. AdChoices is drawn by Google's SDK
itself (`setShowAdChoices` has no effect).

## Placement keys

```
splash_native   language_native   onboarding_native   home_native
internal_app_native   exit_app_native   list_items_native   full_screen_native
```

`internal_app_native` is the catch-all. Each key must exist in **both** config blocks.

## Behaviour to rely on

- **Callback:** `true` when an ad is shown; `false` for Premium / ads disabled, no network,
  waiting for consent, disabled or blocked placement, no fill, or when the screen was closed before the
  ad arrived (the ad stays cached). The shimmer is hidden in all
  cases; a disabled/blocked placement also sets the container `GONE`.
- **Cache:** one ad per unit, kept up to **1 hour** (Google's limit).
- **Refresh:** after `native_ad_refresh_time` seconds of being shown, the **next** show call
  for that unit loads a replacement in the background. There is no timer — no call, no refresh.
- **On-screen safety:** a failed refresh keeps the current ad; a replaced ad stays alive
  until its container shows another ad or its screen is destroyed.
- **Premium needs no handling.**

## Lists and RecyclerView

Insert as a **distinct view type** every 10+ items with `LIST_ITEMS_NATIVE`. One NativeAd
can only be registered to one view at a time — showing the same unit in many rows makes
earlier rows stop counting. Never load from every `onBindViewHolder`.

## Teardown

```kotlin
override fun onDestroyView() {
    ads.nativeAdLoader.destroyForPlacement(AdPlacementKeys.HOME_NATIVE)
    super.onDestroyView()
}
```

Skip it if the next screen should reuse the cached ad.

## Verify on a device

```bash
adb logcat | grep -E "NativeAdLoader|AdsRemoteConfig|AdPoints"
```

- [ ] "Native ad preloaded successfully" / "Showing cached native ad"
- [ ] No "Error populating ad view" (means a missing `ad_media`) and no "Ignoring malformed colour"
- [ ] Enabled assets filled; disabled hidden
- [ ] Colours and radius match the JSON; switch light/dark → colours follow
- [ ] Tap CTA → ad opens; AdChoices visible
- [ ] `setPremium(true)` → no ad
- [ ] Add the `point` to `points`, republish → that spot goes quiet

## Rules

1. **Never hard-code an ad unit ID.**
2. **Never invent a placement key.**
3. **Root must be the Next-Gen `NativeAdView`, and `ad_media` must exist.**
4. **Do not set builder colours** unless the user wants a non-tunable look.
5. **Pass `viewLifecycleOwner`** from a Fragment.
6. **Never load from every `onBindViewHolder`.**
7. **No premium or visibility checks around native calls.**
8. **Use test ad unit IDs while developing.**
9. **Report what you could not verify.**
