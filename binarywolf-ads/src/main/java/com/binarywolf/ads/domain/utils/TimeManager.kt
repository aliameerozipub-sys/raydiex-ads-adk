package com.binarywolf.ads.domain.utils

import android.os.SystemClock
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The interstitial pacing clock. */
object TimeManager {
    private const val TAG = "MediationModule"

    /** Monotonic, so changing the phone's time does not affect pacing. Replaced in tests. */
    internal var clock: () -> Long = { SystemClock.elapsedRealtime() }

    private var isRunning = false
    private var startTime = 0L

    fun setStartTime(value: Int) {
        startTime = value.toLong()
    }

    @JvmStatic
    fun getInstance(): TimeManager = this

    fun start() {
        if (!isRunning) {
            Log.d(TAG, "TimeManager started")
            isRunning = true
            startTime = clock()
        } else {
            Log.d(TAG, "TimeManager is already running")
        }
    }

    fun stop() {
        if (isRunning) {
            Log.d(TAG, "TimeManager stopped")
            isRunning = false
        } else {
            Log.d(TAG, "TimeManager is not running")
        }
    }

    fun reset() {
        Log.d(TAG, "TimeManager reset")
        isRunning = true
        startTime = clock()
    }

    fun getCurrentTime(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    fun getElapsedTime(): Long = if (isRunning) clock() - startTime else 0L

    fun getElapsedTimeInSecs(): Long = if (isRunning) (clock() - startTime) / 1000 else 0L
}
