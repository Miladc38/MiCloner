package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.4.0 self-update from GitHub releases: version compare, release JSON, APK asset choice, signer check. */
class SelfUpdateTest {
    private val json = """
        {"tag_name":"v1.4.1","name":"Mi Cloner v1.4.1","html_url":"https://github.com/Miladx75/MiCloner/releases/tag/v1.4.1",
         "draft":false,"prerelease":false,"published_at":"2026-12-20T10:00:00Z",
         "body":"## What's new\n- **Faster** clones\n- Fix `crash`",
         "assets":[{"name":"checksums.txt","size":120,"browser_download_url":"https://x/c.txt","content_type":"text/plain"},
                   {"name":"MiCloner-v1.4.1.apk","size":5200000,"browser_download_url":"https://github.com/Miladx75/MiCloner/releases/download/v1.4.1/MiCloner-v1.4.1.apk","content_type":"application/vnd.android.package-archive"}]}
    """.trimIndent()

    @Test
    fun versionsCompareNumerically() {
        assertTrue(SelfUpdate.isNewer("v1.4.1", "1.4.0"))
        assertTrue(SelfUpdate.isNewer("1.10.0", "1.9.3"))
        assertTrue(SelfUpdate.isNewer("2.0", "1.99.99"))
        assertFalse(SelfUpdate.isNewer("v1.4.0", "1.4.0"))
        assertFalse(SelfUpdate.isNewer("1.3.2", "1.4.0"))
        assertFalse(SelfUpdate.isNewer("garbage", "1.4.0"))
        assertTrue(SelfUpdate.isNewer("1.4.0.1", "1.4.0"))
    }

    @Test
    fun parsesReleaseAndPicksTheApk() {
        val r = SelfUpdate.parseRelease(json)!!
        assertEquals("v1.4.1", r.tag)
        assertEquals("1.4.1", r.version)
        assertEquals("MiCloner-v1.4.1.apk", r.apkName)
        assertEquals(5200000L, r.apkSize)
        assertTrue(r.apkUrl!!.startsWith("https://github.com/Miladx75/MiCloner/releases/download/"))
        assertTrue(r.notes.contains("**Faster**"))
        assertNull(SelfUpdate.parseRelease("""{"tag_name":"v9","draft":true,"assets":[]}"""))
        // only github.com / objects.githubusercontent.com download hosts are accepted
        assertFalse(SelfUpdate.allowedUrl("http://github.com/x.apk"))
        assertFalse(SelfUpdate.allowedUrl("https://evil.example/x.apk"))
        assertTrue(SelfUpdate.allowedUrl("https://objects.githubusercontent.com/github-production-release-asset/1/x"))
    }

    @Test
    fun signerCheckAcceptsOnlyMiClonersReleaseCert() {
        val ours = File(System.getProperty("releaseApk") ?: "../dist/MiCloner-v1.3.2.apk")
        if (ours.isFile) {
            assertEquals(SelfUpdate.RELEASE_CERT_SHA256, SelfUpdate.signerSha256(ours))
            assertTrue(SelfUpdate.isOfficial(ours))
        }
        val other = File(javaClass.classLoader.getResource("sample.apk")!!.toURI())
        assertFalse(SelfUpdate.isOfficial(other))
    }
}
