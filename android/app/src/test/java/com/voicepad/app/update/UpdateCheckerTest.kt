package com.voicepad.app.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Version math and asset picking — the parts of the checker that must not guess. */
class UpdateCheckerTest {

    @Test
    fun `reads the leading version out of tags and version names`() {
        assertArrayEquals(intArrayOf(1, 6, 2), UpdateChecker.versionComponents("v1.6.2"))
        assertArrayEquals(intArrayOf(1, 6, 1), UpdateChecker.versionComponents("1.6.1-dev.abc"))
        assertNull(UpdateChecker.versionComponents(null))
        assertNull(UpdateChecker.versionComponents("no numbers here"))
    }

    @Test
    fun `newer is strictly greater, component by component`() {
        assertTrue(UpdateChecker.isNewer(intArrayOf(1, 6, 2), intArrayOf(1, 6, 1)))
        assertTrue(UpdateChecker.isNewer(intArrayOf(1, 7, 0), intArrayOf(1, 6, 9)))
        assertFalse(UpdateChecker.isNewer(intArrayOf(1, 6, 1), intArrayOf(1, 6, 2)))
        assertFalse(UpdateChecker.isNewer(intArrayOf(1, 6, 1), intArrayOf(1, 6, 1)))
        assertFalse(UpdateChecker.isNewer(null, intArrayOf(1, 0, 0)))
        assertFalse(UpdateChecker.isNewer(intArrayOf(1, 0, 0), null))
    }

    @Test
    fun `each app id takes its own asset`() {
        val release = GitHubRelease(
            tagName = "v1.6.2",
            version = "1.6.2",
            assets = listOf(
                ReleaseAsset("UniversalTranslator-1.6.2.apk", 100, null, "full"),
                ReleaseAsset("UniversalTranslator-1.6.2-zh-en.apk", 200, null, "zhen"),
                ReleaseAsset("UniversalTranslator-1.6.2-lite.apk", 300, null, "lite"),
            ),
        )
        assertEquals("zhen", release.assetFor("com.universaltranslator.app.zhen")?.downloadUrl)
        assertEquals("full", release.assetFor("com.universaltranslator.app")?.downloadUrl)
    }

    @Test
    fun `a release without the matching asset offers nothing`() {
        val release = GitHubRelease("v1.6.2", "1.6.2", listOf(ReleaseAsset("other.txt", 1, null, "u")))
        assertNull(release.assetFor("com.universaltranslator.app.zhen"))
        assertNull(release.assetFor("com.universaltranslator.app"))
    }
}
