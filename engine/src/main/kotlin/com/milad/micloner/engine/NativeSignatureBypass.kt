package com.milad.micloner.engine

import java.security.MessageDigest
import java.util.Base64

/**
 * v1.9.7 GENERIC native self-signature-check bypass — the `.so` side of "Bypass signature check".
 *
 * Problem (general, not one app): many apps move their tamper/signature check out of Java into C/C++ (NDK) so a
 * PackageManager hook or a Java patch can't touch it. Two native patterns exist (confirmed across Magisk, brevent/genuine,
 * darvincisec/DetectTamper, L-JINBIN, the Nagram jni/integrity check, and the kanxue/juejin write-ups):
 *   A) JNI-reflection: the library calls PackageManager.getPackageInfo(...).signatures via JNI, hashes the bytes in
 *      native, and compares. The Java side's reported certificate is what it hashes → our existing helper (sig.orig,
 *      reports the ORIGINAL certificate) already satisfies this one.
 *   B) Self-parse: the library opens its OWN apk file (open/openat/pread, or syscall to dodge libc hooks), walks the ZIP
 *      to the "APK Sig Block 42" signing block, pulls the signer certificate, hashes it (MD5/SHA-1/SHA-256) and compares
 *      to a value baked into the library. (B) ignores PackageManager entirely, so the helper can't help it; the clone is
 *      re-signed, the hash differs, and the check fails — often in JNI_OnLoad, so the library won't even load and the app
 *      hangs on its icon.
 *
 * This class defeats (B) GENERICALLY, for any app, without a per-app constant. The engine already extracts the app's
 * ORIGINAL signer certificate(s) ([OriginalSignature]) and knows the clone's OWN signing certificate. A native self-check
 * embeds the ORIGINAL certificate's fingerprint (or raw DER) somewhere in the `.so`. So we:
 *   1. compute the original cert's fingerprint in every common on-device encoding ([encodings]);
 *   2. scan each native .so library for those exact byte sequences;
 *   3. overwrite each hit with the SAME encoding of the CLONE's certificate, in place (identical length ⇒ every offset
 *      stays valid, no relink).
 * The native check then recomputes the clone's own fingerprint, compares it to the patched value, and passes. If an app
 * embeds no recognizable form of its original fingerprint (e.g. it derives the expected value at runtime, or stores only
 * a salted/custom hash), nothing matches and we leave the library untouched — never a blind edit.
 *
 * Covered encodings of the signer-certificate DER: MD5, SHA-1, SHA-256 — as lower/upper hex, colon-separated upper hex
 * (keytool style), and Base64; plus the raw certificate DER itself and its Base64 (the "report the whole cert" style).
 * Nothing here beats Play Integrity / SafetyNet, online licensing, or a check whose expected value is fetched from a
 * server — those are not in the APK to patch.
 */
object NativeSignatureBypass {

    /** One searchable form of a certificate: the bytes to find and a label for reporting. */
    class Form(val label: String, val bytes: ByteArray)

    /** Every on-device encoding of [certDer] a native check is likely to embed, longest first (match the most specific). */
    fun encodings(certDer: ByteArray): List<Form> {
        val out = ArrayList<Form>()
        // Raw certificate (the "bake the whole DER" style) and its Base64.
        out += Form("cert-der", certDer)
        out += Form("cert-der-b64-ascii", Base64.getEncoder().encodeToString(certDer).toByteArray(Charsets.US_ASCII))
        for (algo in listOf("MD5", "SHA-1", "SHA-256")) {
            val d = MessageDigest.getInstance(algo).digest(certDer)
            out += Form("$algo-hex-lower", hex(d, false, false).toByteArray(Charsets.US_ASCII))
            out += Form("$algo-hex-upper", hex(d, true, false).toByteArray(Charsets.US_ASCII))
            out += Form("$algo-hex-upper-colon", hex(d, true, true).toByteArray(Charsets.US_ASCII))
            out += Form("$algo-hex-lower-colon", hex(d, false, true).toByteArray(Charsets.US_ASCII))
            out += Form("$algo-b64-ascii", Base64.getEncoder().encodeToString(d).toByteArray(Charsets.US_ASCII))
            out += Form("$algo-raw", d) // raw digest bytes compared with memcmp
        }
        // Longest needles first so a SHA-256 hit isn't pre-empted by a shorter overlapping match.
        return out.sortedByDescending { it.bytes.size }
    }

    class Hit(val form: String, val offset: Int)
    class Result(val bytes: ByteArray?, val hits: List<Hit>)

    /**
     * Replace, in [so], every embedded form of any ORIGINAL certificate in [originalCerts] with the matching form of the
     * clone's own [cloneCert], in place. Returns new bytes + the hits, or null bytes when nothing matched.
     *
     * Same-length guarantee: a given encoding has the same length for any certificate (hashes are fixed size; hex/Base64
     * of a fixed-size hash are fixed size), so every replacement is byte-for-byte in place. The raw-DER form is only
     * patched when the two certificates' DER happen to be the same length (same key size + comparable fields); otherwise
     * that one form is skipped — a different-length DER can't be swapped without shifting offsets.
     */
    fun patch(so: ByteArray, originalCerts: List<ByteArray>, cloneCert: ByteArray): Result {
        if (originalCerts.isEmpty()) return Result(null, emptyList())
        val cloneForms = encodings(cloneCert).associateBy { it.label }
        var work: ByteArray? = null
        val hits = ArrayList<Hit>()
        val claimed = ArrayList<IntRange>() // byte ranges already replaced, so overlapping shorter forms are skipped
        for (orig in originalCerts) {
            for (form in encodings(orig)) {
                val repl = cloneForms[form.label] ?: continue
                if (repl.bytes.size != form.bytes.size) continue // not an in-place swap (only the raw-DER form can differ)
                if (form.bytes.size < MIN_NEEDLE) continue        // too short to be a confident, unique match
                val buf = work ?: so
                var from = 0
                while (true) {
                    val at = indexOf(buf, form.bytes, from)
                    if (at < 0) break
                    val range = at until (at + form.bytes.size)
                    if (claimed.any { it.first <= range.last && range.first <= it.last }) { from = at + 1; continue }
                    val w = (work ?: so.copyOf()).also { work = it }
                    System.arraycopy(repl.bytes, 0, w, at, repl.bytes.size)
                    claimed += range
                    hits += Hit(form.label, at)
                    from = at + repl.bytes.size
                }
            }
        }
        return Result(work, hits)
    }

    /** Cheap pre-check: does [so] embed any recognizable form of any original certificate? */
    fun containsAny(so: ByteArray, originalCerts: List<ByteArray>): Boolean {
        for (orig in originalCerts) for (form in encodings(orig)) {
            if (form.bytes.size >= MIN_NEEDLE && indexOf(so, form.bytes, 0) >= 0) return true
        }
        return false
    }

    private const val MIN_NEEDLE = 16 // MD5 raw / 32-char hex and up; avoids coincidental short matches

    private fun hex(b: ByteArray, upper: Boolean, colon: Boolean): String {
        val fmt = if (upper) "%02X" else "%02x"
        val sb = StringBuilder(b.size * (if (colon) 3 else 2))
        for ((i, x) in b.withIndex()) {
            if (colon && i > 0) sb.append(':')
            sb.append(String.format(fmt, x))
        }
        return sb.toString()
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, start: Int): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        val first = needle[0]
        outer@ for (i in start..haystack.size - needle.size) {
            if (haystack[i] != first) continue
            for (j in 1 until needle.size) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
