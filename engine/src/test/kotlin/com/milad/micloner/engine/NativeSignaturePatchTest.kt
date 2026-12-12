package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * v1.9.7 native self-signature patch: known constants are 40-char upper-hex, the replacement is the clone cert's SHA-1
 * (same length), and a library with no known constant is left untouched.
 */
class NativeSignaturePatchTest {
    @Test
    fun nagramConstantIsRegistered() {
        val k = NativeSignaturePatch.KNOWN.firstOrNull { it.app == "Nagram" }
        assertNotNull(k)
        assertEquals(40, k!!.constant.length)
        assertEquals(k.constant, k.constant.uppercase())
    }

    @Test
    fun replacementIsSameLengthHash() {
        val cert = ByteArray(200) { it.toByte() }
        val repl = NativeSignaturePatch.expected(NativeSignaturePatch.Algo.SHA1_HEX_UPPER, cert)
        val want = MessageDigest.getInstance("SHA-1").digest(cert).joinToString("") { "%02X".format(it) }
        assertEquals(40, repl.length)
        assertEquals(want, repl)
    }

    @Test
    fun patchesKnownConstantInPlace() {
        val cert = ByteArray(64) { (it * 7).toByte() }
        val k = NativeSignaturePatch.KNOWN.first { it.app == "Nagram" }
        val pre = "xx".toByteArray(Charsets.US_ASCII)
        val body = (pre + k.constant.toByteArray(Charsets.US_ASCII) + "\u0000yy".toByteArray(Charsets.US_ASCII))
        assertTrue(NativeSignaturePatch.containsKnown(body))
        val r = NativeSignaturePatch.patch(body, cert)
        assertNotNull(r.bytes)
        assertEquals(1, r.count)
        assertEquals("Nagram", r.app)
        assertEquals(body.size, r.bytes!!.size) // same length, in place
        val want = NativeSignaturePatch.expected(k.algo, cert).toByteArray(Charsets.US_ASCII)
        val got = r.bytes!!.copyOfRange(pre.size, pre.size + want.size)
        assertEquals(String(want), String(got))
    }

    @Test
    fun noKnownConstantIsNoOp() {
        val body = "just some .rodata with no signature".toByteArray(Charsets.US_ASCII)
        assertFalse(NativeSignaturePatch.containsKnown(body))
        assertNull(NativeSignaturePatch.patch(body, ByteArray(10)).bytes)
    }
}
