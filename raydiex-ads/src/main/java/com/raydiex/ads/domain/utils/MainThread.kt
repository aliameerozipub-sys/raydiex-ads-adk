package com.raydiex.ads.domain.utils

import android.os.Handler
import android.os.Looper

private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

/** Runs [block] on the main thread, after what is already queued there. */
internal fun postToMain(block: () -> Unit) {
    mainHandler.post { block() }
}

/** Runs [block] now when on the main thread, else posts it to the main thread. */
fun onMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post { block() }
}
