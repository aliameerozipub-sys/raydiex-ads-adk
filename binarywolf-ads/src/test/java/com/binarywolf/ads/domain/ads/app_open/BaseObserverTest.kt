package com.binarywolf.ads.domain.ads.app_open

import android.app.Activity
import android.app.Application
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Resume ads stopped when a background screen (e.g. the splash) was destroyed after the next one opened. */
class BaseObserverTest {
    private class TestObserver(application: Application) : BaseObserver(application) {
        val current: Activity? get() = currentActivity
    }

    @Test
    fun destroyingAnotherScreenKeepsTheCurrentOne() {
        val observer = TestObserver(Application())
        val splash = Activity()
        val main = Activity()

        observer.onActivityResumed(splash)
        observer.onActivityResumed(main)
        observer.onActivityDestroyed(splash)
        assertSame(main, observer.current)

        observer.onActivityDestroyed(main)
        assertNull(observer.current)
    }
}
