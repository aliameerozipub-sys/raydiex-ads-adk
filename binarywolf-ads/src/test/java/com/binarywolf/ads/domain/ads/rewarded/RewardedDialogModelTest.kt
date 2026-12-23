package com.binarywolf.ads.domain.ads.rewarded

import com.binarywolf.ads.domain.model.LoadingDialogModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The rewarded loading dialog used to drop LoadingDialogModel.lottieUrl. */
class RewardedDialogModelTest {
    @Test
    fun keepsTheAppsModelIncludingLottieUrl() {
        val model = LoadingDialogModel(text = "Please wait", lottieUrl = "https://example.com/loading.json", cancelable = true)
        val shown = rewardedDialogModel(model)
        assertEquals(model, shown)
        assertEquals("https://example.com/loading.json", shown.lottieUrl)
    }

    @Test
    fun nullModelGivesATextOnlyDialog() {
        val shown = rewardedDialogModel(null)
        assertEquals("Loading Ad...", shown.text)
        assertNull(shown.lottieRes)
        assertNull(shown.lottieUrl)
        assertEquals(0.5f, shown.backgroundDimAmount)
    }
}
