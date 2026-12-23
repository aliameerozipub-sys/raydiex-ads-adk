package com.binarywolf.ads.domain.utils

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/** Named stopwatches based on [SystemClock.elapsedRealtime]. */
object LoadTimeCalculator {
    private const val TAG = "LoadTimeCalculator"
    private const val DEFAULT = "default"

    private data class TimerState(var startMark: Long, var accumulated: Long, var paused: Boolean)

    private val timers = ConcurrentHashMap<String, TimerState>()

    private fun now(): Long = SystemClock.elapsedRealtime()

    private fun TimerState.total(): Long = if (paused) accumulated else accumulated + (now() - startMark)

    @JvmStatic
    @JvmOverloads
    fun start(key: String = DEFAULT) {
        if (timers.containsKey(key)) {
            Log.w(TAG, "start($key): already running — ignoring. Use reset() to restart.")
            return
        }
        timers[key] = TimerState(now(), 0L, false)
    }

    @JvmStatic
    @JvmOverloads
    fun pause(key: String = DEFAULT): Long {
        val state = timers[key] ?: return -1L
        if (state.paused) return state.accumulated
        state.accumulated += now() - state.startMark
        state.paused = true
        return state.accumulated
    }

    @JvmStatic
    @JvmOverloads
    fun resume(key: String = DEFAULT) {
        val state = timers[key]
        if (state == null) {
            Log.w(TAG, "resume($key): no timer found — call start() first.")
            return
        }
        if (state.paused) {
            state.startMark = now()
            state.paused = false
        }
    }

    @JvmStatic
    @JvmOverloads
    fun reset(key: String = DEFAULT) {
        timers[key] = TimerState(now(), 0L, false)
    }

    @JvmStatic
    @JvmOverloads
    fun stop(key: String = DEFAULT): Long = timers.remove(key)?.total() ?: -1L

    @JvmStatic
    @JvmOverloads
    fun getElapsedMs(key: String = DEFAULT): Long = timers[key]?.total() ?: -1L

    @JvmStatic
    @JvmOverloads
    fun getElapsedSecs(key: String = DEFAULT): Double {
        val ms = getElapsedMs(key)
        return if (ms < 0) -1.0 else ms / 1000.0
    }

    @JvmStatic
    @JvmOverloads
    fun isRunning(key: String = DEFAULT): Boolean = timers[key]?.paused == false

    @JvmStatic
    @JvmOverloads
    fun stopAndLog(key: String = DEFAULT, label: String = key): Long {
        val ms = stop(key)
        if (ms < 0) {
            Log.w(TAG, "stopAndLog($key): no timer was running.")
        } else {
            Log.d(TAG, "$label load time: ${ms}ms (${ms / 1000.0}s)")
        }
        return ms
    }
}
