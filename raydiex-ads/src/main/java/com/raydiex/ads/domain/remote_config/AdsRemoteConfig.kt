package com.raydiex.ads.domain.remote_config

import android.content.Context
import android.util.Log
import com.raydiex.ads.domain.remote_config.model.AdEnvironmentConfig
import com.raydiex.ads.domain.remote_config.model.NativeAdColors
import com.raydiex.ads.domain.remote_config.model.RemoteAdConfig
import com.raydiex.ads.domain.utils.RetryingLookup
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import com.google.firebase.remoteconfig.FirebaseRemoteConfigValue
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Singleton wrapper over [FirebaseRemoteConfig].
 *
 * The ad-configuration JSON comes from, in order of priority:
 *  1. the Firebase parameter named by [setAdConfigurationKey] (default "ad_configuration"),
 *  2. [RemoteConfigDefaults.adConfigurationJson] (the app's asset), when it parses,
 *  3. the SDK's bundled asset `ads_remote_config_defaults.json` (Google test ads in the debug
 *     block, ads off in the release block),
 *  4. an empty [RemoteAdConfig] (every placement disabled).
 */
class AdsRemoteConfig private constructor() {

    /** Looked up again on each use until Firebase is found, so a Firebase that starts later still works. */
    private val firebase = RetryingLookup(
        lookup = ::lookUpFirebaseRemoteConfig,
        onFirstMiss = {
            Log.w(
                TAG,
                "Firebase is not initialized. Remote Config will not be available until it is. Make sure to add " +
                    "google-services.json to your app module and apply the google-services plugin."
            )
        },
        onFoundAfterMiss = { Log.d(TAG, "Firebase is available now — Remote Config enabled") },
    )

    private val firebaseRemoteConfig: FirebaseRemoteConfig?
        get() = firebase.current
    private var isInitialized: Boolean = false
    private var defaults: RemoteConfigDefaults = RemoteConfigDefaults()
    private var appContext: Context? = null

    @Volatile private var adConfigKey: String = RemoteConfigKeys.AD_CONFIGURATION
    @Volatile private var cachedConfig: RemoteAdConfig? = null
    @Volatile private var cachedDefaultConfig: RemoteAdConfig? = null
    private var cachedBundledJson: String? = null

    fun setAdConfigurationKey(key: String) {
        if (key.isNotBlank() && key != adConfigKey) {
            adConfigKey = key
            clearConfigCache()
        }
    }

    fun attachContext(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    fun attachDefaults(defaults: RemoteConfigDefaults) {
        if (defaults != this.defaults) {
            this.defaults = defaults
            cachedDefaultConfig = null
            clearConfigCache()
        }
    }

    private fun getOrInitFirebaseRemoteConfig(): FirebaseRemoteConfig? = firebase.get()

    private fun lookUpFirebaseRemoteConfig(): FirebaseRemoteConfig? = try {
        if (isFirebaseAvailable(appContext)) FirebaseRemoteConfig.getInstance() else null
    } catch (e: Exception) {
        Log.e(TAG, "Failed to get FirebaseRemoteConfig instance: ${e.message}")
        null
    }

    fun isAvailable(): Boolean = firebaseRemoteConfig != null || isFirebaseAvailable(null)

    @JvmOverloads
    fun initialize(
        context: Context,
        isDebug: Boolean = false,
        defaults: RemoteConfigDefaults = RemoteConfigDefaults(),
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        attachContext(context)
        attachDefaults(defaults)
        val interval = if (isDebug) DEBUG_FETCH_INTERVAL_SECONDS else RELEASE_FETCH_INTERVAL_SECONDS
        Log.d(
            TAG,
            "Initializing Remote Config — debug=$isDebug, fetchInterval=${if (isDebug) "0s" else "12h"}, " +
                "customDefaults=${defaults.toMap().size}"
        )
        val config = getOrInitFirebaseRemoteConfig()
        if (config == null) {
            Log.w(TAG, "⚠️ Firebase Remote Config is not available. Using bundled defaults only.")
            onComplete?.invoke(false)
            return
        }
        val settings = FirebaseRemoteConfigSettings.Builder()
            .setMinimumFetchIntervalInSeconds(interval)
            .build()
        val defaultsMap = buildDefaultsMap()
        config.setConfigSettingsAsync(settings).addOnCompleteListener { settingsTask ->
            if (settingsTask.isSuccessful) {
                config.setDefaultsAsync(defaultsMap).addOnCompleteListener { defaultsTask ->
                    isInitialized = defaultsTask.isSuccessful
                    if (isInitialized) {
                        Log.d(TAG, "✅ Remote Config initialized (${defaultsMap.size} defaults)")
                    } else {
                        Log.e(TAG, "❌ Failed to set default values")
                    }
                    onComplete?.invoke(isInitialized)
                }
            } else {
                Log.e(TAG, "❌ Failed to set config settings: ${settingsTask.exception?.message}")
                onComplete?.invoke(false)
            }
        }
    }

    @JvmOverloads
    fun setDefaults(
        context: Context? = null,
        defaults: RemoteConfigDefaults,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        attachDefaults(defaults)
        context?.let(::attachContext)
        val config = getOrInitFirebaseRemoteConfig()
        if (config == null) {
            Log.w(TAG, "Firebase Remote Config is not available. Cannot set defaults.")
            onComplete?.invoke(false)
            return
        }
        config.setDefaultsAsync(buildDefaultsMap()).addOnCompleteListener { task ->
            Log.d(TAG, "Defaults set: ${task.isSuccessful}")
            onComplete?.invoke(task.isSuccessful)
        }
    }

    private fun buildDefaultsMap(): Map<String, Any> {
        val defaultsMap = LinkedHashMap<String, Any>()
        defaultAdConfigJson()?.let { defaultsMap[adConfigKey] = it }
        defaultsMap.putAll(defaults.toMap())
        return defaultsMap
    }

    fun fetchAndActivate(onComplete: ((Boolean) -> Unit)? = null) {
        val config = getOrInitFirebaseRemoteConfig()
        if (config == null) {
            Log.w(TAG, "Firebase Remote Config is not available. Cannot fetch.")
            onComplete?.invoke(false)
            return
        }
        Log.d(TAG, "Starting Remote Config fetch from Firebase...")
        config.fetchAndActivate().addOnCompleteListener { task ->
            if (task.isSuccessful) {
                val updated = task.result
                clearConfigCache()
                val source = getValueSource(adConfigKey)
                Log.d(
                    TAG,
                    "✅ Remote Config FETCH SUCCESS — updated=$updated, status=${getLastFetchStatusString()}, " +
                        "keys=${config.all.size}, '$adConfigKey' source=$source, " +
                        "config_version=${getRemoteAdConfig().configVersion}"
                )
                if (source != "REMOTE") {
                    Log.w(
                        TAG,
                        "⚠️ '$adConfigKey' was NOT delivered by Firebase — the SDK is running on the bundled " +
                            "default JSON. Check that the console has a parameter named exactly '$adConfigKey' " +
                            "and that changes are published."
                    )
                }
                onComplete?.invoke(true)
            } else {
                Log.e(TAG, "❌ Remote Config FETCH FAILED: ${task.exception?.message} — using defaults")
                onComplete?.invoke(false)
            }
        }
    }

    suspend fun fetchAndActivateAsync(): Boolean = suspendCancellableCoroutine { cont ->
        fetchAndActivate { success -> if (cont.isActive) cont.resume(success) }
    }

    fun fetch(onComplete: ((Boolean) -> Unit)? = null) {
        val config = getOrInitFirebaseRemoteConfig()
        if (config == null) {
            Log.w(TAG, "Firebase Remote Config is not available. Cannot fetch.")
            onComplete?.invoke(false)
            return
        }
        config.fetch().addOnCompleteListener { task ->
            Log.d(TAG, "Remote Config fetched: ${task.isSuccessful}")
            onComplete?.invoke(task.isSuccessful)
        }
    }

    fun activate(onComplete: ((Boolean) -> Unit)? = null) {
        val config = getOrInitFirebaseRemoteConfig()
        if (config == null) {
            Log.w(TAG, "Firebase Remote Config is not available. Cannot activate.")
            onComplete?.invoke(false)
            return
        }
        config.activate().addOnCompleteListener { task ->
            val ok = task.isSuccessful
            if (ok) clearConfigCache()
            Log.d(TAG, "Remote Config activated: $ok")
            onComplete?.invoke(ok)
        }
    }

    private fun getLastFetchStatusString(): String = when (getLastFetchStatus()) {
        -1 -> "SUCCESS"
        0 -> "NO_FETCH_YET"
        1 -> "FAILURE"
        2 -> "THROTTLED"
        else -> "UNKNOWN"
    }

    fun getRemoteAdConfig(): RemoteAdConfig =
        cachedConfig ?: (AdConfigParser.parse(getString(adConfigKey, "")) ?: defaultAdConfig())
            .also { cachedConfig = it }

    private fun clearConfigCache() {
        cachedConfig = null
    }

    fun activeConfig(isDebug: Boolean): AdEnvironmentConfig = getRemoteAdConfig().active(isDebug)

    fun placementId(isDebug: Boolean, key: String): String = activeConfig(isDebug).adId(key)

    fun isPlacementEnabled(isDebug: Boolean, key: String): Boolean = activeConfig(isDebug).isEnabled(key)

    fun nativeColors(isDebug: Boolean, key: String, isDark: Boolean): NativeAdColors =
        activeConfig(isDebug).nativeAdDesign.colorsFor(key, isDark)

    private fun defaultAdConfig(): RemoteAdConfig =
        cachedDefaultConfig ?: (
            defaults.adConfigurationJson?.let(AdConfigParser::parse)
                ?: bundledDefaultJson()?.let(AdConfigParser::parse)?.also {
                    Log.w(
                        TAG,
                        "⚠️ Using the SDK's bundled ad configuration: Google test ads in debug, ads OFF in release. " +
                            "Provide your ad configuration through Remote Config or RemoteConfigDefaults."
                    )
                }
                ?: RemoteAdConfig()
            ).also { cachedDefaultConfig = it }

    private fun defaultAdConfigJson(): String? {
        defaults.adConfigurationJson?.let { json ->
            if (AdConfigParser.parse(json) != null) return json
            Log.w(TAG, "⚠️ Provided default ad configuration JSON is invalid — falling back to the bundled asset")
        }
        return bundledDefaultJson()
    }

    private fun bundledDefaultJson(): String? {
        cachedBundledJson?.let { return it }
        val context = appContext ?: run {
            Log.w(TAG, "No context attached — bundled default config unavailable")
            return null
        }
        return try {
            context.assets.open(DEFAULTS_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
                .also { cachedBundledJson = it }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read $DEFAULTS_ASSET: ${e.message}")
            null
        }
    }

    @JvmOverloads
    fun getString(key: String, defaultValue: String = ""): String {
        firebaseRemoteConfig?.getString(key)?.let { if (it.isNotEmpty()) return it }
        val stored = defaults.toMap()[key]
        return if (stored is String && stored.isNotEmpty()) stored else defaultValue
    }

    @JvmOverloads
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean = try {
        firebaseRemoteConfig?.getValue(key)?.orNull { asBoolean() } ?: (defaults.toMap()[key] as? Boolean ?: defaultValue)
    } catch (e: Exception) {
        defaultValue
    }

    @JvmOverloads
    fun getLong(key: String, defaultValue: Long = 0L): Long = try {
        firebaseRemoteConfig?.getValue(key)?.orNull { asLong() } ?: when (val stored = defaults.toMap()[key]) {
            is Number -> stored.toLong()
            else -> defaultValue
        }
    } catch (e: Exception) {
        defaultValue
    }

    @JvmOverloads
    fun getDouble(key: String, defaultValue: Double = 0.0): Double = try {
        firebaseRemoteConfig?.getValue(key)?.orNull { asDouble() } ?: when (val stored = defaults.toMap()[key]) {
            is Number -> stored.toDouble()
            else -> defaultValue
        }
    } catch (e: Exception) {
        defaultValue
    }

    @JvmOverloads
    fun getInt(key: String, defaultValue: Int = 0): Int = getLong(key, defaultValue.toLong()).toInt()

    @JvmOverloads
    fun getJson(key: String, defaultValue: JSONObject? = null): JSONObject? {
        val raw = getString(key, "")
        if (raw.isBlank()) return defaultValue
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            Log.w(TAG, "Value for '$key' is not a valid JSON object: ${e.message}")
            defaultValue
        }
    }

    @JvmOverloads
    fun getJsonArray(key: String, defaultValue: JSONArray? = null): JSONArray? {
        val raw = getString(key, "")
        if (raw.isBlank()) return defaultValue
        return try {
            JSONArray(raw)
        } catch (e: Exception) {
            Log.w(TAG, "Value for '$key' is not a valid JSON array: ${e.message}")
            defaultValue
        }
    }

    fun getAllValues(): Map<String, String> {
        val config = firebaseRemoteConfig
        return config?.all?.mapValues { it.value.asString() }
            ?: defaults.toMap().mapValues { it.value.toString() }
    }

    fun getLastFetchStatus(): Int = firebaseRemoteConfig?.info?.lastFetchStatus ?: 0

    fun wasLastFetchSuccessful(): Boolean = getLastFetchStatus() == -1

    fun reset() {
        firebaseRemoteConfig?.reset()
        isInitialized = false
        clearConfigCache()
        Log.d(TAG, "Remote Config reset")
    }

    @JvmOverloads
    fun logAdConfiguration(isDebug: Boolean, customKeys: List<String> = emptyList()) {
        val root = getRemoteAdConfig()
        val env = root.active(isDebug)
        val lines = mutableListOf(
            "╔══════════════════════════════════════════════════════════════════════╗",
            "║           AD CONFIGURATION (${if (isDebug) "debug" else "release"} block)",
            "╠══════════════════════════════════════════════════════════════════════╣",
            "║ Fetch Status: ${getLastFetchStatusString()}",
            "║ Firebase Available: ${isAvailable()}",
            "║ config_version: ${root.configVersion}",
            "║ ads_enabled: ${env.adsEnabled}",
            "║ native_ad_refresh_time: ${env.nativeAdRefreshTime}",
            "║ interstitial_count: ${env.interstitialCount}",
            "║ interstitial_delay_min_sec: ${env.interstitialDelayMinSec}",
            "║ interstitial_delay_max_sec: ${env.interstitialDelayMaxSec}",
            "║ resume_delay_sec: ${env.resumeDelaySec}",
            "║ ══════════════════ PLACEMENTS (${env.placements.size}) ══════════════════",
        )
        env.placements.toSortedMap().forEach { (key, placement) ->
            lines += "║ ${if (placement.isUsable()) "✅" else "⛔"} $key = ${placement.adId}"
        }
        if (customKeys.isNotEmpty()) {
            lines += "║ ══════════════════ CUSTOM VALUES ════════════════════"
            customKeys.forEach { key -> lines += "║ [${getValueSource(key)}] $key = ${getString(key, "N/A")}" }
        }
        lines += "╚══════════════════════════════════════════════════════════════════════╝"
        lines.forEach { Log.d(TAG, it) }
    }

    private fun getValueSource(key: String): String {
        val config = firebaseRemoteConfig ?: return "DEFAULT"
        return try {
            when (config.getValue(key).source) {
                FirebaseRemoteConfig.VALUE_SOURCE_STATIC -> "STATIC"
                FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT -> "DEFAULT"
                FirebaseRemoteConfig.VALUE_SOURCE_REMOTE -> "REMOTE"
                else -> "UNKNOWN"
            }
        } catch (e: Exception) {
            "DEFAULT"
        }
    }

    fun logRemoteConfigStatus() {
        Log.d(
            TAG,
            "Remote Config Status: ${getLastFetchStatusString()} | Firebase Available: ${isAvailable()} | " +
                "Initialized: $isInitialized | config_version: ${getRemoteAdConfig().configVersion}"
        )
    }

    fun testRemoteConfigKeys(keys: List<String>): Map<String, Pair<String, String>> =
        keys.associateWith { key -> Pair(getString(key, ""), getValueSource(key)) }

    companion object {
        private const val TAG = "AdsRemoteConfig"
        private const val DEFAULTS_ASSET = "ads_remote_config_defaults.json"
        private const val DEBUG_FETCH_INTERVAL_SECONDS = 0L
        private const val RELEASE_FETCH_INTERVAL_SECONDS = 43200L

        @Volatile private var instance: AdsRemoteConfig? = null

        @JvmStatic
        fun getInstance(): AdsRemoteConfig =
            instance ?: synchronized(this) { instance ?: AdsRemoteConfig().also { instance = it } }

        @JvmStatic
        fun isFirebaseAvailable(context: Context? = null): Boolean = try {
            if (context != null) FirebaseApp.getApps(context).isNotEmpty()
            else listOf(FirebaseApp.getInstance()).isNotEmpty()
        } catch (e: Exception) {
            false
        }
    }
}

/**
 * The value read with [read], or null when Firebase has none for the key (it then answers with a static
 * false / 0) or when it cannot be read as that type.
 */
internal inline fun <T : Any> FirebaseRemoteConfigValue.orNull(read: FirebaseRemoteConfigValue.() -> T): T? =
    if (source == FirebaseRemoteConfig.VALUE_SOURCE_STATIC) {
        null
    } else {
        try {
            read()
        } catch (e: IllegalArgumentException) {
            null
        }
    }
