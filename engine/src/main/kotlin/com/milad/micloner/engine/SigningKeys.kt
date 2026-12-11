package com.milad.micloner.engine

import com.android.apksig.ApkSigner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The key every clone is signed with. Same key => clones can be updated in place. */
class SigningKey(val privateKey: PrivateKey, val certificate: X509Certificate) {
    val sha256: String by lazy {
        MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString(":") { "%02X".format(it) }
    }
}

/**
 * Per-installation PKCS#12 keystore kept in the app's private files dir.
 * Pure JCA: no BouncyCastle, the self-signed certificate is DER-encoded by hand.
 */
class SigningKeyStore(private val file: File, private val password: CharArray) {

    fun exists() = file.isFile

    fun loadOrCreate(commonName: String = "Mi Cloner Clone"): SigningKey {
        if (file.isFile) return load()
        val key = generate(commonName)
        save(key, file.outputStream(), password)
        return key
    }

    fun load(): SigningKey = file.inputStream().use { read(it, password) }

    /** v1.3.2: installs a given key (derived shared key / key from the vault) as this store's key. */
    fun put(key: SigningKey) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        save(key, tmp.outputStream(), password)
        tmp.renameTo(file)
    }

    /** Export a backup protected by a user-chosen password. */
    fun export(out: OutputStream, exportPassword: CharArray) = save(load(), out, exportPassword)

    /** Import a backup; replaces the current key. */
    fun import(input: InputStream, importPassword: CharArray): SigningKey {
        val key = read(input, importPassword)
        file.parentFile?.mkdirs()
        save(key, file.outputStream(), password)
        return key
    }

    companion object {
        const val ALIAS = "micloner"

        fun read(input: InputStream, pw: CharArray): SigningKey {
            val ks = KeyStore.getInstance("PKCS12")
            input.use { ks.load(it, pw) }
            val alias = if (ks.containsAlias(ALIAS)) ALIAS else ks.aliases().toList().first()
            val pk = ks.getKey(alias, pw) as PrivateKey
            val cert = ks.getCertificate(alias) as X509Certificate
            return SigningKey(pk, cert)
        }

        fun save(key: SigningKey, out: OutputStream, pw: CharArray) {
            val ks = KeyStore.getInstance("PKCS12")
            ks.load(null, null)
            ks.setKeyEntry(ALIAS, key.privateKey, pw, arrayOf(key.certificate))
            out.use { ks.store(it, pw) }
        }

        fun generate(commonName: String): SigningKey {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom())
            val kp = kpg.generateKeyPair()
            val now = System.currentTimeMillis()
            val notBefore = Date(now - 24L * 3600 * 1000)
            val notAfter = Date(now + 30L * 365 * 24 * 3600 * 1000) // 30 years
            val name = Der.name(commonName)
            val sigAlg = Der.seq(Der.oid("1.2.840.113549.1.1.11"), Der.NULL)
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
            val tbs = Der.seq(
                Der.explicit(0, Der.integer(BigInteger.valueOf(2))),
                Der.integer(serial),
                sigAlg,
                name,
                Der.seq(Der.time(notBefore), Der.time(notAfter)),
                name,
                kp.public.encoded, // SubjectPublicKeyInfo, already DER
            )
            val sig = Signature.getInstance("SHA256withRSA").run {
                initSign(kp.private); update(tbs); sign()
            }
            val certDer = Der.seq(tbs, sigAlg, Der.bitString(sig))
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(certDer.inputStream()) as X509Certificate
            return SigningKey(kp.private, cert)
        }
    }
}

/** Minimal DER encoder, just enough for a self-signed X.509 v3 certificate. */
internal object Der {
    val NULL = byteArrayOf(0x05, 0x00)

    private fun tlv(tag: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val n = body.size
        when {
            n < 0x80 -> out.write(n)
            n < 0x100 -> { out.write(0x81); out.write(n) }
            n < 0x10000 -> { out.write(0x82); out.write(n shr 8); out.write(n and 0xff) }
            else -> { out.write(0x83); out.write(n shr 16); out.write((n shr 8) and 0xff); out.write(n and 0xff) }
        }
        out.write(body)
        return out.toByteArray()
    }

    fun seq(vararg parts: ByteArray) = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    fun set(vararg parts: ByteArray) = tlv(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })
    fun integer(v: BigInteger) = tlv(0x02, v.toByteArray())
    fun explicit(n: Int, body: ByteArray) = tlv(0xA0 or n, body)
    fun bitString(b: ByteArray) = tlv(0x03, byteArrayOf(0) + b)
    fun utf8(s: String) = tlv(0x0C, s.toByteArray(Charsets.UTF_8))

    fun oid(dotted: String): ByteArray {
        val p = dotted.split('.').map { it.toLong() }
        val out = ByteArrayOutputStream()
        out.write((p[0] * 40 + p[1]).toInt())
        for (v in p.drop(2)) {
            val stack = ArrayList<Int>()
            var x = v
            stack.add((x and 0x7f).toInt()); x = x shr 7
            while (x > 0) { stack.add(((x and 0x7f) or 0x80).toInt()); x = x shr 7 }
            stack.reversed().forEach { out.write(it) }
        }
        return tlv(0x06, out.toByteArray())
    }

    fun name(cn: String) = seq(
        set(seq(oid("2.5.4.3"), utf8(cn))),
        set(seq(oid("2.5.4.10"), utf8("Mi Cloner"))),
    )

    fun time(d: Date): ByteArray {
        val utc = TimeZone.getTimeZone("UTC")
        val year = java.util.Calendar.getInstance(utc).apply { time = d }.get(java.util.Calendar.YEAR)
        return if (year < 2050) {
            tlv(0x17, SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }.format(d).toByteArray())
        } else {
            tlv(0x18, SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }.format(d).toByteArray())
        }
    }
}

/** Signs with apksig: v1 only when the app still supports pre-N, v2+v3 always, 16 KB .so alignment. */
object ApkSigning {
    fun sign(input: File, output: File, key: SigningKey, minSdk: Int) {
        val cfg = ApkSigner.SignerConfig.Builder("MICLONER", key.privateKey, listOf(key.certificate)).build()
        ApkSigner.Builder(listOf(cfg))
            .setInputApk(input)
            .setOutputApk(output)
            // EC (v1.3.2 fixed keys): JAR signatures with ECDSA need API 18+; Mi Cloner itself needs 26+.
            .setMinSdkVersion(if (key.privateKey.algorithm == "EC") minSdk.coerceAtLeast(18) else minSdk.coerceAtLeast(1))
            .setV1SigningEnabled(minSdk < 24)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setDebuggableApkPermitted(true)
            .setOtherSignersSignaturesPreserved(false)
            .setAlignmentPreserved(false)
            .setLibraryPageAlignmentBytes(16384)
            .setCreatedBy("Mi Cloner")
            .build()
            .sign()
    }

    /**
     * v1.6.0: re-checks a signed APK with apksig's verifier for the platform range the signer targeted, so a bad
     * signature surfaces here with its reason instead of as an opaque install failure. Returns the schemes found.
     */
    fun verify(apk: File, key: SigningKey, minSdk: Int): List<String> {
        val min = if (key.privateKey.algorithm == "EC") minSdk.coerceAtLeast(18) else minSdk.coerceAtLeast(1)
        val r = com.android.apksig.ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(min).build().verify()
        if (!r.isVerified) {
            val errs = (r.errors + r.v2SchemeSigners.flatMap { it.errors } + r.v3SchemeSigners.flatMap { it.errors }).take(4)
            throw IllegalStateException("signature check failed: " + errs.joinToString("; "))
        }
        val certs = r.signerCertificates
        if (certs.isEmpty() || certs.first() != key.certificate) throw IllegalStateException("signature check failed: unexpected signer")
        return buildList {
            if (r.isVerifiedUsingV1Scheme) add("v1"); if (r.isVerifiedUsingV2Scheme) add("v2"); if (r.isVerifiedUsingV3Scheme) add("v3")
        }
    }
}
