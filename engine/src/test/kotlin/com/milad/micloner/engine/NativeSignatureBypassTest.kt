package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/**
 * v1.9.7 generic native self-signature bypass: every embedded form of the ORIGINAL signer cert is swapped to the clone's
 * own, in place (same length), with no per-app constant.
 */
class NativeSignatureBypassTest {
    private val orig = ByteArray(300) { (it * 3 + 1).toByte() }   // stands in for the original signer cert DER
    private val clone = ByteArray(300) { (it * 7 + 5).toByte() }  // the clone's own cert DER (same length here)

    private fun sha(algo: String, b: ByteArray) = MessageDigest.getInstance(algo).digest(b)
    private fun hexU(b: ByteArray) = b.joinToString("") { "%02X".format(it) }
    private fun hexL(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun colonU(b: ByteArray) = b.joinToString(":") { "%02X".format(it) }

    @Test
    fun swapsEveryCommonFormInPlace() {
        val oSha1U = hexU(sha("SHA-1", orig)).toByteArray(Charsets.US_ASCII)      // Nagram jni/integrity style
        val oSha256L = hexL(sha("SHA-256", orig)).toByteArray(Charsets.US_ASCII)
        val oSha256Raw = sha("SHA-256", orig)                                      // memcmp style (darvincisec)
        val oSha256B64 = Base64.getEncoder().encodeToString(sha("SHA-256", orig)).toByteArray(Charsets.US_ASCII)
        val oSha256Colon = colonU(sha("SHA-256", orig)).toByteArray(Charsets.US_ASCII) // keytool style

        val so = "head".toByteArray() + oSha1U + byteArrayOf(0) + oSha256L + byteArrayOf(0) +
            oSha256Raw + "x".toByteArray() + oSha256B64 + byteArrayOf(0) + oSha256Colon + "tail".toByteArray()

        assertTrue(NativeSignatureBypass.containsAny(so, listOf(orig)))
        val r = NativeSignatureBypass.patch(so, listOf(orig), clone)
        assertEquals(so.size, r.bytes!!.size)                 // every swap is in place
        assertTrue("expected several hits, got ${r.hits.size}", r.hits.size >= 5)

        val out = String(r.bytes!!, Charsets.ISO_8859_1)
        // the clone's forms are now present...
        assertTrue(out.contains(hexU(sha("SHA-1", clone))))
        assertTrue(out.contains(hexL(sha("SHA-256", clone))))
        assertTrue(out.contains(Base64.getEncoder().encodeToString(sha("SHA-256", clone))))
        assertTrue(out.contains(colonU(sha("SHA-256", clone))))
        // ...and the original forms are gone.
        assertFalse(out.contains(hexU(sha("SHA-1", orig))))
        assertFalse(out.contains(hexL(sha("SHA-256", orig))))
    }

    @Test
    fun noFingerprintIsNoOp() {
        val so = "a plain library with no signing fingerprint inside".toByteArray(Charsets.US_ASCII)
        assertFalse(NativeSignatureBypass.containsAny(so, listOf(orig)))
        assertNull(NativeSignatureBypass.patch(so, listOf(orig), clone).bytes)
    }

    @Test
    fun emptyOriginalIsNoOp() {
        assertNull(NativeSignatureBypass.patch(ByteArray(100), emptyList(), clone).bytes)
    }

    @Test
    fun doesNotDoubleReplaceClaimedRanges() {
        val oSha256Hex = hexL(sha("SHA-256", orig)).toByteArray(Charsets.US_ASCII)
        val cSha256Hex = hexL(sha("SHA-256", clone)).toByteArray(Charsets.US_ASCII)
        val so = "pre:".toByteArray() + oSha256Hex + ":mid:".toByteArray() + cSha256Hex + ":end".toByteArray()
        val r = NativeSignatureBypass.patch(so, listOf(orig, clone), clone)
        val out = String(r.bytes!!, Charsets.ISO_8859_1)
        val expected = "pre:" + hexL(sha("SHA-256", clone)) + ":mid:" + hexL(sha("SHA-256", clone)) + ":end"
        assertEquals(expected, out)
    }
}
