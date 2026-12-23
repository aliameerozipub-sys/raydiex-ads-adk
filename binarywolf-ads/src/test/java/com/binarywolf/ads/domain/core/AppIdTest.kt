package com.binarywolf.ads.domain.core

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** initialize() / initWithRemoteConfig() without an app id used to always crash. */
class AppIdTest {
    @Test
    fun usesTheDeclaredAppId() {
        assertEquals("ca-app-pub-3940256099942544~3347511713", requireAppId("ca-app-pub-3940256099942544~3347511713"))
        assertEquals("ca-app-pub-1~2", requireAppId("  ca-app-pub-1~2 "))
    }

    @Test
    fun missingAppIdExplainsHowToDeclareIt() {
        for (missing in listOf(null, "", "   ")) {
            val error = assertThrows(IllegalStateException::class.java) { requireAppId(missing) }
            assertTrue(error.message!!.contains(ADMOB_APP_ID_META_DATA))
        }
    }

    @Test
    fun unreadableManifestGivesNoAppIdInsteadOfCrashing() {
        assertNull(manifestAppId(Application()))
    }
}
