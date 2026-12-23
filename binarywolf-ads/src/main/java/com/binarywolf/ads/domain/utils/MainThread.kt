package com.binarywolf.ads.domain.utils

import android.os.Handler
import android.os.Looper

private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

/** Runs [block] now when on the main thread, else posts it to the main thread. */
fun onMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post { block() }
}
