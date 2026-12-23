package com.raydiex.ads.domain.remote_config

import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A key Firebase does not have must give way to the caller's default instead of reading as false / 0. */
class RemoteValueTest {
    private class Value(private val text: String, private val source: Int) : FirebaseRemoteConfigValue {
        override fun getSource() = source
        override fun asString() = text
        override fun asByteArray() = text.toByteArray()
        override fun asBoolean() = text.toBooleanStrictOrNull() ?: throw IllegalArgumentException(text)
        override fun asLong() = text.toLongOrNull() ?: throw IllegalArgumentException(text)
        override fun asDouble() = text.toDoubleOrNull() ?: throw IllegalArgumentException(text)
    }

    @Test
    fun aKeyFirebaseDoesNotHaveIsNull() {
        val missing = Value("false", FirebaseRemoteConfig.VALUE_SOURCE_STATIC)
        assertNull(missing.orNull { asBoolean() })
    }

    @Test
    fun falseAndZeroFromTheConsoleAreKept() {
        assertEquals(false, Value("false", FirebaseRemoteConfig.VALUE_SOURCE_REMOTE).orNull { asBoolean() })
        assertEquals(0L, Value("0", FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT).orNull { asLong() })
    }

    @Test
    fun aValueOfTheWrongTypeIsNull() {
        assertNull(Value("soon", FirebaseRemoteConfig.VALUE_SOURCE_REMOTE).orNull { asDouble() })
    }
}
