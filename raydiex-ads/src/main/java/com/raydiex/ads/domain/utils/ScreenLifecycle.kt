package com.raydiex.ads.domain.utils

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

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

/**
 * True while this screen is visible (started). A full-screen ad must not open otherwise: the user has
 * left the app or moved on to another screen. A plain Activity, which has no lifecycle of its own,
 * counts as visible while the app is.
 */
internal fun Activity.isOnScreen(): Boolean {
    if (isDestroyed) return false
    val owner = this as? LifecycleOwner ?: ProcessLifecycleOwner.get()
    return owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
}
