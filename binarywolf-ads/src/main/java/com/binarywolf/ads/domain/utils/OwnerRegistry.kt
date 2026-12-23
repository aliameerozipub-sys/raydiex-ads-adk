package com.binarywolf.ads.domain.utils

import java.util.IdentityHashMap

/**
 * Tracks which owner (a screen) holds which items (ad views, native ads), so they can be released
 * together when the owner goes away. Owners and items are compared by identity.
 */
internal class OwnerRegistry<O : Any, T : Any> {
    private val itemsByOwner = IdentityHashMap<O, MutableList<T>>()

    @Synchronized
    fun add(owner: O, item: T) {
        val items = itemsByOwner.getOrPut(owner) { ArrayList() }
        if (items.none { it === item }) items.add(item)
    }

    /** Removes [item] from [owner] only. */
    @Synchronized
    fun remove(owner: O, item: T) {
        val items = itemsByOwner[owner] ?: return
        items.removeAll { it === item }
        if (items.isEmpty()) itemsByOwner.remove(owner)
    }

    /** Removes [item] from every owner. */
    @Synchronized
    fun remove(item: T) {
        val iterator = itemsByOwner.values.iterator()
        while (iterator.hasNext()) {
            val items = iterator.next()
            items.removeAll { it === item }
            if (items.isEmpty()) iterator.remove()
        }
    }

    /** Forgets [owner] and returns the items it held. */
    @Synchronized
    fun removeOwner(owner: O): List<T> = itemsByOwner.remove(owner).orEmpty()

    /** True while any owner still holds [item]. */
    @Synchronized
    fun isHeld(item: T): Boolean = itemsByOwner.values.any { items -> items.any { it === item } }

    /** Forgets everything and returns every item once. */
    @Synchronized
    fun clear(): List<T> {
        val all = ArrayList<T>()
        itemsByOwner.values.flatten().forEach { item -> if (all.none { it === item }) all.add(item) }
        itemsByOwner.clear()
        return all
    }
}
