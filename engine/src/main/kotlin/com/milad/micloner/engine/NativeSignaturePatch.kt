package com.milad.micloner.engine

import java.security.MessageDigest

/**
 * v1.9.7 native (NDK) self-signature check bypass — the `.so` side of "Bypass signature check".
 *
 * Some apps verify their own signing certificate in C/C++ at `JNI_OnLoad`, not in Java. A well-known example is the
 * Nagram / Telegram-fork integrity check (TMessagesProj/jni/integrity): `JNI_OnLoad` of the main library calls
 * `verifySign()`, which opens the app's own APK, parses the APK Signing Block v2, SHA-1s the signer certificate, upper-
 * cases the hex and `strcmp`s it against a hard-coded constant. On a re-signed clone the hash differs, `JNI_OnLoad`
 * returns `JNI_ERR`, the native library fails to load and the app hangs on its icon. Java PackageManager spoofing (the
 * helper used by the other half of this option) cannot help, because the check reads the APK file directly.
 *
 * The fix is a same-length byte patch: the expected hash is a fixed-length ASCII string in the library's `.rodata`, so
 * we overwrite it with the hash of the clone's OWN signing certificate. The native check then computes the clone's hash,
 * compares it to the patched constant, matches, and the library loads. Same length ⇒ every address stays valid, nothing
 * is relinked — exactly like the engine's other same-length native patches.
 *
 * It is keyed to known constants only ([KNOWN]), so it never touches an unrelated string. Add a new app by adding its
 * constant and the hash algorithm it uses. Nothing here beats Play Integrity / SafetyNet, server-side checks, or a
 * native check that derives its expected value at runtime instead of embedding it.
 */
object NativeSignaturePatch {
    enum class Algo { SHA1_HEX_UPPER }

    /** A hard-coded expected-signature constant an app embeds in a `.so`, and how its replacement is derived. */
    data class Known(val app: String, val constant: String, val algo: Algo)

    val KNOWN: List<Known> = listOf(
        // Nagram / Telegram forks using jni/integrity (verifySign): SHA-1 of the signer cert DER, upper-case hex.
        Known("Nagram", "3A0F57FE06485D0B90D0ACD990E3A30328E3988D", Algo.SHA1_HEX_UPPER),
    )

    /** The hash of [certDer] in the shape [algo] expects (what the native check will compute for the clone). */
    fun expected(algo: Algo, certDer: ByteArray): String = when (algo) {
        Algo.SHA1_HEX_UPPER -> MessageDigest.getInstance("SHA-1").digest(certDer)
            .joinToString("") { "%02X".format(it) }
    }

    class Result(val bytes: ByteArray?, val app: String?, val count: Int)

    /** True when [so] holds any known embedded signature constant (cheap pre-check). */
    fun containsKnown(so: ByteArray): Boolean = KNOWN.any { indexOf(so, it.constant.toByteArray(Charsets.US_ASCII), 0) >= 0 }

    /**
     * Replace every known embedded expected-signature constant in [so] with the hash of [certDer] (the clone's own
     * signing certificate). Returns null bytes when nothing matched. Only same-length replacements are applied.
     */
    fun patch(so: ByteArray, certDer: ByteArray): Result {
        var out: ByteArray? = null
        var app: String? = null
        var count = 0
        for (k in KNOWN) {
            val needle = k.constant.toByteArray(Charsets.US_ASCII)
            val repl = expected(k.algo, certDer).toByteArray(Charsets.US_ASCII)
            if (repl.size != needle.size) continue // must be a same-length in-place patch
            val buf = out ?: so
            var from = 0
            var hitHere = 0
            val work = buf.copyOf()
            while (true) {
                val at = indexOf(work, needle, from)
                if (at < 0) break
                System.arraycopy(repl, 0, work, at, repl.size)
                from = at + repl.size
                hitHere++
            }
            if (hitHere > 0) { out = work; count += hitHere; app = app ?: k.app }
        }
        return Result(out, app, count)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, start: Int): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in start..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
