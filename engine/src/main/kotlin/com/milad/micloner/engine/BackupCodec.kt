package com.milad.micloner.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The `.micloner` full-backup envelope (pure JVM so every format is unit-tested).
 *
 * Formats 1–3 (v1.1–v1.4, still read; format 3 is still written for PBKDF2 + gzip so Mi Cloner 1.4 can read it):
 * ```
 * "MICLONER" | u8 format | u32 PBKDF2 iterations | u8[16] salt | u8[12] iv | AES-256-GCM(gzip(JSON), AAD = "MICLONER")
 * ```
 * Format 4 (v1.5.0 #58/#59): KDF and compression become choices and the whole header is authenticated:
 * ```
 * "MICLONER" | u8 4 | u8 kdf (1 PBKDF2, 2 Argon2id) | u8 compression (1 gzip, 2 zstd) | u32 kdf params
 * | u8[16] salt | u8[12] iv | AES-256-GCM(compress(JSON), AAD = all header bytes before the ciphertext)
 * ```
 * Argon2id params use [PasswordKdf.pack] (t, log2 memory, lanes).
 */
object BackupCodec {
    private val MAGIC = "MICLONER".toByteArray()
    const val FORMAT_V3 = 3
    const val FORMAT_V4 = 4
    const val PBKDF2_ITERATIONS = 120_000
    private const val KDF_PBKDF2 = 1
    private const val KDF_ARGON2ID = 2

    class WrongPassword : Exception("wrong password")
    class BadFile(msg: String = "not a Mi Cloner backup") : Exception(msg)

    data class Decoded(val json: String, val format: Int, val kdf: String, val compression: String)

    /** @param kdf [PasswordKdf.PBKDF2] or [PasswordKdf.ARGON2ID]; @param zstd ask for zstd (falls back to gzip when unavailable). */
    fun encode(json: String, password: CharArray, kdf: String = PasswordKdf.PBKDF2, zstd: Boolean = false, pbkdf2Iterations: Int = PBKDF2_ITERATIONS): ByteArray {
        val useZstd = zstd && ZstdCodec.available
        val argon = kdf == PasswordKdf.ARGON2ID
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val raw = json.toByteArray(Charsets.UTF_8)
        val plain = ByteArrayOutputStream().also { b ->
            (if (useZstd) ZstdCodec.output(b) else GZIPOutputStream(b)).use { it.write(raw) }
        }.toByteArray()
        val header = ByteArrayOutputStream()
        var key = ByteArray(0)
        DataOutputStream(header).apply {
            write(MAGIC)
            if (!argon && !useZstd) {
                // Format 3: byte-for-byte what Mi Cloner 1.3.2–1.4.3 writes and reads.
                writeByte(FORMAT_V3); writeInt(pbkdf2Iterations)
                key = PasswordKdf.pbkdf2(password, salt, pbkdf2Iterations)
            } else {
                val params = if (argon) PasswordKdf.pack() else pbkdf2Iterations
                writeByte(FORMAT_V4); writeByte(if (argon) KDF_ARGON2ID else KDF_PBKDF2); writeByte(if (useZstd) 2 else 1); writeInt(params)
                key = if (argon) PasswordKdf.argon2id(password, salt, PasswordKdf.unpack(params)!!) else PasswordKdf.pbkdf2(password, salt, params)
            }
            write(salt); write(iv); flush()
        }
        val hdr = header.toByteArray()
        val v4 = hdr[MAGIC.size].toInt() == FORMAT_V4
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(if (v4) hdr else MAGIC)
        key.fill(0)
        return hdr + c.doFinal(plain)
    }

    fun decode(all: ByteArray, password: CharArray): Decoded {
        val din = DataInputStream(ByteArrayInputStream(all))
        try {
            val magic = ByteArray(MAGIC.size).also { din.readFully(it) }
            if (!magic.contentEquals(MAGIC)) throw BadFile()
            val format = din.readUnsignedByte()
            if (format !in 1..FORMAT_V4) throw BadFile("backup format $format")
            var kdf = KDF_PBKDF2; var comp = 1
            if (format == FORMAT_V4) { kdf = din.readUnsignedByte(); comp = din.readUnsignedByte() }
            val params = din.readInt()
            val salt = ByteArray(16).also { din.readFully(it) }
            val iv = ByteArray(12).also { din.readFully(it) }
            val hdrLen = all.size - din.available()
            val enc = all.copyOfRange(hdrLen, all.size)
            if (comp !in 1..2 || kdf !in 1..2) throw BadFile("unsupported backup options")
            val key = when (kdf) {
                KDF_ARGON2ID -> PasswordKdf.argon2id(password, salt, PasswordKdf.unpack(params) ?: throw BadFile("damaged header"))
                else -> { if (params !in 1_000..5_000_000) throw BadFile("damaged header"); PasswordKdf.pbkdf2(password, salt, params) }
            }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            c.updateAAD(if (format == FORMAT_V4) all.copyOfRange(0, hdrLen) else MAGIC)
            val plain = try { c.doFinal(enc) } catch (e: AEADBadTagException) { throw WrongPassword() } finally { key.fill(0) }
            val json = if (comp == 2) {
                if (!ZstdCodec.available) throw BadFile("zstd is not available on this device")
                ZstdCodec.input(ByteArrayInputStream(plain)).use { it.readBytes() }
            } else GZIPInputStream(ByteArrayInputStream(plain)).use { it.readBytes() }
            return Decoded(String(json, Charsets.UTF_8), format, if (kdf == KDF_ARGON2ID) PasswordKdf.ARGON2ID else PasswordKdf.PBKDF2, if (comp == 2) "zstd" else "gzip")
        } catch (e: java.io.EOFException) { throw BadFile() }
    }
}
