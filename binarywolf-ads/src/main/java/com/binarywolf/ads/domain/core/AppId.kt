package com.binarywolf.ads.domain.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Manifest meta-data key of the AdMob app id; the UMP and Mobile Ads SDKs read it too. */
internal const val ADMOB_APP_ID_META_DATA = "com.google.android.gms.ads.APPLICATION_ID"

/** The AdMob app id declared in the app's manifest, or null when there is none. */
internal fun manifestAppId(context: Context): String? = try {
    val packageManager = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
        )
    } else {
        @Suppress("DEPRECATION")
        packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
    }
    info.metaData?.getString(ADMOB_APP_ID_META_DATA)
} catch (e: Exception) {
    null
}

/** [appId] when it is set; otherwise an error that says how to provide one. */
internal fun requireAppId(appId: String?): String =
    appId?.trim()?.takeIf { it.isNotEmpty() } ?: throw IllegalStateException(
        "No AdMob app id found. Declare <meta-data android:name=\"$ADMOB_APP_ID_META_DATA\" " +
            "android:value=\"ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY\"/> in AndroidManifest.xml, " +
            "or pass the app id to initialize(appId, ...) / initWithRemoteConfig(appId, ...)."
    )
