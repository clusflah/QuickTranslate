package com.quicktranslate.app

import com.quicktranslate.app.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun `isNewer compares semantic version numbers properly`() {
        assertTrue(AppUpdater.isNewer("v1.0.8", "1.0.7"))
        assertTrue(AppUpdater.isNewer("v1.10.0", "1.9.2"))
        assertTrue(AppUpdater.isNewer("2.0.0", "1.9.9"))
        assertTrue(AppUpdater.isNewer("v1.0.7.1", "1.0.7"))

        assertFalse(AppUpdater.isNewer("v1.0.7", "1.0.7"))
        assertFalse(AppUpdater.isNewer("1.0.6", "1.0.7"))
        assertFalse(AppUpdater.isNewer("v0.9.9", "1.0.0"))
    }

    @Test
    fun `pickQuickTranslateAsset prefers QuickTranslate prefixed apk and falls back to any apk`() {
        assertEquals(
            "QuickTranslate-v1.0.8.apk",
            AppUpdater.pickQuickTranslateAsset(listOf("checksums.txt", "QuickTranslate-v1.0.8.apk"))
        )
        assertEquals(
            "QuickTranslate-v1.0.8.apk",
            AppUpdater.pickQuickTranslateAsset(listOf("other.apk", "QuickTranslate-v1.0.8.apk"))
        )
        assertEquals(
            "app-release.apk",
            AppUpdater.pickQuickTranslateAsset(listOf("README.md", "app-release.apk"))
        )
        assertNull(AppUpdater.pickQuickTranslateAsset(listOf("checksums.txt", "notes.md")))
    }
}
