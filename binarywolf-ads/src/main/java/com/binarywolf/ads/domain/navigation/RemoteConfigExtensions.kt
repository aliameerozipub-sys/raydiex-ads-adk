package com.binarywolf.ads.domain.navigation

import android.util.Log
import com.binarywolf.ads.domain.navigation.model.NavigationConfig
import com.binarywolf.ads.domain.remote_config.AdsRemoteConfig

object RemoteConfigExtensions {
    private const val TAG = "NavRemoteConfig"

    data class Result(val config: NavigationConfig, val source: String)

    fun loadNavigationConfig(fallback: NavigationConfig): Result {
        val json = AdsRemoteConfig.getInstance().getString(NavigationConfigParser.KEY)
        if (json.isBlank()) {
            Log.d(TAG, "no navigation_configuration value; keeping app default")
            return Result(fallback, "APP DEFAULT (setConfig)")
        }
        val parsed = NavigationConfigParser.parse(json)
        return if (parsed != null) {
            Log.d(TAG, "navigation config applied from Remote Config value")
            Result(parsed, "REMOTE CONFIG")
        } else {
            Log.w(TAG, "navigation_configuration invalid JSON; keeping app default")
            Result(fallback, "APP DEFAULT (invalid remote JSON)")
        }
    }
}
