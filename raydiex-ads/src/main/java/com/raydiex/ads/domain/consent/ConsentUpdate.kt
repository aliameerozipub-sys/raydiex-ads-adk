package com.raydiex.ads.domain.consent

/**
 * Tracks UMP's consent info update, so the consent form is asked for only when UMP knows whether one is
 * needed: asked earlier, UMP answers "No available form can be built". Main thread only.
 */
internal class ConsentUpdate {
    private var running = 0
    private val waiting = ArrayList<() -> Unit>()

    fun started() {
        running++
    }

    /** The update ended, with or without an error. */
    fun finished() {
        if (running > 0) running--
        if (running > 0) return
        val calls = waiting.toList()
        waiting.clear()
        calls.forEach { it() }
    }

    /**
     * Runs [block] once: now when no update is running, else when it ends, or when the function passed to
     * [onTimeout] is called, whichever comes first.
     */
    fun whenFinished(onTimeout: (giveUp: () -> Unit) -> Unit, block: () -> Unit) {
        if (running == 0) {
            block()
            return
        }
        var done = false
        val once = {
            if (!done) {
                done = true
                block()
            }
        }
        waiting.add(once)
        onTimeout(once)
    }
}
