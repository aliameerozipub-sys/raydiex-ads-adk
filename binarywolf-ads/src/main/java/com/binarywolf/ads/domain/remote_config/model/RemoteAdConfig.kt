package com.binarywolf.ads.domain.remote_config.model

data class RemoteAdConfig(
    val configVersion: Int = 0,
    val debug: AdEnvironmentConfig = AdEnvironmentConfig(),
    val release: AdEnvironmentConfig = AdEnvironmentConfig(),
) {
    fun active(isDebug: Boolean): AdEnvironmentConfig = if (isDebug) debug else release
}
