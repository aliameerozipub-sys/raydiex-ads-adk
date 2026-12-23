package com.raydiex.ads.domain.utils

import android.app.Activity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Full-screen ads used to open over the launcher when the user left while they were loading. */
class ScreenLifecycleTest {
    private class Screen : Activity(), LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val screen = Screen()

    @Test
    fun aStartedScreenCanShowAds() {
        screen.registry.currentState = Lifecycle.State.STARTED
        assertTrue(screen.isOnScreen())
        screen.registry.currentState = Lifecycle.State.RESUMED
        assertTrue(screen.isOnScreen())
    }

    @Test
    fun aStoppedScreenCanNot() {
        screen.registry.currentState = Lifecycle.State.RESUMED
        screen.registry.currentState = Lifecycle.State.CREATED
        assertFalse(screen.isOnScreen())
    }
}
