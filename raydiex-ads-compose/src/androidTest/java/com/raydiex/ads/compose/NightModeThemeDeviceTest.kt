package com.raydiex.ads.compose

import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Native templates are inflated with the app's own theme, in the night mode the slot asks for. */
@RunWith(AndroidJUnit4::class)
class NightModeThemeDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun Context.background(): Int =
        TypedValue().also { theme.resolveAttribute(android.R.attr.colorBackground, it, true) }.data

    @Test
    fun theAppsThemeIsKept() {
        val dark = ContextThemeWrapper(context, android.R.style.Theme_Material)
        assertEquals(dark.background(), dark.withNightMode(true).background())
        assertEquals(dark.background(), dark.withNightMode(false).background())
    }

    @Test
    fun aDayNightThemeFollowsTheChosenMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val dayNight = ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_DayNight)
        assertNotEquals(dayNight.withNightMode(true).background(), dayNight.withNightMode(false).background())
    }
}
