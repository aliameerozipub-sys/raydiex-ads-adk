package com.binarywolf.ads.domain.remote_config

import com.binarywolf.ads.domain.remote_config.model.RemoteAdConfig

interface RemoteConfigListener {
    fun onConfigFetched(success: Boolean, config: RemoteAdConfig?)
    fun onConfigError(error: String) {}
}

interface RemoteConfigCallback {
    fun onComplete(success: Boolean)
}
