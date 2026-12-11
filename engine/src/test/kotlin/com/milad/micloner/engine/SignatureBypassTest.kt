package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.zip.ZipFile

/**
 * v1.8.0 "Bypass signature check": the engine reads the ORIGINAL signing certificate from the source APK and bakes it
 * into the clone's helper (stub.properties `sig.bypass` / `sig.orig`). The on-device part (`SigKill`) is Android-only
 * and not unit-tested here; this proves the engine plumbing and that the original cert (not the clone's key) is baked.
 */
class SignatureBypassTest {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    @Test
    fun originalSignatureReadsSourceCert() {
        val certs = OriginalSignature.certificates(sample)
        assertTrue("sample APK has at least one signer certificate", certs.isNotEmpty())
        val b64 = OriginalSignature.derBase64(sample)!!
        val first = b64.split(";").first()
        assertArrayEquals("base64 round-trips the DER", certs.first(), Base64.getDecoder().decode(first))
    }

    @Test
    fun cloneBakesOriginalCertIntoHelper() = runBlocking {
        val d = File("build/v180-sig").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(d, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val spec = DataStubSpec(stubDex.readBytes(), "com.milad.micloner", "ab".repeat(32))
        val ev = CloneEngine(key).clone(
            CloneRequest(
                listOf(sample), "com.example.hello.clone8",
                dataStub = spec, stubProvider = false, bypassSignature = true,
                stubProps = mapOf("sig.bypass" to "1"),
            ), d,
        ).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        val apk = ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.single()

        val props = java.util.Properties().apply { ZipFile(apk).use { z -> load(z.getInputStream(z.getEntry(StubInjector.CONFIG_PATH))) } }
        assertEquals("1", props.getProperty("sig.bypass"))
        val orig = props.getProperty("sig.orig")
        assertTrue("sig.orig is present", !orig.isNullOrEmpty())

        // The baked cert must be the ORIGINAL source cert, not the clone's (different) re-signing key.
        val bakedDer = Base64.getDecoder().decode(orig!!.split(";").first())
        assertArrayEquals(OriginalSignature.certificates(sample).first(), bakedDer)
        assertTrue(ApkVerifier.Builder(apk).build().verify().isVerified)
    }
}
