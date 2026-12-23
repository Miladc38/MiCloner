package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.cert.CertificateFactory
import java.util.Base64
import java.util.zip.ZipFile

/**
 * "Bypass signature check": read the ORIGINAL signing certificate(s) from the source APK (before Mi Cloner re-signs it).
 * The DER bytes are baked into the clone's helper ([StubInjector] stub.properties `sig.orig`) and handed back to the app
 * at runtime by `com.milad.micloner.stub.SigKill`; the SAME bytes drive [NativeSignatureBypass]. So if this returns
 * nothing, BOTH the helper spoof and the native swap are skipped — which is exactly the
 * "could not read the original certificate; skipped" case seen on modern apps.
 *
 * v2.3.3 — robust three-path reader. apksig's full [ApkVerifier.verify] is a *trust* decision: it fails (and so yielded
 * no certificate at all) on perfectly ordinary apps — v3-only / v3.1 signatures, very large or split-config APKs, a
 * stripped v1 block, a rotation proof it dislikes. But we never needed a trust decision, only the certificate BYTES. So:
 *
 *   1. apksig verify, from the app's own minSdk down a few floors (fast path, keeps the old behaviour when it works).
 *   2. v1 / JAR scheme — parse every signature file under META-INF (.RSA / .DSA / .EC) PKCS#7 block with CertificateFactory
 *      (no verification, just the embedded X.509 certs).
 *   3. v2 / v3 / v3.1 scheme — walk the APK Signing Block directly (pure byte parsing, no integrity check) and lift the
 *      signer certificate DER out of each signer's signed-data.
 *
 * Paths 2 and 3 are plain JDK (zip + cert factory + ByteBuffer), so they work for the split-config and v3-only apps that
 * made path 1 give up. Certs are de-duplicated by their DER bytes across all three paths.
 */
object OriginalSignature {

    /** Base64 DER of every signer certificate found across [apks], joined by ';'. Null if none could be read. */
    fun derBase64(apks: List<File>): String? {
        val seen = LinkedHashSet<String>()
        for (f in apks) for (c in certificates(f)) seen.add(Base64.getEncoder().encodeToString(c))
        return if (seen.isEmpty()) null else seen.joinToString(";")
    }

    fun derBase64(apk: File): String? = derBase64(listOf(apk))

    /** DER bytes of each signer certificate of [apk], tried across all three schemes. Empty only if truly none exist. */
    fun certificates(apk: File): List<ByteArray> {
        val out = LinkedHashMap<String, ByteArray>() // key = base64(DER), preserves order, de-dupes
        fun addAll(certs: List<ByteArray>) { for (c in certs) if (c.isNotEmpty()) out.putIfAbsent(Base64.getEncoder().encodeToString(c), c) }

        addAll(viaApksig(apk))
        if (out.isEmpty()) addAll(viaV1Pkcs7(apk))      // v1 / JAR signers
        if (out.isEmpty()) addAll(viaSigningBlock(apk)) // v2 / v3 / v3.1 signers
        return out.values.toList()
    }

    // ---- path 1: apksig (trust verification; only yields certs when it fully verifies) ----------------------------
    private fun viaApksig(apk: File): List<ByteArray> {
        val min = minSdkOf(apk)
        for (floor in listOf(min, 28, 24, 21, 1).distinct()) {
            val certs = runCatching {
                ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(floor.coerceAtLeast(1)).build().verify().signerCertificates
            }.getOrNull()
            if (!certs.isNullOrEmpty()) return certs.map { it.encoded }
        }
        return emptyList()
    }

    // ---- path 2: v1 / JAR scheme — PKCS#7 certificates under META-INF ------------------------------------------
    private fun viaV1Pkcs7(apk: File): List<ByteArray> {
        val cf = runCatching { CertificateFactory.getInstance("X.509") }.getOrNull() ?: return emptyList()
        val out = ArrayList<ByteArray>()
        runCatching {
            ZipFile(apk).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    val n = e.name.uppercase()
                    if (!n.startsWith("META-INF/")) continue
                    if (!(n.endsWith(".RSA") || n.endsWith(".DSA") || n.endsWith(".EC"))) continue
                    runCatching {
                        zip.getInputStream(e).use { ins ->
                            // A PKCS#7 SignedData block: generateCertificates returns the X.509 certs it carries.
                            for (c in cf.generateCertificates(ins)) out.add(c.encoded)
                        }
                    }
                }
            }
        }
        return out
    }

    // ---- path 3: v2 / v3 / v3.1 scheme — walk the APK Signing Block --------------------------------------------
    private const val MAGIC = "APK Sig Block 42"
    private val SCHEME_IDS = setOf(0x7109871a, 0xf05368c0.toInt(), 0x1b93ad61) // v2, v3, v3.1

    private fun viaSigningBlock(apk: File): List<ByteArray> =
        try { RandomAccessFile(apk, "r").use { raf -> parseSigningBlock(raf) } } catch (t: Throwable) { emptyList() }

    private fun parseSigningBlock(raf: RandomAccessFile): List<ByteArray> {
        val len = raf.length()
        val cdOffset = centralDirOffset(raf, len) ?: return emptyList()
        if (cdOffset < 32 || cdOffset > len) return emptyList()

        // Footer of the signing block: [uint64 blockSize][16-byte magic] ends exactly at cdOffset.
        val footer = readAt(raf, cdOffset - 24, 24) ?: return emptyList()
        val fb = le(footer)
        val blockSize = fb.getLong(0)
        val magic = String(footer, 8, 16, Charsets.US_ASCII)
        if (magic != MAGIC) return emptyList()
        if (blockSize < 24 || blockSize > 64L * 1024 * 1024) return emptyList()
        val blockStart = cdOffset - 8 - blockSize
        if (blockStart < 0) return emptyList()

        val block = readAt(raf, blockStart, (8 + blockSize).toInt()) ?: return emptyList()
        val buf = le(block)

        val certs = LinkedHashMap<String, ByteArray>()
        var pos = 8 // skip the leading uint64 size
        val end = block.size - 24 // stop before trailing [uint64 size][16 magic]
        while (pos + 12 <= end) {
            val pairLen = buf.getLong(pos)
            if (pairLen < 4 || pairLen > (end - pos - 8).toLong()) break
            val id = buf.getInt(pos + 8)
            if (id in SCHEME_IDS) {
                runCatching {
                    for (c in signersCerts(buf, pos + 12, (pairLen - 4).toInt())) {
                        certs.putIfAbsent(Base64.getEncoder().encodeToString(c), c)
                    }
                }
            }
            pos += (8 + pairLen).toInt()
        }
        return certs.values.toList()
    }

    /** value = length-prefixed sequence of signers; each signer -> signed-data -> (digests)(certificates). */
    private fun signersCerts(buf: ByteBuffer, valueStart: Int, valueLen: Int): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        if (valueLen < 4) return out
        val signersLen = buf.getInt(valueStart)
        if (signersLen < 0) return out
        var p = valueStart + 4
        val signersEnd = minOf(p + signersLen.toLong(), valueStart.toLong() + valueLen).toInt()
        while (p + 4 <= signersEnd) {
            val signerLen = buf.getInt(p); p += 4
            if (signerLen <= 0 || signerLen > signersEnd - p) break
            val signerEnd = p + signerLen
            runCatching {
                val signedDataLen = buf.getInt(p)
                val sdStart = p + 4
                if (signedDataLen in 4..(signerEnd - sdStart)) {
                    // signed-data: [uint32 digestsLen][digests][uint32 certsLen][certs]...
                    val digestsLen = buf.getInt(sdStart)
                    if (digestsLen in 0..(signedDataLen - 8)) {
                        var cp = sdStart + 4 + digestsLen
                        if (cp + 4 <= signerEnd) {
                            val certsLen = buf.getInt(cp); cp += 4
                            if (certsLen in 0..(signerEnd - cp)) {
                                val certsEnd = cp + certsLen
                                while (cp + 4 <= certsEnd) {
                                    val certLen = buf.getInt(cp); cp += 4
                                    if (certLen <= 0 || certLen > certsEnd - cp) break
                                    val der = ByteArray(certLen)
                                    for (i in 0 until certLen) der[i] = buf.get(cp + i)
                                    out.add(der)
                                    cp += certLen
                                }
                            }
                        }
                    }
                }
            }
            p = signerEnd
        }
        return out
    }

    private fun le(b: ByteArray): ByteBuffer = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    private fun readAt(raf: RandomAccessFile, offset: Long, size: Int): ByteArray? {
        if (offset < 0 || size <= 0) return null
        return runCatching { val b = ByteArray(size); raf.seek(offset); raf.readFully(b); b }.getOrNull()
    }

    /** Find the ZIP central-directory offset from the End-Of-Central-Directory record (no ZIP64). */
    private fun centralDirOffset(raf: RandomAccessFile, len: Long): Long? {
        val tailLen = minOf(len, 64L * 1024 + 22).toInt()
        val tail = readAt(raf, len - tailLen, tailLen) ?: return null
        // EOCD signature 0x06054b50, scanned from the end.
        var i = tail.size - 22
        while (i >= 0) {
            if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4b.toByte() &&
                tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
            ) {
                val b = le(tail)
                val cd = b.getInt(i + 16).toLong() and 0xFFFFFFFFL
                if (cd == 0xFFFFFFFFL) return null // ZIP64 — not handled
                return cd
            }
            i--
        }
        return null
    }

    private fun minSdkOf(apk: File): Int = runCatching {
        SafeApk.load(apk).use { m -> m.setLoadDefaultFramework(false); m.androidManifest?.minSdkVersion ?: 1 }
    }.getOrDefault(1)
}
