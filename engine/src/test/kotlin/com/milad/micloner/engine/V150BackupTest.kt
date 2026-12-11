package com.milad.micloner.engine

import com.milad.micloner.engine.argon2.Argon2BytesGenerator
import com.milad.micloner.engine.argon2.Argon2Parameters
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** v1.5.0 #58 zstd backups, #59 Argon2id: RFC 9106 vectors, round trips, gzip fallback, old files still read. */
class V150BackupTest {
    private val pw = "correct horse".toCharArray()
    private val pbk = KeySource.Password(pw, iterations = 20_000)
    private val argon = KeySource.Password(pw, kdf = PasswordKdf.ARGON2ID)

    @After fun reset() { ZstdCodec.forceUnavailable = false }

    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun fill(n: Int, b: Int) = ByteArray(n) { b.toByte() }

    // ------------------------------------------------------------------ RFC 9106 §5 test vectors

    private fun rfc(type: Int): ByteArray {
        val g = Argon2BytesGenerator()
        g.init(Argon2Parameters(type, Argon2Parameters.ARGON2_VERSION_13, 3, 32, 4, fill(16, 2), fill(8, 3), fill(12, 4)))
        return ByteArray(32).also { g.generateBytes(fill(32, 1), it) }
    }

    @Test fun rfc9106Argon2id() {
        assertArrayEquals(hex("0d 64 0d f5 8d 78 76 6c 08 c0 37 a3 4a 8b 53 c9 d0 1e f0 45 2d 75 b6 5e b5 25 20 e9 6b 01 e6 59"), rfc(Argon2Parameters.ARGON2_id))
        assertArrayEquals(rfc(Argon2Parameters.ARGON2_id), PasswordKdf.argon2idRaw(fill(32, 1), fill(16, 2), fill(8, 3), fill(12, 4), 3, 32, 4, 32))
    }

    @Test fun rfc9106Argon2dAndArgon2i() {
        assertArrayEquals(hex("51 2b 39 1b 6f 11 62 97 53 71 d3 09 19 73 42 94 f8 68 e3 be 39 84 f3 c1 a1 3a 4d b9 fa be 4a cb"), rfc(Argon2Parameters.ARGON2_d))
        assertArrayEquals(hex("c8 14 d9 d1 dc 7f 37 aa 13 f0 d7 7f 24 94 bd a1 c8 de 6b 01 6d d3 88 d2 99 52 a4 c4 67 2b 6c e8"), rfc(Argon2Parameters.ARGON2_i))
    }

    @Test fun argonParamsPackAndRejectHostileValues() {
        val p = PasswordKdf.unpack(PasswordKdf.pack())!!
        assertEquals(3, p.t); assertEquals(65536, p.memKiB); assertEquals(4, p.lanes)
        assertEquals(null, PasswordKdf.unpack(0)); assertEquals(null, PasswordKdf.unpack((3 shl 24) or (30 shl 16) or 4))
    }

    // ------------------------------------------------------------------ .mcdata

    private fun mcdata(key: KeySource, comp: Int, payload: ByteArray = ByteArray(300_000) { (it % 251).toByte() }): Pair<ByteArray, Int> {
        var used = -1
        val bytes = ByteArrayOutputStream().also { out ->
            val w = McDataWriter(out, listOf(key), comp, segmentSize = 64 * 1024)
            used = w.compressionUsed
            w.putManifest("{\"format\":1}")
            w.putFile("ce/files/blob.bin", payload.size.toLong(), 384, 0, ByteArrayInputStream(payload))
            w.putFile("ce/shared_prefs/a.xml", 5, 384, 0, ByteArrayInputStream("hello".toByteArray()))
            w.finish()
        }.toByteArray()
        return bytes to used
    }

    @Test fun zstdArgonRoundTrip() {
        assertTrue("zstd-jni native lib must load on the JVM", ZstdCodec.available)
        val (bytes, used) = mcdata(argon, McData.COMP_ZSTD)
        assertEquals(McData.COMP_ZSTD, used)
        val h = McDataHeader.read(ByteArrayInputStream(bytes))
        assertEquals("zstd", h.compressionName); assertEquals("argon2id", h.kdfName)
        val (json, ix) = McDataReader.verify(ByteArrayInputStream(bytes), argon)
        assertEquals("{\"format\":1}", json); assertEquals(2, ix.fileCount())
        // wrong password is still a clean WRONG_PASSWORD
        try { McDataReader.verify(ByteArrayInputStream(bytes), KeySource.Password("nope".toCharArray())); fail() }
        catch (e: McDataException) { assertEquals(McDataException.Kind.WRONG_PASSWORD, e.kind) }
    }

    @Test fun zstdIsSmallerThanGzipOnTypicalData() {
        val text = buildString { repeat(20_000) { append("<string name=\"k$it\">value number $it of a shared pref</string>\n") } }.toByteArray()
        val z = mcdata(pbk, McData.COMP_ZSTD, text).first.size
        val g = mcdata(pbk, McData.COMP_GZIP, text).first.size
        assertTrue("zstd $z vs gzip $g", z < g)
    }

    @Test fun zstdFallsBackToGzipWhenNativeLibIsMissing() {
        ZstdCodec.forceUnavailable = true
        val (bytes, used) = mcdata(pbk, McData.COMP_ZSTD)
        assertEquals(McData.COMP_GZIP, used)
        assertEquals("gzip", McDataHeader.read(ByteArrayInputStream(bytes)).compressionName)
        McDataReader.verify(ByteArrayInputStream(bytes), pbk)
        // a zstd file on a phone without zstd gives a clear UNSUPPORTED instead of garbage
        ZstdCodec.forceUnavailable = false
        val zbytes = mcdata(pbk, McData.COMP_ZSTD).first
        ZstdCodec.forceUnavailable = true
        try { McDataReader.verify(ByteArrayInputStream(zbytes), pbk); fail() }
        catch (e: McDataException) { assertEquals(McDataException.Kind.UNSUPPORTED, e.kind) }
    }

    /** Frozen 1.4-layout file (gzip + PBKDF2 slot); created once from the default writer, then kept byte-for-byte. */
    @Test fun oldGzipPbkdf2McdataStillImports() {
        val f = File(System.getProperty("legacyMcdata") ?: "src/test/resources/legacy-v14.mcdata")
        if (!f.isFile) { f.parentFile.mkdirs(); f.writeBytes(mcdata(pbk, McData.COMP_GZIP, "legacy payload".toByteArray()).first) }
        val bytes = f.readBytes()
        val h = McDataHeader.read(ByteArrayInputStream(bytes))
        assertEquals("gzip", h.compressionName); assertEquals("pbkdf2", h.kdfName)
        assertEquals(McData.SLOT_PASSWORD, h.slots.single().type); assertEquals(20_000, h.slots.single().iterations)
        val (json, ix) = McDataReader.verify(ByteArrayInputStream(bytes), pbk)
        assertEquals("{\"format\":1}", json); assertEquals(2, ix.fileCount())
        // default writer is still exactly the 1.4 layout (byte 18 = compression gzip, slot type 1)
        val fresh = ByteArrayOutputStream().also { McDataWriter(it, listOf(pbk)).apply { putManifest("{}"); finish() } }.toByteArray()
        assertEquals(McData.COMP_GZIP, fresh[12].toInt()); assertEquals(McData.SLOT_PASSWORD, fresh[26].toInt())
    }

    // ------------------------------------------------------------------ .micloner

    /** Exactly what Mi Cloner 1.1–1.4.3 BackupManager.export wrote (format 1/2/3). */
    private fun legacyMicloner(json: String, format: Int, iterations: Int = 120_000): ByteArray {
        val magic = "MICLONER".toByteArray()
        val plain = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write(json.toByteArray()) } }.toByteArray()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw, salt, iterations, 256)).encoded
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv)); c.updateAAD(magic)
        val enc = c.doFinal(plain)
        return ByteArrayOutputStream().also { o -> DataOutputStream(o).apply { write(magic); writeByte(format); writeInt(iterations); write(salt); write(iv); write(enc); flush() } }.toByteArray()
    }

    @Test fun oldMiclonerBackupsStillImport() {
        for (f in 1..3) {
            val d = BackupCodec.decode(legacyMicloner("{\"format\":$f,\"clones\":[]}", f), pw)
            assertEquals(f, d.format); assertEquals("{\"format\":$f,\"clones\":[]}", d.json)
        }
        try { BackupCodec.decode(legacyMicloner("{}", 3), "bad".toCharArray()); fail() } catch (_: BackupCodec.WrongPassword) { }
        try { BackupCodec.decode("NOTABACKUP".toByteArray(), pw); fail() } catch (_: BackupCodec.BadFile) { }
    }

    @Test fun miclonerFormatsRoundTrip() {
        val json = "{\"clones\":[" + (1..200).joinToString(",") { "{\"label\":\"Clone $it\"}" } + "]}"
        // PBKDF2 + gzip stays format 3 → Mi Cloner 1.4 can read it (same bytes as legacyMicloner)
        val v3 = BackupCodec.encode(json, pw, PasswordKdf.PBKDF2, zstd = false)
        assertEquals(3, v3[8].toInt())
        assertEquals(BackupCodec.Decoded(json, 3, "pbkdf2", "gzip"), BackupCodec.decode(v3, pw))
        val v4z = BackupCodec.encode(json, pw, PasswordKdf.PBKDF2, zstd = true)
        assertEquals(BackupCodec.Decoded(json, 4, "pbkdf2", "zstd"), BackupCodec.decode(v4z, pw))
        val v4a = BackupCodec.encode(json, pw, PasswordKdf.ARGON2ID, zstd = true)
        assertEquals(BackupCodec.Decoded(json, 4, "argon2id", "zstd"), BackupCodec.decode(v4a, pw))
        try { BackupCodec.decode(v4a, "nope".toCharArray()); fail() } catch (_: BackupCodec.WrongPassword) { }
        // format-4 header is authenticated: flipping the compression byte breaks the tag
        val t = v4z.copyOf(); t[10] = 1
        try { BackupCodec.decode(t, pw); fail() } catch (_: BackupCodec.WrongPassword) { }
        // zstd asked for on a phone without it → gzip, Argon2id kept
        ZstdCodec.forceUnavailable = true
        assertEquals(BackupCodec.Decoded(json, 4, "argon2id", "gzip"), BackupCodec.decode(BackupCodec.encode(json, pw, PasswordKdf.ARGON2ID, zstd = true), pw))
    }
}
