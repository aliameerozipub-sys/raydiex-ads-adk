package com.binarywolf.ads.domain.utils

import android.content.Context
import android.util.Log

/** Debug helper: only writes a log line, no Toast is shown. */
fun Context.showToast(message: String) {
    Log.d("Toast", message)
}
