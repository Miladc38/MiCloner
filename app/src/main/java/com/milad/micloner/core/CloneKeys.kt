package com.milad.micloner.core

import com.milad.micloner.engine.CloneMarker
import com.milad.micloner.engine.FixedKeys
import com.milad.micloner.engine.SigningKey
import com.milad.micloner.engine.SigningKeyStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * v1.3.2 signing keys (research/10): FIXED keys, zero stored state.
 *  - own key  → [FixedKeys.forPackage] (unique per clone, recomputed any time, on any phone);
 *  - shared   → [FixedKeys.shared].
 *
 * Old keys (1.0–1.3.1, random) are only READ: files Mi Cloner 1.3.x left in files/keys/ (an upgrade without clear data)
 * and keys restored from an old .micloner backup. They keep those clones updatable until the user rebuilds them once.
 */
class CloneKeys(
    private val dir: File,
    private val sharedLegacyFile: File,
    private val fallbackPassword: () -> CharArray,
) {
    data class Resolved(val key: SigningKey, val keyId: String?, val kind: String)

    private val inner = "micloner".toCharArray()
    private val cache = HashMap<String, SigningKey>()

    /**
     * The key for a build. Not installed → the fixed key ([own] = per package). Installed → the key that signed it
     * (fixed own, fixed shared or an old key we still hold); null = "old key — rebuild once".
     */
    fun resolve(pkg: String, own: Boolean, installedFp: String?): Resolved? {
        val wantOwn = Resolved(FixedKeys.forPackage(pkg), FixedKeys.OWN_ID, FixedKeys.KIND)
        val wantShared = Resolved(FixedKeys.shared(), null, FixedKeys.KIND_SHARED)
        val fp = CloneMarker.normFp(installedFp) ?: return if (own) wantOwn else wantShared
        if (fp == fpOf(wantOwn.key)) return wantOwn
        if (fp == fpOf(wantShared.key)) return wantShared
        legacy().firstOrNull { fpOf(it.second) == fp }?.let { (id, k) -> return Resolved(k, id.ifEmpty { null }, "legacy") }
        return null
    }

    /** true when [installedFp] is one of the fixed keys for [pkg] (permanent: survives clear data / reinstall). */
    fun isFixed(pkg: String, installedFp: String?): Boolean {
        val fp = CloneMarker.normFp(installedFp) ?: return false
        return fp == fpOf(FixedKeys.forPackage(pkg)) || fp == fpOf(FixedKeys.shared())
    }

    /** Fingerprints of the old keys still on this phone (legacy detection). */
    fun legacyFingerprints(): Set<String> = legacy().mapNotNull { fpOf(it.second) }.toSet()

    private fun fpOf(k: SigningKey) = CloneMarker.normFp(k.sha256)

    /** (id, key) of every old key on this phone; id "" = the 1.0–1.3.1 shared key. */
    @Synchronized fun legacy(): List<Pair<String, SigningKey>> {
        val out = ArrayList<Pair<String, SigningKey>>()
        if (sharedLegacyFile.isFile) runCatching { out += "" to cache.getOrPut("") { SigningKeyStore(sharedLegacyFile, fallbackPassword()).load() } }
        dir.listFiles()?.filter { it.name.endsWith(".key") }?.forEach { f ->
            val id = f.name.removeSuffix(".key")
            runCatching { out += id to load(id) }
        }
        return out
    }

    @Synchronized private fun load(id: String): SigningKey {
        cache[id]?.let { return it }
        val all = File(dir, "$id.key").readBytes()
        val key = when (String(all, 0, 4, Charsets.US_ASCII)) {
            "MCK1" -> {
                val ivLen = all[4].toInt()
                val iv = all.copyOfRange(5, 5 + ivLen)
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, wrapKey() ?: error("keystore key gone"), GCMParameterSpec(128, iv))
                SigningKeyStore.read(ByteArrayInputStream(c.doFinal(all, 5 + ivLen, all.size - 5 - ivLen)), inner)
            }
            "MCK0", "MCK2" -> SigningKeyStore.read(ByteArrayInputStream(all, 4, all.size - 4), if (all[3] == '2'.code.toByte()) inner else fallbackPassword())
            else -> error("unknown clone key format")
        }
        cache[id] = key
        return key
    }

    /**
     * Old .micloner backups (format 1/2) carry old keys: keep them (app-private, read-only use) so those clones stay
     * updatable. New backups no longer contain keys — fixed keys need none.
     */
    @Synchronized fun importLegacy(id: String, p12: ByteArray, password: CharArray) {
        val key = SigningKeyStore.read(ByteArrayInputStream(p12), password)
        val safeId = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "imported" }
        val f = File(dir.apply { mkdirs() }, "$safeId.key")
        if (f.isFile) return
        val bytes = "MCK2".toByteArray() + ByteArrayOutputStream().also { SigningKeyStore.save(key, it, inner) }.toByteArray()
        File(f.path + ".tmp").apply { writeBytes(bytes); renameTo(f) }
        cache[safeId] = key
    }

    /** Old shared key from a format 1/2 backup (stored next to the others, never used for new clones). */
    fun importLegacyShared(p12: ByteArray, password: CharArray) {
        val key = SigningKeyStore.read(ByteArrayInputStream(p12), password)
        importLegacy("shared-" + (CloneMarker.normFp(key.sha256) ?: "x").take(16), ByteArrayOutputStream().also { SigningKeyStore.save(key, it, inner) }.toByteArray(), inner)
    }

    private fun wrapKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey(ALIAS, null) as? SecretKey
    }.getOrNull()

    companion object { const val ALIAS = "micloner.clonekeys.v1" }
}
