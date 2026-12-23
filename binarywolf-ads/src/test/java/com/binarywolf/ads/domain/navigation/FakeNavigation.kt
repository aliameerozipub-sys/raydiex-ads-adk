package com.binarywolf.ads.domain.navigation

import android.content.SharedPreferences

/** In-memory SharedPreferences, so the flow manager runs on the JVM. */
internal class FakePrefs : SharedPreferences {
    val values = HashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values
    override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        values[key] as? MutableSet<String> ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = values.containsKey(key)
    override fun edit(): SharedPreferences.Editor = Editor()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class Editor : SharedPreferences.Editor {
        private val changes = HashMap<String, Any?>()
        private val removals = HashSet<String>()
        private var clearAll = false

        private fun put(key: String?, value: Any?): SharedPreferences.Editor {
            changes[key!!] = value
            return this
        }

        override fun putString(key: String?, value: String?) = put(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values)
        override fun putInt(key: String?, value: Int) = put(key, value)
        override fun putLong(key: String?, value: Long) = put(key, value)
        override fun putFloat(key: String?, value: Float) = put(key, value)
        override fun putBoolean(key: String?, value: Boolean) = put(key, value)

        override fun remove(key: String?): SharedPreferences.Editor {
            removals.add(key!!)
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            clearAll = true
            return this
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            if (clearAll) values.clear()
            removals.forEach { values.remove(it) }
            values.putAll(changes)
        }
    }
}

/** Records every navigation step; ads are "shown" at once. */
internal class FakeHost(private val appOpenShown: Boolean = true) : NavigationHost {
    val steps = mutableListOf<String>()

    override fun openLanguage() {
        steps += "language"
    }

    override fun openOnboarding() {
        steps += "onboarding"
    }

    override fun openMain() {
        steps += "main"
    }

    override fun openPremium(fromSplash: Boolean) {
        steps += "premium"
    }

    override fun close() {
        steps += "close"
    }

    override fun showInterstitial(point: String?, onComplete: () -> Unit) {
        steps += "interstitial:$point"
        onComplete()
    }

    override fun showAppOpenAd(onComplete: (shown: Boolean) -> Unit) {
        steps += if (appOpenShown) "appOpen" else "appOpen(none)"
        onComplete(appOpenShown)
    }
}
