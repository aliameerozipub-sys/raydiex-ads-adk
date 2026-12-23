package com.binarywolf.ads.domain.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Banners and native ads are released per screen through this registry. */
class OwnerRegistryTest {
    private val registry = OwnerRegistry<String, Any>()
    private val bannerA = Any()
    private val bannerB = Any()

    @Test
    fun destroyingAScreenReturnsOnlyItsItems() {
        registry.add("home", bannerA)
        registry.add("settings", bannerB)

        assertEquals(listOf(bannerA), registry.removeOwner("home"))
        assertFalse(registry.isHeld(bannerA))
        assertTrue(registry.isHeld(bannerB))
        assertEquals(emptyList<Any>(), registry.removeOwner("home"))
    }

    @Test
    fun itemShownOnTwoScreensStaysHeldUntilBothAreGone() {
        registry.add("home", bannerA)
        registry.add("detail", bannerA)

        registry.removeOwner("home")
        assertTrue(registry.isHeld(bannerA))
        registry.remove("detail", bannerA)
        assertFalse(registry.isHeld(bannerA))
    }

    @Test
    fun addingTheSameItemTwiceKeepsOneEntry() {
        registry.add("home", bannerA)
        registry.add("home", bannerA)
        assertEquals(1, registry.removeOwner("home").size)
    }

    @Test
    fun removeItemDropsItFromEveryScreen() {
        registry.add("home", bannerA)
        registry.add("detail", bannerA)
        registry.remove(bannerA)
        assertFalse(registry.isHeld(bannerA))
    }

    @Test
    fun clearReturnsEachItemOnce() {
        registry.add("home", bannerA)
        registry.add("detail", bannerA)
        registry.add("detail", bannerB)
        assertEquals(2, registry.clear().size)
        assertFalse(registry.isHeld(bannerA))
    }
}
