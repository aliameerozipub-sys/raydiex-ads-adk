package com.raydiex.ads.domain.utils

/**
 * The preload buffers a loader has started, by ad unit. Google's preloader keeps retrying after a failure,
 * so a failed session stays started (a retry may still fill it) but no longer counts as loading: nobody
 * should wait for it, and the next load request starts a new session. Results of a stopped session are ignored.
 */
internal class PreloadSessions {
    private class Session(var failed: Boolean = false)

    private val sessions = HashMap<String, Session>()

    /** Starts a session for [adUnitId]; pass the returned token with its results. */
    @Synchronized
    fun start(adUnitId: String): Any = Session().also { sessions[adUnitId] = it }

    @Synchronized
    fun loaded(adUnitId: String, session: Any) {
        sessions[adUnitId]?.let { if (it === session) it.failed = false }
    }

    @Synchronized
    fun failed(adUnitId: String, session: Any) {
        sessions[adUnitId]?.let { if (it === session) it.failed = true }
    }

    /** True while the session's first or next ad is on its way (or already in the buffer). */
    @Synchronized
    fun isActive(adUnitId: String): Boolean = sessions[adUnitId]?.failed == false

    /** True when a session was started and must be destroyed by the caller. */
    @Synchronized
    fun stop(adUnitId: String): Boolean = sessions.remove(adUnitId) != null

    /** Forgets every session and returns their ad units, for the caller to destroy. */
    @Synchronized
    fun stopAll(): List<String> = sessions.keys.toList().also { sessions.clear() }
}
