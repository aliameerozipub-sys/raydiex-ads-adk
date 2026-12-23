package com.binarywolf.ads.domain.utils

import android.util.Log
import java.util.Collections
import java.util.Locale

/** Placement key (+ optional call-site point) -> ad unit id, or null when it must not load. */
object PlacementResolver {
    private val observed: MutableSet<String> = Collections.synchronizedSet(HashSet())

    fun resolve(adController: AdController, placementKey: String, tag: String): String? =
        resolve(adController, placementKey, null, tag)

    fun resolve(adController: AdController, placementKey: String, point: String?, tag: String): String? {
        logObservedPoint(placementKey, point)
        if (adController.isPlacementEnabled(placementKey, point)) return adController.placementId(placementKey)
        val at = point?.let { " @point '$it'" } ?: ""
        Log.d(tag, "Monetization :- Placement '$placementKey'$at disabled/blocked or unresolved — skipping")
        return null
    }

    private fun logObservedPoint(placementKey: String, point: String?) {
        if (point == null) return
        val norm = point.trim().lowercase(Locale.ROOT)
        if (observed.add("$placementKey:$norm")) {
            Log.d(
                "AdPoints",
                "point '$norm' seen for '$placementKey' — add it to that placement's \"points\" array to block it"
            )
        }
    }

    fun observedPoints(): Set<String> = synchronized(observed) { observed.toSet() }
}
