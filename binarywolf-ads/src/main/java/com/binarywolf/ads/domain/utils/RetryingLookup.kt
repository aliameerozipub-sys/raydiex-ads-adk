package com.binarywolf.ads.domain.utils

/**
 * Looks a value up on every [get] until it is found, then keeps it. A miss is not final, so a
 * dependency that starts after the SDK (Firebase) is picked up on the next call.
 */
internal class RetryingLookup<T : Any>(
    private val lookup: () -> T?,
    private val onFirstMiss: () -> Unit = {},
    private val onFoundAfterMiss: () -> Unit = {},
) {
    /** The value once found; null until then. Never triggers a lookup. */
    @Volatile var current: T? = null
        private set

    private var missed = false

    fun get(): T? {
        current?.let { return it }
        synchronized(this) {
            current?.let { return it }
            val found = lookup()
            if (found == null) {
                if (!missed) {
                    missed = true
                    onFirstMiss()
                }
                return null
            }
            current = found
            if (missed) onFoundAfterMiss()
            return found
        }
    }
}
