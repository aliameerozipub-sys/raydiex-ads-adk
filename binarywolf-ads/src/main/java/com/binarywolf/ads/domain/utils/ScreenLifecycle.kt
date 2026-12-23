package com.binarywolf.ads.domain.utils

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle

/** Calls [onDestroyed] whenever an Activity of the app is destroyed. Register it with [registerWith]. */
internal class ActivityDestroyedCallbacks(
    private val onDestroyed: (Activity) -> Unit,
) : Application.ActivityLifecycleCallbacks {
    private var registered = false

    /** Registers once with the Application behind [context]. */
    fun registerWith(context: Context) {
        if (registered) return
        val application = context.applicationContext as? Application ?: return
        application.registerActivityLifecycleCallbacks(this)
        registered = true
    }

    override fun onActivityDestroyed(activity: Activity) = onDestroyed(activity)

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

    override fun onActivityStarted(activity: Activity) {}

    override fun onActivityResumed(activity: Activity) {}

    override fun onActivityPaused(activity: Activity) {}

    override fun onActivityStopped(activity: Activity) {}

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
}

/** The Activity behind this context (unwrapping ContextWrappers), or null for the Application. */
internal fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current != null) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
