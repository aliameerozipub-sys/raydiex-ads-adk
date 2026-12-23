package com.binarywolf.ads.domain.remote_config

import android.content.Context
import android.util.Log

data class RemoteConfigDefaults(
    val customDefaults: Map<String, Any> = emptyMap(),
    val adConfigurationJson: String? = null,
) {
    fun toMap(): Map<String, Any> = customDefaults

    companion object {
        private const val TAG = "RemoteConfigDefaults"

        class Builder {
            private val customDefaults: MutableMap<String, Any> = LinkedHashMap()
            private var adConfigurationJson: String? = null

            fun addCustomDefault(key: String, value: Any): Builder = apply { customDefaults[key] = value }

            fun addCustomDefaults(defaults: Map<String, Any>): Builder = apply { customDefaults.putAll(defaults) }

            fun addCustomDefaultFromAsset(context: Context, key: String, fileName: String): Builder = apply {
                val text = readAsset(context, fileName)
                if (text != null) {
                    customDefaults[key] = text
                } else {
                    Log.w(TAG, "Custom default '$key' skipped — could not read asset '$fileName'")
                }
            }

            fun setAdConfigurationJson(json: String): Builder = apply { adConfigurationJson = json }

            fun setAdConfigurationAsset(context: Context, fileName: String): Builder = apply {
                val text = readAsset(context, fileName)
                if (text != null) {
                    adConfigurationJson = text
                } else {
                    Log.w(
                        TAG,
                        "Default ad configuration skipped — could not read asset '$fileName'; " +
                            "the bundled default asset will be used"
                    )
                }
            }

            private fun readAsset(context: Context, fileName: String): String? = try {
                context.assets.open(fileName).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read asset '$fileName': ${e.message}")
                null
            }

            fun build(): RemoteConfigDefaults = RemoteConfigDefaults(customDefaults.toMap(), adConfigurationJson)
        }
    }
}
