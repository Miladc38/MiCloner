package com.milad.micloner.engine

import com.milad.micloner.stub.Exporter
import com.milad.micloner.stub.Index
import com.milad.micloner.stub.Tar
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * `.mcdata` v1 — Mi Cloner's encrypted app-data archive (research/05 §6.2).
 *
 * ```
 * magic "MCDATA\0\1" | u16 version=1 | u16 flags | u8 compression | u8 aead=1 | u32 segmentSize
 * | u8[7] noncePrefix | u8 slotCount | slots[] | u32 headerLen
 * slot = u8 type | u32 iterations | u8[16] salt | u8[12] iv | u8[48] AES-GCM(KEK, DEK)
 * segments: AES-256-GCM(DEK, nonce = noncePrefix ‖ BE32(i) ‖ lastFlag, AAD = whole header), ≤ segmentSize each
 * ```
 * Plaintext = gzip(TAR): `MICLONER/manifest.json` first, data entries, `MICLONER/index.json` (SHA-256 of every
 * file) last. Memory stays flat (one segment) regardless of archive size.
 */
object McData {
    val MAGIC: ByteArray = byteArrayOf('M'.code.toByte(), 'C'.code.toByte(), 'D'.code.toByte(), 'A'.code.toByte(), 'T'.code.toByte(), 'A'.code.toByte(), 0, 1)
    const val VERSION = 1
    const val COMP_NONE = 0
    const val COMP_GZIP = 1
    /** v1.5.0 #58 (the format byte reserved in 1.2.0). Mi Cloner ≤ 1.4 reports "unsupported compression". */
    const val COMP_ZSTD = 2
    const val AEAD_AES_GCM_STREAM = 1
    const val SEGMENT = 1 shl 20
    const val SLOT_PASSWORD = 1
    /** v1.5.0 #59: password slot whose KEK is Argon2id; the u32 field holds [PasswordKdf.pack] instead of iterations. */
    const val SLOT_ARGON2ID = 2
    /** DEK wrapped directly with a 32-byte key the caller keeps (local safety backups). */
    const val SLOT_RAW_KEY = 3
    const val DEFAULT_ITERATIONS = 600_000
    internal const val FIXED_LEN = 26 // up to and including slotCount
    internal const val SLOT_LEN = 1 + 4 + 16 + 12 + 48
    const val EXTENSION = "mcdata"
    const val MIME = "application/octet-stream"
}

sealed class KeySource {
    /** [kdf] only matters when writing ([PasswordKdf.PBKDF2] default); reading follows the slot type. */
    class Password(val password: CharArray, val iterations: Int = McData.DEFAULT_ITERATIONS, val kdf: String = PasswordKdf.PBKDF2) : KeySource()
    class RawKey(val key: ByteArray) : KeySource() { init { require(key.size == 32) } }
}

class McDataException(val kind: Kind, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Kind { BAD_FORMAT, WRONG_PASSWORD, CORRUPTED, TRUNCATED, CHECKSUM, INCOMPLETE, UNSUPPORTED }
}

class McDataHeader internal constructor(
    val bytes: ByteArray,
    val compression: Int,
    val segmentSize: Int,
    val noncePrefix: ByteArray,
    val slots: List<Slot>,
) {
    class Slot(val type: Int, val iterations: Int, val salt: ByteArray, val iv: ByteArray, val wrapped: ByteArray)
    val hasPassword get() = slots.any { it.type == McData.SLOT_PASSWORD || it.type == McData.SLOT_ARGON2ID }
    /** "zstd" / "gzip" / "none" (for display). */
    val compressionName: String get() = when (compression) { McData.COMP_ZSTD -> "zstd"; McData.COMP_GZIP -> "gzip"; else -> "none" }
    /** "argon2id" / "pbkdf2" / null (raw key only). */
    val kdfName: String? get() = when { slots.any { it.type == McData.SLOT_ARGON2ID } -> PasswordKdf.ARGON2ID; slots.any { it.type == McData.SLOT_PASSWORD } -> PasswordKdf.PBKDF2; else -> null }

    companion object {
        fun read(input: InputStream): McDataHeader {
            val din = DataInputStream(input)
            val out = ByteArrayOutputStream()
            fun bytes(n: Int): ByteArray {
                val b = ByteArray(n)
                try { din.readFully(b) } catch (e: EOFException) { throw McDataException(McDataException.Kind.BAD_FORMAT, "file too short") }
                out.write(b); return b
            }
            val magic = bytes(8)
            if (!magic.contentEquals(McData.MAGIC)) throw McDataException(McDataException.Kind.BAD_FORMAT, "not a Mi Cloner data file")
            val fixed = ByteBuffer.wrap(bytes(McData.FIXED_LEN - 8))
            val version = fixed.short.toInt() and 0xffff
            if (version != McData.VERSION) throw McDataException(McDataException.Kind.UNSUPPORTED, "format version $version")
            fixed.short // flags
            val compression = fixed.get().toInt() and 0xff
            val aead = fixed.get().toInt() and 0xff
            val seg = fixed.int
            val prefix = ByteArray(7).also { fixed.get(it) }
            val slotCount = fixed.get().toInt() and 0xff
            if (aead != McData.AEAD_AES_GCM_STREAM) throw McDataException(McDataException.Kind.UNSUPPORTED, "cipher $aead")
            if (compression != McData.COMP_GZIP && compression != McData.COMP_NONE && compression != McData.COMP_ZSTD) throw McDataException(McDataException.Kind.UNSUPPORTED, "compression $compression")
            if (seg < 4096 || seg > (16 shl 20)) throw McDataException(McDataException.Kind.BAD_FORMAT, "segment size $seg")
            if (slotCount !in 1..8) throw McDataException(McDataException.Kind.BAD_FORMAT, "slots $slotCount")
            val slots = List(slotCount) {
                val b = ByteBuffer.wrap(bytes(McData.SLOT_LEN))
                val type = b.get().toInt() and 0xff
                val it2 = b.int
                val salt = ByteArray(16).also { b.get(it) }
                val iv = ByteArray(12).also { b.get(it) }
                val w = ByteArray(48).also { b.get(it) }
                Slot(type, it2, salt, iv, w)
            }
            val lenBytes = bytes(4)
            val len = ByteBuffer.wrap(lenBytes).int
            val all = out.toByteArray()
            if (len != all.size - 4) throw McDataException(McDataException.Kind.BAD_FORMAT, "header length mismatch")
            return McDataHeader(all, compression, seg, prefix, slots)
        }
    }

    fun unwrap(key: KeySource): ByteArray {
        val fixedAad = bytes.copyOfRange(0, McData.FIXED_LEN)
        val candidates = slots.filter {
            when (key) {
                is KeySource.Password -> it.type == McData.SLOT_PASSWORD || it.type == McData.SLOT_ARGON2ID
                is KeySource.RawKey -> it.type == McData.SLOT_RAW_KEY
            }
        }
        if (candidates.isEmpty()) throw McDataException(McDataException.Kind.WRONG_PASSWORD, "no matching key slot")
        for (s in candidates) {
            if (key is KeySource.Password && s.type == McData.SLOT_PASSWORD && s.iterations !in 1_000..5_000_000) {
                throw McDataException(McDataException.Kind.BAD_FORMAT, "damaged file header (key slot)")
            }
            val kek = when (key) {
                is KeySource.Password -> if (s.type == McData.SLOT_ARGON2ID) {
                    val ap = PasswordKdf.unpack(s.iterations) ?: throw McDataException(McDataException.Kind.BAD_FORMAT, "damaged file header (key slot)")
                    PasswordKdf.argon2id(key.password, s.salt, ap)
                } else Crypto.pbkdf2(key.password, s.salt, s.iterations)
                is KeySource.RawKey -> key.key
            }
            try {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, s.iv))
                c.updateAAD(fixedAad)
                return c.doFinal(s.wrapped)
            } catch (_: AEADBadTagException) { /* try next */ }
        }
        throw McDataException(McDataException.Kind.WRONG_PASSWORD, "wrong password (or damaged file header)")
    }
}

internal object Crypto {
    val random = SecureRandom()
    fun pbkdf2(pw: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations in 1..10_000_000)
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return f.generateSecret(PBEKeySpec(pw, salt, iterations, 256)).encoded
    }
    fun nonce(prefix: ByteArray, i: Long, last: Boolean): ByteArray {
        val n = ByteArray(12)
        System.arraycopy(prefix, 0, n, 0, 7)
        n[7] = (i ushr 24).toByte(); n[8] = (i ushr 16).toByte(); n[9] = (i ushr 8).toByte(); n[10] = i.toByte()
        n[11] = if (last) 1 else 0
        return n
    }
}

/** Buffers one segment; the last segment (flag 1) is only known at close(). */
internal class SegmentEncryptOutputStream(
    private val out: OutputStream,
    private val dek: ByteArray,
    private val prefix: ByteArray,
    private val aad: ByteArray,
    private val segmentSize: Int,
) : OutputStream() {
    private val buf = ByteArray(segmentSize)
    private var n = 0
    private var index = 0L
    private var closed = false
    private val key = SecretKeySpec(dek, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }

    override fun write(b: ByteArray, off: Int, len: Int) {
        var o = off; var l = len
        while (l > 0) {
            if (n == segmentSize) emit(false)
            val k = minOf(l, segmentSize - n)
            System.arraycopy(b, o, buf, n, k)
            n += k; o += k; l -= k
        }
    }

    private fun emit(last: Boolean) {
        if (index > 0xffffffffL) throw IOException("archive too large")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, Crypto.nonce(prefix, index, last)))
        cipher.updateAAD(aad)
        out.write(cipher.doFinal(buf, 0, n))
        index++; n = 0
    }

    override fun flush() { out.flush() }

    override fun close() {
        if (closed) return
        closed = true
        emit(true)
        out.flush()
        out.close()
    }
}

internal class SegmentDecryptInputStream(
    private val input: InputStream,
    dek: ByteArray,
    private val prefix: ByteArray,
    private val aad: ByteArray,
    segmentSize: Int,
) : InputStream() {
    private val chunk = ByteArray(segmentSize + 16)
    private var plain = ByteArray(0)
    private var pos = 0
    private var index = 0L
    private var peeked = -1
    var finished = false; private set
    private val key = SecretKeySpec(dek, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    /** Number of segments authenticated so far (for error messages / progress). */
    val segments: Long get() = index

    private fun fill(): Boolean {
        if (finished) return false
        var len = 0
        if (peeked >= 0) { chunk[0] = peeked.toByte(); len = 1; peeked = -1 }
        while (len < chunk.size) {
            val r = input.read(chunk, len, chunk.size - len)
            if (r < 0) break
            len += r
        }
        val last: Boolean
        if (len < chunk.size) last = true
        else { val p = input.read(); if (p < 0) last = true else { peeked = p; last = false } }
        if (len < 16) throw McDataException(McDataException.Kind.TRUNCATED, "file is truncated (segment $index)")
        try {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Crypto.nonce(prefix, index, last)))
            cipher.updateAAD(aad)
            plain = cipher.doFinal(chunk, 0, len)
        } catch (e: AEADBadTagException) {
            throw McDataException(
                if (last) McDataException.Kind.TRUNCATED else McDataException.Kind.CORRUPTED,
                if (last) "file is damaged or truncated (segment ${index + 1})" else "file is damaged (segment ${index + 1})", e,
            )
        }
        pos = 0; index++
        if (last) finished = true
        return true
    }

    override fun read(): Int {
        val b = ByteArray(1)
        return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (pos >= plain.size) { if (!fill()) return -1 }
        val k = minOf(len, plain.size - pos)
        System.arraycopy(plain, pos, b, off, k)
        pos += k
        return k
    }

    override fun close() = input.close()
}

/** Counts bytes going through (progress on compressed/encrypted streams). */
class CountingOutputStream(out: OutputStream, private val onBytes: (Long) -> Unit = {}) : FilterOutputStream(out) {
    var count = 0L; private set
    override fun write(b: Int) { out.write(b); count++; onBytes(count) }
    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len; onBytes(count) }
}

/** Writes an `.mcdata` file. Not thread-safe; call [finish] exactly once. */
class McDataWriter(
    out: OutputStream,
    keys: List<KeySource>,
    compression: Int = McData.COMP_GZIP,
    segmentSize: Int = McData.SEGMENT,
) {
    private val enc: SegmentEncryptOutputStream
    private val compressed: OutputStream
    private val tar: Tar.Writer
    val index = Index()
    private var manifestWritten = false
    private var finished = false
    var files = 0; private set
    var bytes = 0L; private set

    /** What was really written: zstd falls back to gzip when its native library can't load. */
    val compressionUsed: Int = if (compression == McData.COMP_ZSTD && !ZstdCodec.available) McData.COMP_GZIP else compression

    init {
        require(keys.isNotEmpty())
        val compression = compressionUsed
        val dek = ByteArray(32).also { Crypto.random.nextBytes(it) }
        val prefix = ByteArray(7).also { Crypto.random.nextBytes(it) }
        val fixed = ByteBuffer.allocate(McData.FIXED_LEN)
        fixed.put(McData.MAGIC); fixed.putShort(McData.VERSION.toShort()); fixed.putShort(0)
        fixed.put(compression.toByte()); fixed.put(McData.AEAD_AES_GCM_STREAM.toByte()); fixed.putInt(segmentSize)
        fixed.put(prefix); fixed.put(keys.size.toByte())
        val fixedBytes = fixed.array()
        val header = ByteArrayOutputStream()
        header.write(fixedBytes)
        for (k in keys) {
            val salt = ByteArray(16).also { Crypto.random.nextBytes(it) }
            val iv = ByteArray(12).also { Crypto.random.nextBytes(it) }
            val (type, iters, kek) = when (k) {
                is KeySource.Password -> if (k.kdf == PasswordKdf.ARGON2ID) {
                    val packed = PasswordKdf.pack()
                    Triple(McData.SLOT_ARGON2ID, packed, PasswordKdf.argon2id(k.password, salt, PasswordKdf.unpack(packed)!!))
                } else Triple(McData.SLOT_PASSWORD, k.iterations, Crypto.pbkdf2(k.password, salt, k.iterations))
                is KeySource.RawKey -> Triple(McData.SLOT_RAW_KEY, 0, k.key)
            }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, iv))
            c.updateAAD(fixedBytes)
            val wrapped = c.doFinal(dek)
            val s = ByteBuffer.allocate(McData.SLOT_LEN)
            s.put(type.toByte()); s.putInt(iters); s.put(salt); s.put(iv); s.put(wrapped)
            header.write(s.array())
        }
        val body = header.toByteArray()
        header.write(ByteBuffer.allocate(4).putInt(body.size).array())
        val headerBytes = header.toByteArray()
        out.write(headerBytes)
        enc = SegmentEncryptOutputStream(out, dek, prefix, headerBytes, segmentSize)
        compressed = when (compression) {
            McData.COMP_GZIP -> GZIPOutputStream(enc, 64 * 1024)
            McData.COMP_ZSTD -> ZstdCodec.output(enc)
            else -> enc
        }
        tar = Tar.Writer(compressed)
    }

    fun putManifest(json: String) {
        check(!manifestWritten && files == 0) { "manifest must be first" }
        tar.putBytes(Index.MANIFEST_PATH, json.toByteArray(Charsets.UTF_8), System.currentTimeMillis() / 1000)
        manifestWritten = true
    }

    private fun requireManifest() = check(manifestWritten) { "manifest must be written first" }

    fun putDir(path: String, mode: Int = 0x1c0, mtimeMs: Long = 0) {
        requireManifest()
        val p = if (path.endsWith("/")) path else "$path/"
        tar.putDir(p, mode, mtimeMs / 1000)
        index.rows += Index.Row().apply { this.path = p; type = "d"; this.mode = mode }
    }

    fun putSymlink(path: String, target: String, mtimeMs: Long = 0) {
        requireManifest()
        tar.putSymlink(path, target, mtimeMs / 1000)
        index.rows += Index.Row().apply { this.path = path; type = "l"; link = target }
    }

    /** @return the SHA-256 (hex) of what was written. */
    fun putFile(path: String, size: Long, mode: Int, mtimeMs: Long, input: InputStream, onBytes: ((Long) -> Unit)? = null): String {
        requireManifest()
        val md = Exporter.sha256()
        tar.putFile(path, size, mode, mtimeMs / 1000, input, md, onBytes?.let { f -> Tar.Progress { n -> f(n) } })
        val h = Index.hex(md.digest())
        index.rows += Index.Row().apply { this.path = path; type = "f"; this.size = size; this.mode = mode; this.mtimeMs = mtimeMs; sha256 = h }
        files++; bytes += size
        return h
    }

    fun addSkipped(list: List<String>) { index.skipped.addAll(list) }

    fun finish() {
        check(!finished); finished = true
        requireManifest()
        tar.putBytes(Index.INDEX_PATH, index.toJson().toByteArray(Charsets.UTF_8), System.currentTimeMillis() / 1000)
        tar.finish()
        if (compressed is GZIPOutputStream) compressed.finish()
        // zstd: close() writes the final frame and closes the encrypting stream under it
        if (compressed !== enc && compressed !is GZIPOutputStream) compressed.close()
        enc.close()
    }
}

/**
 * Reads an `.mcdata` file in one pass. [read] visits every data entry with its content stream, checks every
 * file's SHA-256 against the index at the end and fails on any mismatch, missing or extra entry, tampering or
 * truncation. Use [verify] for a read-only check before touching any data.
 */
class McDataReader(input: InputStream, key: KeySource) {
    val header: McDataHeader = McDataHeader.read(input)
    private val dec: SegmentDecryptInputStream
    private val plain: InputStream
    private val tar: Tar.Reader
    val manifestJson: String

    init {
        val dek = header.unwrap(key)
        dec = SegmentDecryptInputStream(input, dek, header.noncePrefix, header.bytes, header.segmentSize)
        plain = try {
            when (header.compression) {
                McData.COMP_GZIP -> GZIPInputStream(dec, 64 * 1024)
                McData.COMP_ZSTD -> {
                    if (!ZstdCodec.available) throw McDataException(McDataException.Kind.UNSUPPORTED, "zstd is not available on this device")
                    ZstdCodec.input(dec)
                }
                else -> dec
            }
        } catch (e: McDataException) { throw e } catch (e: IOException) {
            throw McDataException(McDataException.Kind.CORRUPTED, "not compressed data: ${e.message}", e)
        }
        tar = Tar.Reader(plain)
        val first = wrap { tar.next() } ?: throw McDataException(McDataException.Kind.BAD_FORMAT, "empty archive")
        if (first.path != Index.MANIFEST_PATH) throw McDataException(McDataException.Kind.BAD_FORMAT, "manifest missing")
        manifestJson = String(wrap { tar.readAllData(4 shl 20) }, Charsets.UTF_8)
    }

    private inline fun <T> wrap(f: () -> T): T = try { f() } catch (e: McDataException) { throw e } catch (e: SecurityException) {
        throw McDataException(McDataException.Kind.BAD_FORMAT, e.message ?: "unsafe entry", e)
    } catch (e: IOException) {
        val cause = generateSequence(e as Throwable) { it.cause }.filterIsInstance<McDataException>().firstOrNull()
        throw cause ?: McDataException(McDataException.Kind.CORRUPTED, e.message ?: "damaged data", e)
    }

    /**
     * Visits every data entry (stream is null for dirs/links). Must consume nothing beyond the given stream.
     * @return the verified index.
     */
    fun read(visitor: (Tar.Entry, InputStream?) -> Unit): Index {
        val seen = LinkedHashMap<String, Array<String?>>()
        var index: Index? = null
        while (true) {
            val e = wrap { tar.next() } ?: break
            if (index != null) throw McDataException(McDataException.Kind.BAD_FORMAT, "data after index")
            if (e.path == Index.INDEX_PATH) {
                index = try { Index.parse(String(wrap { tar.readAllData(256 shl 20) }, Charsets.UTF_8)) } catch (ex: IllegalArgumentException) {
                    throw McDataException(McDataException.Kind.BAD_FORMAT, "bad index: ${ex.message}")
                }
                continue
            }
            if (e.path.startsWith(Index.META_DIR)) continue
            when {
                e.isFile -> {
                    val md = Exporter.sha256()
                    val raw = tar.data()
                    var n = 0L
                    val hashing = object : InputStream() {
                        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            val k = wrap { raw.read(b, off, len) }
                            if (k > 0) { md.update(b, off, k); n += k }
                            return k
                        }
                    }
                    visitor(e, hashing)
                    // Drain anything the visitor left so the hash covers the whole entry.
                    val skip = ByteArray(64 * 1024)
                    while (hashing.read(skip, 0, skip.size) > 0) { }
                    if (n != e.size) throw McDataException(McDataException.Kind.TRUNCATED, "short entry ${e.path}")
                    seen[e.path] = arrayOf("f", n.toString(), Index.hex(md.digest()))
                }
                e.isDir -> { visitor(e, null); seen[if (e.path.endsWith("/")) e.path else e.path + "/"] = arrayOf("d", "0", null) }
                e.isSymlink -> { visitor(e, null); seen[e.path] = arrayOf("l", "0", e.linkTarget) }
                else -> throw McDataException(McDataException.Kind.BAD_FORMAT, "unsupported entry ${e.path}")
            }
        }
        val ix = index ?: throw McDataException(McDataException.Kind.INCOMPLETE, "archive has no index (incomplete export?)")
        // Make sure the whole ciphertext, including the final segment, was authenticated.
        val skip = ByteArray(64 * 1024)
        wrap { while (plain.read(skip) > 0) { } }
        wrap { while (dec.read(skip) > 0) { } }
        if (!dec.finished) throw McDataException(McDataException.Kind.TRUNCATED, "file is truncated")
        val rows = ix.byPath()
        for ((p, r) in rows) {
            val s = seen[p] ?: throw McDataException(McDataException.Kind.CHECKSUM, "missing from archive: $p")
            if (s[0] != r.type) throw McDataException(McDataException.Kind.CHECKSUM, "type mismatch: $p")
            if (r.type == "f" && (s[1]!!.toLong() != r.size || s[2] != r.sha256)) throw McDataException(McDataException.Kind.CHECKSUM, "checksum mismatch: $p")
            if (r.type == "l" && s[2] != r.link) throw McDataException(McDataException.Kind.CHECKSUM, "link mismatch: $p")
        }
        for (p in seen.keys) if (p !in rows) throw McDataException(McDataException.Kind.CHECKSUM, "not in index: $p")
        return ix
    }

    companion object {
        /** Read-only pass over the whole file: decrypt, decompress, hash, compare. Writes nothing. */
        fun verify(input: InputStream, key: KeySource, onFile: (Int, Long) -> Unit = { _, _ -> }): Pair<String, Index> {
            val r = McDataReader(input, key)
            var files = 0; var bytes = 0L
            val buf = ByteArray(256 * 1024)
            val ix = r.read { e, s ->
                if (s != null) { while (true) { val n = s.read(buf); if (n < 0) break; bytes += n }; files++; onFile(files, bytes) }
            }
            return r.manifestJson to ix
        }
    }
}
