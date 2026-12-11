package com.milad.micloner.engine

import com.milad.micloner.engine.argon2.Argon2BytesGenerator
import com.milad.micloner.engine.argon2.Argon2Parameters
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * v1.5.0 #59 password → 256-bit key for backups. PBKDF2-HMAC-SHA256 stays the default (every older Mi Cloner reads
 * it); Argon2id (RFC 9106, Bouncy Castle 1.70 generator ported in engine/argon2, MIT) is the stronger option.
 *
 * Argon2id parameters are stored in the 32-bit field older formats use for the PBKDF2 iteration count:
 * `t << 24 | log2(memory KiB) << 16 | lanes`, so the slot / header layout does not change.
 */
object PasswordKdf {
    const val PBKDF2 = "pbkdf2"
    const val ARGON2ID = "argon2id"

    /** RFC 9106 §4 second recommended option: t = 3, m = 64 MiB, p = 4. */
    const val ARGON_T = 3
    const val ARGON_MEM_EXP = 16
    const val ARGON_LANES = 4

    fun pack(t: Int = ARGON_T, memExp: Int = ARGON_MEM_EXP, lanes: Int = ARGON_LANES): Int {
        require(t in 1..10 && memExp in 10..20 && lanes in 1..16)
        return (t shl 24) or (memExp shl 16) or lanes
    }

    data class ArgonParams(val t: Int, val memExp: Int, val lanes: Int) { val memKiB: Int get() = 1 shl memExp }

    /** null when the packed value is outside the range Mi Cloner ever writes (damaged or hostile header). */
    fun unpack(v: Int): ArgonParams? {
        val t = (v ushr 24) and 0xff; val m = (v ushr 16) and 0xff; val p = v and 0xffff
        return if (t in 1..10 && m in 10..20 && p in 1..16) ArgonParams(t, m, p) else null
    }

    fun pbkdf2(pw: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations in 1..10_000_000)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw, salt, iterations, 256)).encoded
    }

    fun argon2id(pw: CharArray, salt: ByteArray, p: ArgonParams, outLen: Int = 32): ByteArray {
        val bytes = String(pw).toByteArray(Charsets.UTF_8)
        try {
            val g = Argon2BytesGenerator()
            g.init(Argon2Parameters(Argon2Parameters.ARGON2_id, Argon2Parameters.ARGON2_VERSION_13, p.t, p.memKiB, p.lanes, salt, null, null))
            val out = ByteArray(outLen)
            g.generateBytes(bytes, out)
            return out
        } finally { bytes.fill(0) }
    }

    /** Raw Argon2id with every RFC 9106 input (test vectors). */
    fun argon2idRaw(pw: ByteArray, salt: ByteArray, secret: ByteArray?, ad: ByteArray?, t: Int, memKiB: Int, lanes: Int, outLen: Int): ByteArray {
        val g = Argon2BytesGenerator()
        g.init(Argon2Parameters(Argon2Parameters.ARGON2_id, Argon2Parameters.ARGON2_VERSION_13, t, memKiB, lanes, salt, secret, ad))
        return ByteArray(outLen).also { g.generateBytes(pw, it) }
    }
}

/** v1.5.0 #58 zstd for .mcdata (zstd-jni, BSD-2). Optional at runtime: when the native library can't load, writers fall back to gzip. */
object ZstdCodec {
    const val LEVEL = 6

    /** Set by tests to exercise the gzip fallback. */
    @Volatile var forceUnavailable = false

    private val loaded: Boolean by lazy {
        try {
            Class.forName("com.github.luben.zstd.Zstd")
            com.github.luben.zstd.util.Native.load()
            // round-trip a tiny frame so a broken .so is caught here, not in the middle of a backup
            val probe = "micloner".toByteArray()
            val bo = java.io.ByteArrayOutputStream()
            output(bo).use { it.write(probe) }
            input(java.io.ByteArrayInputStream(bo.toByteArray())).use { it.readBytes() }.contentEquals(probe)
        } catch (t: Throwable) { false }
    }

    val available: Boolean get() = !forceUnavailable && loaded

    fun output(out: java.io.OutputStream): java.io.OutputStream =
        com.github.luben.zstd.ZstdOutputStream(out, LEVEL).apply { setChecksum(false) }

    fun input(input: java.io.InputStream): java.io.InputStream = com.github.luben.zstd.ZstdInputStream(input)
}
