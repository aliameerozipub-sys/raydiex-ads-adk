package com.binarywolf.ads.domain.resources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every bundled native template must be able to register its ad (Next-Gen NativeAdView root and a
 * MediaView `ad_media`), and must have an "Ad" badge that Remote Config colours can style.
 */
class NativeTemplatesTest {
    private val templates = listOf(
        "admob_small_native_media",
        "admob_large_native_media",
        "admob_native_banner_type",
        "admob_native_fullscreen",
    )

    /** Keep in sync with NativeAdLoader.AD_BADGE_IDS. */
    private val badgeIds = setOf("ad_label", "adText", "tvAd", "textView17")

    private fun elements(name: String): List<Element> {
        val file = File("src/main/res/layout/$name.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.id(): String? = getAttribute("android:id").takeIf { it.isNotEmpty() }?.substringAfter("/")

    @Test
    fun everyTemplateCanRegisterItsAd() {
        for (name in templates) {
            val all = elements(name)
            assertEquals(name, "com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView", all.first().tagName)
            val media = all.filter { it.id() == "ad_media" }
            assertEquals("$name needs exactly one ad_media", 1, media.size)
            assertEquals(name, "com.google.android.libraries.ads.mobile.sdk.nativead.MediaView", media.single().tagName)
        }
    }

    @Test
    fun everyTemplateHasAnAdBadgeTheSdkCanStyle() {
        for (name in templates) {
            assertTrue("$name has no Ad badge id", elements(name).any { it.id() in badgeIds })
        }
    }
}
