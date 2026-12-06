package io.github.gcbond.openhc.update

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReleaseIdentityTest {
    @Test
    fun ordersNumericTestsAndStableRelease() {
        val test9 = assertNotNull(ReleaseVersion.parse("v0.3.3-wmex5-test9"))
        val test11 = assertNotNull(ReleaseVersion.parse("v0.3.3-wmex5-test11"))
        val current = assertNotNull(ReleaseVersion.parse("0.3.3-wmex5-test12"))
        val stable = assertNotNull(ReleaseVersion.parse("v0.3.3"))
        assertTrue(test9 < test11)
        assertTrue(test11 < current)
        assertTrue(current < stable)
    }

    @Test
    fun limitsApkUrlsToReleaseRepositoryAndGitHubCdn() {
        val tag = "v0.3.3-wmex5-test11"
        val name = "OpenHC-WMEX5-0.3.3-test11-armv7.apk"
        val url = URI("https://github.com/naojiren/OpenHC-WMEX5/releases/download/$tag/$name")
        val apk = ReleaseApk(tag, assertNotNull(ReleaseVersion.parse(tag)), name, url, 12L, null)
        assertTrue(ReleaseUrls.asset(url, tag, name))
        assertTrue(ReleaseUrls.redirect(URI("https://release-assets.githubusercontent.com/example?sig=test"), apk))
        assertFalse(ReleaseUrls.redirect(URI("http://release-assets.githubusercontent.com/example"), apk))
        assertFalse(ReleaseUrls.redirect(URI("https://github.com.example.org/example"), apk))
        assertFalse(ReleaseUrls.redirect(URI("https://github.com/another/OpenHC-WMEX5/releases/download/$tag/$name"), apk))
        assertFalse(ReleaseUrls.redirect(URI("https://user@release-assets.githubusercontent.com/example"), apk))
    }
}
