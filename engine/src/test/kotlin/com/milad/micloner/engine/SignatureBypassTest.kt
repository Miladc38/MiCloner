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

    @Test
    fun malformedSigningBlockReturnsEmpty() {
        val d = File("build/v180-sig-bad").apply { deleteRecursively(); mkdirs() }
        val bad = File(d, "bad.apk")
        java.util.zip.ZipOutputStream(bad.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("classes.dex"))
            z.write(ByteArray(8))
            z.closeEntry()
        }
        val raw = bad.readBytes()
        // Craft a minimal APK Sig Block 42 with a bogus oversized pair length.
        val cdOffset = raw.indexOfEocdCdOffset()
        val buf = java.nio.ByteBuffer.allocate(raw.size + 40).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put(raw, 0, cdOffset)
        buf.putLong(32L)
        buf.putLong(0x7109871aL)
        buf.putLong(32L)
        buf.put("APK Sig Block 42".toByteArray(Charsets.US_ASCII))
        buf.put(raw, cdOffset, raw.size - cdOffset)
        val out = buf.array()
        // Update EOCD CD offset (+40).
        val eocd = out.size - 22
        java.nio.ByteBuffer.wrap(out).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(eocd + 16, cdOffset + 40)
        val badFile = File(d, "bad-sigblock.apk").apply { writeBytes(out) }
        assertTrue(OriginalSignature.certificates(badFile).isEmpty())
    }

    private fun ByteArray.indexOfEocdCdOffset(): Int {
        val b = java.nio.ByteBuffer.wrap(this).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return b.getInt(size - 22 + 16)
    }
}
