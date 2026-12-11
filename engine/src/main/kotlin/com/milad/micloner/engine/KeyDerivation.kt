package com.milad.micloner.engine

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Date
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** RFC 5869 HKDF-SHA256. */
object Hkdf {
    fun extract(salt: ByteArray?, ikm: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt == null || salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        return mac.doFinal(ikm)
    }

    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..255 * 32)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var i = 1
        while (pos < length) {
            mac.update(t); mac.update(info); mac.update(i.toByte())
            t = mac.doFinal()
            val n = minOf(t.size, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n; i++
        }
        return out
    }

    fun derive(ikm: ByteArray, salt: ByteArray?, info: String, length: Int = 32): ByteArray =
        expand(extract(salt, ikm), info.toByteArray(Charsets.UTF_8), length)
}

/**
 * v1.3.2 (research/10): FIXED signing keys — the App Cloner / MT Manager way. Zero stored state.
 *
 *   seed = HKDF-SHA256(ikm = [MASTER] (compiled in, same in every install), salt = "MiCloner/fixed-key/v1", info = "pkg:<clone package>")
 *   EC P-256 private scalar d = (HKDF(seed, "ec-d", 48 bytes) mod (n-1)) + 1
 *   self-signed X.509: fixed subject/validity, serial from the seed, deterministic ECDSA nonce, everything DER-encoded by hand
 *
 * Same package → byte-identical certificate on every phone, after "Clear data", after an uninstall/reinstall of Mi Cloner.
 * Different package → different key → Android gives every clone its own ANDROID_ID. [shared] is the same idea with
 * a fixed id ("shared" mode: all clones on one key, one ANDROID_ID).
 *
 * Honest limit: the master secret ships inside Mi Cloner, so anyone who extracts it can sign an "update" for a Mi Cloner
 * clone (Android still asks the user to install it). Same trade-off App Cloner makes; see research/10.
 */
object FixedKeys {
    const val KIND = "fixed-v1"
    const val KIND_SHARED = "fixed-shared-v1"
    /** CloneRecord.keyId for "own key" clones: the key is derived from the clone's package name. */
    const val OWN_ID = "fixed"

    /** Compiled-in master secret. NEVER change it: every clone ever made would stop accepting updates. */
    private val MASTER: ByteArray = hex("19e53dbb2c52278b1dc7d68ce4b23f07ca049968a812f015b9b1fe8bf86100a7")
    private val SALT = "MiCloner/fixed-key/v1".toByteArray()
    /** 2026-01-01 … 2056-01-01 UTC: fixed so the cert bytes never change. */
    private val NOT_BEFORE = Date(1767225600000L)
    private val NOT_AFTER = Date(2714083200000L)
    const val COMMON_NAME = "Mi Cloner Clone"

    private val cache = HashMap<String, SigningKey>()

    /** The clone's own key (unique ANDROID_ID per clone). */
    fun forPackage(pkg: String): SigningKey = derive("pkg:$pkg")

    /** The optional shared key (all clones signed alike). */
    fun shared(): SigningKey = derive("shared")

    /** Known-answer test: run on the phone (Diagnostics) to prove derivation matches the JVM tests. */
    fun selfTest(): Boolean = runCatching { sha256Hex(derive("pkg:com.example.hello.clone1").certificate.encoded).startsWith(GOLDEN_HELLO_CLONE1) }.getOrDefault(false)
    const val GOLDEN_HELLO_CLONE1 = "5fd1c1a37a3a3383"

    @Synchronized fun derive(info: String): SigningKey = cache.getOrPut(info) { fromSeed(Hkdf.derive(MASTER, SALT, info, 32)) }

    fun fromSeed(seed: ByteArray): SigningKey {
        val d = BigInteger(1, Hkdf.derive(seed, null, "ec-d", 48)).mod(P256.n.subtract(BigInteger.ONE)).add(BigInteger.ONE)
        val q = P256.mul(d, P256.G)!!
        val spec = P256.spec
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(ECPrivateKeySpec(d, spec))
        val pub = kf.generatePublic(ECPublicKeySpec(ECPoint(q.first, q.second), spec))
        // SubjectPublicKeyInfo by hand (named curve, uncompressed point) so the bytes never depend on the JCA provider.
        val spki = Der.seq(
            Der.seq(Der.oid("1.2.840.10045.2.1"), Der.oid("1.2.840.10045.3.1.7")),
            Der.bitString(byteArrayOf(4) + fixed32(q.first) + fixed32(q.second)),
        )
        val sigAlg = Der.seq(Der.oid("1.2.840.10045.4.3.2")) // ecdsa-with-SHA256, no parameters
        val serial = BigInteger(1, Hkdf.derive(seed, null, "serial", 8)).shiftRight(1).add(BigInteger.ONE)
        val name = Der.name(COMMON_NAME)
        val tbs = Der.seq(
            Der.explicit(0, Der.integer(BigInteger.valueOf(2))),
            Der.integer(serial),
            sigAlg, name,
            Der.seq(Der.time(NOT_BEFORE), Der.time(NOT_AFTER)),
            name, spki,
        )
        val (r, s) = P256.sign(d, MessageDigest.getInstance("SHA-256").digest(tbs), seed)
        val sig = Der.seq(Der.integer(r), Der.integer(s))
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(Der.seq(tbs, sigAlg, Der.bitString(sig)).inputStream()) as X509Certificate
        cert.verify(pub) // never hand out a key whose certificate does not verify
        return SigningKey(priv, cert)
    }

    private fun fixed32(v: BigInteger): ByteArray {
        val b = v.toByteArray()
        return when {
            b.size == 32 -> b
            b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
            else -> ByteArray(32 - b.size) + b
        }
    }

    fun sha256Hex(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/** Minimal NIST P-256 arithmetic (affine, BigInteger): enough for one deterministic key + one certificate signature. */
internal object P256 {
    val p = BigInteger("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF", 16)
    private val a = p.subtract(BigInteger.valueOf(3))
    val n = BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)
    val G = BigInteger("6B17D1F2E12C4247F8BCE6E563A440F277037D812DEB33A0F4A13945D898C296", 16) to
        BigInteger("4FE342E2FE1A7F9B8EE7EB4A7C0F9E162BCE33576B315ECECBB6406837BF51F5", 16)

    val spec: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun add(P: Pair<BigInteger, BigInteger>?, Q: Pair<BigInteger, BigInteger>?): Pair<BigInteger, BigInteger>? {
        if (P == null) return Q
        if (Q == null) return P
        val lambda = if (P.first == Q.first) {
            if (P.second.add(Q.second).mod(p).signum() == 0) return null
            P.first.pow(2).multiply(BigInteger.valueOf(3)).add(a).multiply(P.second.shiftLeft(1).modInverse(p)).mod(p)
        } else {
            Q.second.subtract(P.second).multiply(Q.first.subtract(P.first).modInverse(p)).mod(p)
        }
        val x = lambda.pow(2).subtract(P.first).subtract(Q.first).mod(p)
        val y = lambda.multiply(P.first.subtract(x)).subtract(P.second).mod(p)
        return x to y
    }

    fun mul(k: BigInteger, P: Pair<BigInteger, BigInteger>): Pair<BigInteger, BigInteger>? {
        var r: Pair<BigInteger, BigInteger>? = null
        for (i in k.bitLength() - 1 downTo 0) {
            r = add(r, r)
            if (k.testBit(i)) r = add(r, P)
        }
        return r
    }

    /** ECDSA with a deterministic nonce k = HKDF(d ‖ seed, salt = H(m)) (RFC 6979 in spirit: no RNG, secret-dependent). */
    fun sign(d: BigInteger, hash: ByteArray, seed: ByteArray): Pair<BigInteger, BigInteger> {
        val e = BigInteger(1, hash)
        var ctr = 0
        while (true) {
            val k = BigInteger(1, Hkdf.derive(d.toByteArray() + seed, hash, "ecdsa-k:$ctr", 48)).mod(n.subtract(BigInteger.ONE)).add(BigInteger.ONE)
            ctr++
            val r = mul(k, G)!!.first.mod(n)
            if (r.signum() == 0) continue
            val s = k.modInverse(n).multiply(e.add(r.multiply(d))).mod(n)
            if (s.signum() == 0) continue
            return r to s
        }
    }
}
