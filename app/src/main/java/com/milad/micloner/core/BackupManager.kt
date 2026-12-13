package com.milad.micloner.core

import android.util.Base64
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.BackupCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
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
 * Full backup as one encrypted `.micloner` file:
 *   "MICLONER" magic | u8 format | u32 PBKDF2 iterations | 16-byte salt | 12-byte IV | AES-256-GCM(gzip(JSON))
 * The key is PBKDF2-HMAC-SHA256(password). JSON holds the signing key (PKCS#12, same password), clone records
 * (incl. their device profiles), their icons, groups, presets and settings; format 2 adds every per-clone signing
 * key (PKCS#12, same password) so clones keep updating in place and keep their Android ID after a restore.
 * Format 3 (v1.3.2) has no keys at all; format 4 (v1.5.0) adds Argon2id and zstd (envelope in engine BackupCodec).
 */
object BackupManager {
    private val MAGIC = "MICLONER".toByteArray()
    /** 3 (v1.3.2) is still written for PBKDF2 + gzip; 4 (v1.5.0) when Argon2id or zstd is chosen. See [BackupCodec]. */
    private const val FORMAT = 4
    private const val ITERATIONS = 120_000

    class WrongPassword : Exception("wrong password")
    class BadFile : Exception("not a Mi Cloner backup")

    data class Restored(val records: List<CloneRecord>, val groups: Int, val presets: Int)

    private fun derive(pw: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(pw, salt, iterations, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    suspend fun export(graph: AppGraph, out: OutputStream, password: CharArray) = withContext(Dispatchers.IO) {
        val records = graph.clones.clones.first()
        val icons = JSONObject()
        for (r in records) {
            val f = r.iconFile?.let(::File) ?: continue
            if (f.isFile) icons.put(r.clonePackage, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
        }
        val json = JSONObject().apply {
            put("format", FORMAT)
            put("createdAt", System.currentTimeMillis())
            put("clones", JSONArray(graph.clones.exportJson()))
            put("icons", icons)
            put("groups", JSONArray(graph.groups.exportJson()))
            put("presets", JSONArray(graph.presets.exportJson()))
            put("templates", JSONArray(graph.templates.exportJson()))
            put("settings", JSONObject(graph.settings.exportJson()))
            put("v150", JSONObject(graph.v150.exportJson()))
        }
        out.write(BackupCodec.encode(json.toString(), password, graph.v150.backupKdf.value, graph.v150.backupCompression.value == "zstd"))
        out.flush()
    }

    suspend fun import(graph: AppGraph, input: InputStream, password: CharArray): Restored = withContext(Dispatchers.IO) {
        val decoded = try { BackupCodec.decode(input.readBytes(), password) }
            catch (e: BackupCodec.WrongPassword) { throw WrongPassword() } catch (e: BackupCodec.BadFile) { throw BadFile() }
        val json = JSONObject(decoded.json)

        // 1) old keys (format 1/2 backups): kept read-only so those old clones stay updatable until rebuilt once
        json.optString("key", "").takeIf { it.isNotEmpty() }?.let { k ->
            runCatching { graph.cloneKeys.importLegacyShared(Base64.decode(k, Base64.NO_WRAP), password) }
                .onFailure { DiagnosticsLog.event(graph.context, "backup", "old shared key not restored: ${it.message}", it) }
        }
        json.optJSONObject("cloneKeys")?.let { ck ->
            for (id in ck.keys()) runCatching { graph.cloneKeys.importLegacy(id, Base64.decode(ck.getString(id), Base64.NO_WRAP), password) }
                .onFailure { DiagnosticsLog.event(graph.context, "backup", "clone key $id not restored: ${it.message}", it) }
        }

        // 2) icons + records (icon paths re-pointed at this phone's files dir)
        val icons = json.optJSONObject("icons") ?: JSONObject()
        val clonesArr = json.optJSONArray("clones") ?: JSONArray()
        val records = List(clonesArr.length()) { CloneRecord.fromJson(clonesArr.getJSONObject(it)) }.map { r ->
            val b64 = icons.optString(r.clonePackage, "")
            if (b64.isNotEmpty()) {
                val f = File(graph.iconsDir, "${r.clonePackage}.png")
                f.writeBytes(Base64.decode(b64, Base64.NO_WRAP))
                r.copy(iconFile = f.absolutePath)
            } else r.copy(iconFile = null)
        }
        graph.clones.importJson(JSONArray().apply { records.forEach { put(it.toJson()) } }.toString())
        // v2.3.0 restored clones that are not installed here stay as "Not installed" (ready to rebuild), never auto-removed
        runCatching { CloneAutoRemove.forgetInstalled(graph.context, records.map { it.clonePackage }.filter { !CloneAutoRemove.isInstalled(graph.context, it) }) }

        // 3) groups, presets, settings
        val groups = json.optJSONArray("groups") ?: JSONArray()
        graph.groups.importJson(groups.toString())
        val presets = json.optJSONArray("presets") ?: JSONArray()
        graph.presets.importJson(presets.toString())
        json.optJSONArray("templates")?.let { graph.templates.importJson(it.toString()) }
        json.optJSONObject("settings")?.let { graph.settings.importJson(it.toString()) }
        json.optJSONObject("v150")?.let { graph.v150.importJson(it.toString()) }
        // v1.3.2: match the restored records to the installed clones and their keys right away
        runCatching { graph.recovery.discover("backup restore") }
        Restored(records, groups.length(), presets.length())
    }
}
