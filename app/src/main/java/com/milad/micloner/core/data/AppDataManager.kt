package com.milad.micloner.core.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.ActivityLog
import com.milad.micloner.core.DiagnosticsLog
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.AppDataTransfer
import com.milad.micloner.engine.KeySource
import com.milad.micloner.engine.McData
import com.milad.micloner.engine.McDataException
import com.milad.micloner.engine.McDataReader
import com.milad.micloner.engine.McDataWriter
import com.milad.micloner.installer.ShizukuBridge
import com.milad.micloner.installer.ShizukuInstaller
import com.milad.micloner.stub.Exporter
import com.milad.micloner.stub.Index
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class DataKind { EXPORT, BATCH_EXPORT, IMPORT, UNDO, CREATE_FROM }

enum class DataPhase { PREPARING, STOPPING, READING, VERIFYING, AWAITING_CONFIRM, SAFETY_BACKUP, WRITING, COMMITTING, DONE, FAILED, CANCELLED,
    /** v1.4.1 #24: building + installing the new clone / waiting for its helper / removing it again after a failure. */
    BUILDING, WAITING_HELPER, ROLLING_BACK }

/** What the import check found; shown to the user before anything is replaced. */
data class ImportPlan(
    val uri: Uri,
    val sourceLabel: String,
    val sourcePackage: String,
    val originalPackage: String,
    val sourceVersionCode: Long,
    val sourceVersionName: String?,
    val createdAt: String,
    val device: String,
    val sameDevice: Boolean,
    val files: Int,
    val bytes: Long,
    val keystoreRisk: String,
    /** Blocking problems (string keys, see `data_block_*`). */
    val blocks: List<String>,
    /** Non-blocking warnings (string keys, see `data_warn_*`). */
    val warnings: List<String>,
    val targetVersionCode: Long,
    /** v1.4.1 #24: set when the plan creates a NEW clone from the file. */
    val create: com.milad.micloner.engine.CloneFromData.Plan? = null,
)

data class DataJob(
    val kind: DataKind,
    val clonePackage: String,
    val label: String,
    val phase: DataPhase,
    val files: Int = 0,
    val totalFiles: Int = 0,
    val bytes: Long = 0,
    val totalBytes: Long = 0,
    val batchIndex: Int = 0,
    val batchTotal: Int = 1,
    val batchFailed: Int = 0,
    val error: String? = null,
    val errorCode: String? = null,
    val plan: ImportPlan? = null,
    val resultName: String? = null,
    val warnings: List<String> = emptyList(),
    /** v1.4.1 #24: the new clone was removed again after a failed import (true) / could not be removed (false). */
    val rolledBack: Boolean? = null,
    /** v1.4.1 #24: build progress of the new clone (0..1) while [phase] is BUILDING. */
    val progress: Float? = null,
    /** v1.4.1 #24: the system is showing its install confirmation. */
    val waitingUser: Boolean = false,
) {
    val running: Boolean get() = phase != DataPhase.DONE && phase != DataPhase.FAILED && phase != DataPhase.CANCELLED && phase != DataPhase.AWAITING_CONFIRM
    val finished: Boolean get() = phase == DataPhase.DONE || phase == DataPhase.FAILED || phase == DataPhase.CANCELLED
    val fraction: Float get() = when {
        progress != null -> progress.coerceIn(0f, 1f)
        totalBytes > 0 -> (bytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        totalFiles > 0 -> (files.toFloat() / totalFiles).coerceIn(0f, 1f)
        else -> 0f
    }
    /** Phases after which cancelling could leave things half-done are not cancellable. */
    val cancellable: Boolean get() = running && phase != DataPhase.COMMITTING && phase != DataPhase.ROLLING_BACK &&
        !(kind == DataKind.CREATE_FROM && (phase == DataPhase.WRITING || phase == DataPhase.WAITING_HELPER))
}

class DataOpException(val code: String, detail: String? = null, cause: Throwable? = null) : Exception(detail ?: code, cause)

/**
 * Export / import / undo of clone app data (research/05 §6.3–6.4). One operation at a time, run in the
 * graph scope under [AppDataService] (foreground) so it survives leaving the screen.
 */
class AppDataManager(private val graph: AppGraph) {
    private val context: Context get() = graph.context
    private val _job = MutableStateFlow<DataJob?>(null)
    val job: StateFlow<DataJob?> = _job.asStateFlow()
    private var running: Job? = null
    private val shizuku by lazy { ShizukuInstaller(context) }

    val busy: Boolean get() = _job.value?.running == true

    private fun set(f: (DataJob) -> DataJob) = _job.update { it?.let(f) }

    private fun launch(initial: DataJob, block: suspend () -> Unit) {
        if (busy) return
        _job.value = initial
        runCatching { ContextCompat.startForegroundService(context, Intent(context, AppDataService::class.java)) }
        running = graph.scope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (c: CancellationException) {
                set { it.copy(phase = DataPhase.CANCELLED) }
            } catch (t: Throwable) {
                val (code, detail) = describe(t)
                DiagnosticsLog.event(context, "data", "${initial.kind} of ${initial.clonePackage} failed [$code]: $detail", t)
                set { it.copy(phase = DataPhase.FAILED, errorCode = code, error = detail) }
            }
        }
    }

    fun cancel() {
        val j = _job.value ?: return
        if (j.phase == DataPhase.AWAITING_CONFIRM) { _job.value = j.copy(phase = DataPhase.CANCELLED); return }
        if (j.cancellable) {
            if (j.kind == DataKind.CREATE_FROM && j.phase == DataPhase.BUILDING) graph.coordinator.cancel()
            running?.cancel()
        }
    }

    fun dismiss() { if (_job.value?.running != true) _job.value = null }

    // ================================================================================================ export

    data class ExportOptions(val includeCache: Boolean = false, val includeNoBackup: Boolean = true, val includeExternal: Boolean = true) {
        fun toHelper() = Exporter.Options().also { it.includeCache = includeCache; it.includeNoBackup = includeNoBackup; it.includeExternal = includeExternal }
    }

    fun fileName(record: CloneRecord): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val safe = record.label.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { record.clonePackage }
        return "$safe – $day.${McData.EXTENSION}"
    }

    fun startExport(record: CloneRecord, target: Uri, password: CharArray, opts: ExportOptions) =
        launch(DataJob(DataKind.EXPORT, record.clonePackage, record.label, DataPhase.PREPARING)) {
            try {
                exportOne(record, userKey(password), opts) { openForWrite(target) }
                verifyWritten({ context.contentResolver.openInputStream(target)!! }, KeySource.Password(password))
                set { it.copy(phase = DataPhase.DONE, resultName = displayName(target)) }
            } catch (t: Throwable) {
                withContext(NonCancellable) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) } }
                throw t
            }
        }

    fun startBatchExport(records: List<CloneRecord>, tree: Uri, password: CharArray, opts: ExportOptions) {
        val first = records.firstOrNull() ?: return
        launch(DataJob(DataKind.BATCH_EXPORT, first.clonePackage, first.label, DataPhase.PREPARING, batchTotal = records.size)) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            var failed = 0
            val key = userKey(password)
            for ((i, r) in records.withIndex()) {
                currentCoroutineContext().ensureActive()
                set { DataJob(DataKind.BATCH_EXPORT, r.clonePackage, r.label, DataPhase.PREPARING, batchIndex = i, batchTotal = records.size, batchFailed = failed) }
                var doc: Uri? = null
                try {
                    if (HelperClient.state(context, r.clonePackage) != HelperState.READY) throw DataOpException("needs_rebuild")
                    doc = DocumentsContract.createDocument(context.contentResolver, parent, McData.MIME, fileName(r))
                        ?: throw DataOpException("saf")
                    val d = doc
                    exportOne(r, key, opts) { openForWrite(d) }
                    verifyWritten({ context.contentResolver.openInputStream(d)!! }, key)
                } catch (c: CancellationException) {
                    doc?.let { d -> withContext(NonCancellable) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, d) } } }
                    throw c
                } catch (t: Throwable) {
                    failed++
                    doc?.let { d -> runCatching { DocumentsContract.deleteDocument(context.contentResolver, d) } }
                }
            }
            set { it.copy(phase = if (failed == records.size) DataPhase.FAILED else DataPhase.DONE, batchIndex = records.size, batchFailed = failed,
                errorCode = if (failed == records.size) "batch_all_failed" else null) }
        }
    }

    /** v1.5.0 #59: password slot with the KDF chosen in Settings (PBKDF2 default, Argon2id optional). */
    private fun userKey(password: CharArray) = KeySource.Password(password, kdf = graph.v150.backupKdf.value)

    /** v1.5.0 #58: zstd when chosen and its native library loads on this phone; gzip otherwise. */
    private fun compression(): Int =
        if (graph.v150.backupCompression.value == "zstd" && com.milad.micloner.engine.ZstdCodec.available) McData.COMP_ZSTD else McData.COMP_GZIP

    /** Streams one clone's data into an `.mcdata` (helper TAR → re-hash → zstd/gzip → AES-GCM). */
    private suspend fun exportOne(
        record: CloneRecord, key: KeySource, opts: ExportOptions, reportPhases: Boolean = true, open: () -> java.io.OutputStream,
    ): Index {
        fun phase(p: DataPhase) { if (reportPhases) set { it.copy(phase = p) } }
        phase(DataPhase.PREPARING)
        var client = HelperClient(context, record.clonePackage)
        try {
            val info = client.info()
            set { it.copy(totalFiles = info.files, totalBytes = info.bytes + (if (opts.includeCache) info.cacheBytes else 0) - (if (opts.includeExternal) 0 else info.externalBytes)) }
            phase(DataPhase.STOPPING)
            if (forceStop(record.clonePackage)) { client.close(); client = HelperClient(context, record.clonePackage) }
            val token = client.begin("export")
            try {
                phase(DataPhase.READING)
                val pfd = client.openExport(token, opts.toHelper())
                val manifest = manifestJson(record, info, opts, cloneExtras(record))
                val ix = try {
                    BufferedOutputStream(open(), 256 * 1024).use { out ->
                        val w = McDataWriter(out, listOf(key), compression())
                        w.putManifest(manifest)
                        val ix = BufferedInputStream(FileInputStream(pfd.fileDescriptor), 256 * 1024).let { input ->
                            AppDataTransfer.helperTarToMcData(input, w) { p ->
                                set { it.copy(files = p.files, bytes = p.bytes) }
                            }
                        }
                        pfd.checkError()
                        w.finish()
                        ix
                    }
                } finally { runCatching { pfd.close() } }
                return ix
            } finally {
                withContext(NonCancellable) { client.end(token) }
            }
        } finally { client.close() }
    }

    /** Re-reads the written file and checks every segment and checksum ("Export verified"). */
    private fun verifyWritten(open: () -> InputStream, key: KeySource) {
        set { it.copy(phase = DataPhase.VERIFYING, files = 0, bytes = 0) }
        BufferedInputStream(open(), 256 * 1024).use { input ->
            McDataReader.verify(input, key) { f, b -> set { it.copy(files = f, bytes = b) } }
        }
    }

    private fun openForWrite(uri: Uri): java.io.OutputStream =
        runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri, "w") ?: throw DataOpException("saf")

    private fun forceStop(pkg: String): Boolean =
        com.milad.micloner.installer.Privileged.ready && shizuku.forceStop(pkg)

    /** v1.4.1 #24: the clone's own record, icon and group, so "Create clone from file" can rebuild it as it was. */
    private suspend fun cloneExtras(record: CloneRecord): JSONObject = withContext(Dispatchers.IO) {
        val o = JSONObject()
        runCatching { o.put("clone", record.toCloneJson()) }
        runCatching {
            record.iconFile?.let { File(it) }?.takeIf { it.isFile && it.length() in 8..(1L shl 20) }?.let { f ->
                o.put("cloneIcon", android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP))
            }
        }
        runCatching {
            record.groupId?.let { gid -> graph.groups.groups.first().firstOrNull { it.id == gid }?.let { g ->
                o.put("groupInfo", JSONObject().put("id", g.id).put("name", g.name).put("color", g.color))
            } }
        }
        o
    }

    private fun manifestJson(record: CloneRecord, info: HelperInfo, opts: ExportOptions, extras: JSONObject? = null): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val creatorVersion = com.milad.micloner.BuildConfigShim.versionName(context)
        return JSONObject().apply {
            put("format", "micloner-appdata"); put("formatVersion", 1)
            put("createdAt", iso.format(Date()))
            put("creator", JSONObject().put("pkg", context.packageName).put("versionName", creatorVersion).put("stubVersion", info.stubVersion))
            put("device", JSONObject().put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL).put("sdkInt", Build.VERSION.SDK_INT)
                .put("release", Build.VERSION.RELEASE).put("abis", JSONArray(Build.SUPPORTED_ABIS.toList())).put("installId", installId()).put("deviceKey", deviceKey())
                .put("fingerprint", Build.FINGERPRINT))
            put("source", JSONObject().put("packageName", record.clonePackage).put("originalPackage", record.sourcePackage)
                .put("cloneIndex", record.index).put("label", record.label).put("versionCode", info.versionCode)
                .put("versionName", info.versionName ?: JSONObject.NULL).put("targetSdk", info.targetSdk))
            put("contents", JSONObject().put("roots", JSONArray(listOfNotNull("ce", "de", if (opts.includeExternal) "ext" else null)))
                .put("includesCache", opts.includeCache).put("includesNoBackup", opts.includeNoBackup).put("includesExternal", opts.includeExternal))
            put("stats", JSONObject().put("files", info.files).put("bytes", info.bytes))
            put("keystore", JSONObject().put("aliases", JSONArray(info.keystoreAliases)).put("encryptedPrefs", JSONArray(info.encryptedPrefs)).put("risk", info.keystoreRisk))
            put("notIncluded", JSONArray(listOf("accounts", "runtimePermissions", "sdcard files outside Android/data")))
            extras?.keys()?.forEach { k -> put(k, extras.get(k)) }
        }.toString()
    }

    /**
     * Stable per-install id, kept in no_backup (never restored onto another phone) and written synchronously.
     * 1.2.0 kept it in SharedPreferences with apply(); a lost write or a reinstall made the same phone look
     * like "another phone".
     */
    private fun installId(): String {
        val f = File(context.noBackupFilesDir, "install_id")
        runCatching { f.readText().trim().takeIf { it.length >= 8 } }.getOrNull()?.let { return it }
        val p = context.getSharedPreferences("data_ops", Context.MODE_PRIVATE)
        val id = p.getString("install_id", null) ?: UUID.randomUUID().toString()
        runCatching { f.writeText(id) }
        p.edit().putString("install_id", id).commit()
        return id
    }

    /** Settings.Secure.ANDROID_ID: per signing key + user + device; survives reinstalling Mi Cloner. */
    private fun deviceKey(): String = runCatching {
        android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID)
    }.getOrNull().orEmpty()

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    // ================================================================================================ import

    private var pendingKey: KeySource? = null
    private var pendingRecord: CloneRecord? = null

    /** Step 1: decrypt and verify the whole file (writes nothing), then check compatibility. */
    fun startImportCheck(record: CloneRecord, source: Uri, password: CharArray) =
        launch(DataJob(DataKind.IMPORT, record.clonePackage, record.label, DataPhase.VERIFYING)) {
            val key = KeySource.Password(password)
            // Fast format check before the slow key derivation.
            BufferedInputStream(context.contentResolver.openInputStream(source)!!, 4096).use { input ->
                val header = com.milad.micloner.engine.McDataHeader.read(input)
                if (!header.hasPassword) throw McDataException(McDataException.Kind.WRONG_PASSWORD, "no password slot")
            }
            val (manifest, ix) = BufferedInputStream(context.contentResolver.openInputStream(source)!!, 256 * 1024).use { input ->
                McDataReader.verify(input, key) { f, b -> set { j -> j.copy(files = f, bytes = b) } }
            }
            val plan = plan(record, source, manifest, ix)
            pendingKey = key; pendingRecord = record
            set { it.copy(phase = DataPhase.AWAITING_CONFIRM, plan = plan, totalFiles = ix.fileCount(), totalBytes = ix.totalBytes(), files = ix.fileCount(), bytes = ix.totalBytes()) }
        }

    private fun plan(record: CloneRecord, uri: Uri, manifestJson: String, ix: Index): ImportPlan {
        val m = runCatching { JSONObject(manifestJson) }.getOrNull() ?: throw DataOpException("bad_manifest")
        if (m.optString("format") != "micloner-appdata") throw DataOpException("bad_manifest")
        val src = m.optJSONObject("source") ?: JSONObject()
        val dev = m.optJSONObject("device") ?: JSONObject()
        val blocks = ArrayList<String>(); val warns = ArrayList<String>()
        val original = src.optString("originalPackage")
        if (original != record.sourcePackage) blocks += "other_app"
        val srcVc = src.optLong("versionCode")
        val targetVc = runCatching {
            val pi = context.packageManager.getPackageInfo(record.clonePackage, 0)
            if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
        }.getOrDefault(-1L)
        if (targetVc in 0 until srcVc) blocks += "older_version"
        if (HelperClient.state(context, record.clonePackage) != HelperState.READY) blocks += "needs_rebuild"
        if (src.optString("packageName") != record.clonePackage && original == record.sourcePackage) warns += "other_clone"
        // Same phone if it is the same Mi Cloner install, or (files from 1.2.1+) the same ANDROID_ID for Mi Cloner on
        // the same model. Files from 1.2.0 carry only installId: when it differs but model + manufacturer match we
        // do not claim "another phone" (it was usually a reinstall), we just stay quiet.
        val dk = dev.optString("deviceKey")
        val sameModel = dev.optString("model") == Build.MODEL && dev.optString("manufacturer") == Build.MANUFACTURER
        val sameDevice = dev.optString("installId") == installId() || (dk.isNotEmpty() && dk == deviceKey() && sameModel)
        val surelyOtherDevice = !sameDevice && (!sameModel || dk.isNotEmpty())
        val otherClone = src.optString("packageName") != record.clonePackage
        val risk = m.optJSONObject("keystore")?.optString("risk") ?: "none"
        // Android Keystore keys belong to one app on one phone: they are missing after a move to another phone OR
        // into another clone (different app id), not when restoring the same clone on the same phone.
        when {
            surelyOtherDevice && risk == "high" -> warns += "keystore_high"
            surelyOtherDevice && risk == "medium" -> warns += "keystore_medium"
            otherClone && risk == "high" -> warns += "keystore_clone_high"
            otherClone && risk == "medium" -> warns += "keystore_clone_medium"
        }
        if (surelyOtherDevice) warns += "other_device"
        if (dev.optInt("sdkInt") > Build.VERSION.SDK_INT) warns += "newer_android"
        val abis = dev.optJSONArray("abis")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
        if (abis.isNotEmpty() && abis.first() != Build.SUPPORTED_ABIS.firstOrNull()) warns += "abi"
        // Free space for the staging copy + safety backup.
        val free = StatFs(context.filesDir.path).availableBytes
        if (free < ix.totalBytes() * 2 + (64L shl 20)) blocks += "no_space"
        return ImportPlan(
            uri = uri, sourceLabel = src.optString("label"), sourcePackage = src.optString("packageName"), originalPackage = original,
            sourceVersionCode = srcVc, sourceVersionName = src.optString("versionName").takeIf { !src.isNull("versionName") },
            createdAt = m.optString("createdAt"), device = listOf(dev.optString("manufacturer"), dev.optString("model")).filter { it.isNotBlank() }.joinToString(" "),
            sameDevice = !surelyOtherDevice, files = ix.fileCount(), bytes = ix.totalBytes(), keystoreRisk = risk,
            blocks = blocks, warnings = warns, targetVersionCode = targetVc,
        )
    }

    /** Step 2 (after the user confirmed the plan): safety backup → stage → verify → journaled swap. */
    fun confirmImport() {
        val j = _job.value ?: return
        val plan = j.plan ?: return
        val record = pendingRecord ?: return
        val key = pendingKey ?: return
        if (j.phase != DataPhase.AWAITING_CONFIRM || plan.blocks.isNotEmpty()) return
        _job.value = null
        launch(j.copy(phase = DataPhase.SAFETY_BACKUP, files = 0, bytes = 0)) {
            val safety = safetyBackup(record)
            // A 1.2.0 helper exits ~600 ms after "end"; give it time to be gone so the import gets a fresh process
            // instead of one that dies mid-stream (the 1.2.0 "helper_died: null").
            kotlinx.coroutines.delay(1500)
            set { it.copy(phase = DataPhase.WRITING, files = 0, bytes = 0, totalFiles = plan.files, totalBytes = plan.bytes) }
            importFrom(record, { context.contentResolver.openInputStream(plan.uri)!! }, key)
            SafetyBackups.markImported(context, record.clonePackage, safety)
            set { it.copy(phase = DataPhase.DONE) }
            pendingKey = null; pendingRecord = null
        }
    }

    /** Restores the automatic pre-import copy. */
    fun startUndo(record: CloneRecord) {
        val f = SafetyBackups.latest(context, record.clonePackage) ?: return
        launch(DataJob(DataKind.UNDO, record.clonePackage, record.label, DataPhase.VERIFYING)) {
            val key = KeySource.RawKey(SafetyBackups.key(context))
            val (_, ix) = BufferedInputStream(FileInputStream(f), 256 * 1024).use { McDataReader.verify(it, key) { a, b -> set { j -> j.copy(files = a, bytes = b) } } }
            if (HelperClient.state(context, record.clonePackage) != HelperState.READY) throw DataOpException("needs_rebuild")
            set { it.copy(phase = DataPhase.WRITING, files = 0, bytes = 0, totalFiles = ix.fileCount(), totalBytes = ix.totalBytes()) }
            importFrom(record, { FileInputStream(f) }, key)
            SafetyBackups.markUndone(context, record.clonePackage)
            set { it.copy(phase = DataPhase.DONE) }
        }
    }

    private suspend fun importFrom(record: CloneRecord, open: () -> InputStream, key: KeySource) {
        var client = HelperClient(context, record.clonePackage)
        try {
            if (forceStop(record.clonePackage)) { client.close(); client = HelperClient(context, record.clonePackage) }
            val token = client.begin("import")
            var committed = false
            try {
                val pfd = client.openImport(token)
                var streamError: Throwable? = null
                try {
                    BufferedOutputStream(FileOutputStream(pfd.fileDescriptor), 256 * 1024).let { out ->
                        BufferedInputStream(open(), 256 * 1024).use { input ->
                            AppDataTransfer.mcDataToHelperTar(McDataReader(input, key), out) { p -> set { it.copy(files = p.files, bytes = p.bytes) } }
                        }
                        out.flush()
                    }
                } catch (t: Throwable) { streamError = t } finally { runCatching { pfd.close() } }
                currentCoroutineContext().ensureActive()
                if (streamError != null) {
                    if (streamError is McDataException) { client.abort(token); throw streamError }
                    // A broken pipe means the helper rejected the stream; ask it why (it never swaps unverified data).
                    val why = runCatching { client.commit(token) }
                    if (why.getOrNull()?.getBoolean("ok") == true) { committed = true; return }
                    client.abort(token)
                    throw DataOpException("commit", why.exceptionOrNull()?.message ?: streamError.message, why.exceptionOrNull() ?: streamError)
                }
                set { it.copy(phase = DataPhase.COMMITTING) }
                val res = withContext(NonCancellable) { client.commit(token) }
                committed = res.getBoolean("ok")
                if (!committed) throw DataOpException("commit", res.getString("error"), res.getString("trace")?.let { HelperException(it) })
                // v1.3.1 S15: re-apply the clone's saved after-install settings (permissions, deny-silently, battery) via Shizuku
                runCatching {
                    val o = com.milad.micloner.core.CloneOptions.fromJson(record.optionsJson)
                    if (o != null && o.needsShizuku && com.milad.micloner.installer.Privileged.ready)
                        com.milad.micloner.core.PostInstall.apply(graph, record.clonePackage, record.sourcePackage, o, null)
                }
            } catch (t: Throwable) {
                if (!committed) withContext(NonCancellable) { client.abort(token) }
                throw t
            } finally {
                withContext(NonCancellable) { client.end(token) }
            }
        } finally { client.close() }
    }

    /** Exports the clone's CURRENT data into private storage (raw-key slot) and verifies it. */
    private suspend fun safetyBackup(record: CloneRecord): File {
        val f = SafetyBackups.newFile(context, record.clonePackage)
        val key = KeySource.RawKey(SafetyBackups.key(context))
        try {
            exportOne(record, key, ExportOptions(includeCache = false, includeNoBackup = true, includeExternal = true), reportPhases = false) { FileOutputStream(f) }
            set { it.copy(phase = DataPhase.SAFETY_BACKUP) }
            BufferedInputStream(FileInputStream(f), 256 * 1024).use { McDataReader.verify(it, key) }
        } catch (t: Throwable) {
            f.delete()
            throw DataOpException("safety_backup", "${t.javaClass.simpleName}: ${t.message}", t)
        }
        set { it.copy(phase = DataPhase.SAFETY_BACKUP) }
        SafetyBackups.prune(context, record.clonePackage)
        return f
    }

    // ======================================================================================= v1.4.1 #24 create from file

    /**
     * Step 1 of "Create a clone from a .mcdata file": decrypt + verify the whole file (writes nothing), read which app
     * and clone it belongs to, and plan the new clone (package, options, blocks, warnings).
     */
    fun startCreateCheck(source: Uri, password: CharArray) =
        launch(DataJob(DataKind.CREATE_FROM, "", "", DataPhase.VERIFYING)) {
            val key = KeySource.Password(password)
            BufferedInputStream(context.contentResolver.openInputStream(source)!!, 4096).use { input ->
                val header = com.milad.micloner.engine.McDataHeader.read(input)
                if (!header.hasPassword) throw McDataException(McDataException.Kind.WRONG_PASSWORD, "no password slot")
            }
            val (manifest, ix) = BufferedInputStream(context.contentResolver.openInputStream(source)!!, 256 * 1024).use { input ->
                McDataReader.verify(input, key) { f, b -> set { j -> j.copy(files = f, bytes = b) } }
            }
            val src = try { com.milad.micloner.engine.CloneFromData.parse(manifest) } catch (e: IllegalArgumentException) { throw DataOpException("bad_manifest") }
            set { it.copy(clonePackage = src.originalPackage, label = src.label) }
            val app = graph.apps.get(src.originalPackage)
            val recorded = graph.clones.clones.first().mapTo(HashSet()) { it.clonePackage }
            fun taken(n: String) = n in recorded || graph.apps.isInstalled(n)
            val fallbacks = buildList {
                if (src.clonePackage.length == src.originalPackage.length) addAll(com.milad.micloner.engine.CompatPackageName.candidates(src.originalPackage))
                for (i in 1..199) add(com.milad.micloner.engine.PackageNames.cloneName(src.originalPackage, i))
            }
            val cp = com.milad.micloner.engine.CloneFromData.plan(src, app?.versionCode, ::taken, fallbacks)
            val m = JSONObject(manifest)
            val dev = m.optJSONObject("device") ?: JSONObject()
            val blocks = ArrayList(cp.blocks); val warns = ArrayList(cp.warnings)
            if (Build.VERSION.SDK_INT < 28) blocks += "needs_android9"
            val dk = dev.optString("deviceKey")
            val sameModel = dev.optString("model") == Build.MODEL && dev.optString("manufacturer") == Build.MANUFACTURER
            val sameDevice = dev.optString("installId") == installId() || (dk.isNotEmpty() && dk == deviceKey() && sameModel)
            val surelyOtherDevice = !sameDevice && (!sameModel || dk.isNotEmpty())
            val risk = m.optJSONObject("keystore")?.optString("risk") ?: "none"
            // A NEW install never has the old Android Keystore keys (they belonged to the old install of the clone).
            when (risk) { "high" -> warns += if (surelyOtherDevice) "keystore_high" else "keystore_clone_high"
                "medium" -> warns += if (surelyOtherDevice) "keystore_medium" else "keystore_clone_medium" }
            if (surelyOtherDevice) warns += "other_device"
            if (dev.optInt("sdkInt") > Build.VERSION.SDK_INT) warns += "newer_android"
            val abis = dev.optJSONArray("abis")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
            if (abis.isNotEmpty() && abis.first() != Build.SUPPORTED_ABIS.firstOrNull()) warns += "abi"
            val free = StatFs(context.filesDir.path).availableBytes
            if (free < ix.totalBytes() * 2 + (256L shl 20)) blocks += "no_space"
            val plan = ImportPlan(
                uri = source, sourceLabel = src.label, sourcePackage = src.clonePackage, originalPackage = src.originalPackage,
                sourceVersionCode = src.versionCode, sourceVersionName = src.versionName, createdAt = src.createdAt,
                device = listOf(dev.optString("manufacturer"), dev.optString("model")).filter { it.isNotBlank() }.joinToString(" "),
                sameDevice = !surelyOtherDevice, files = ix.fileCount(), bytes = ix.totalBytes(), keystoreRisk = risk,
                blocks = blocks.distinct(), warnings = warns.distinct(), targetVersionCode = app?.versionCode ?: -1, create = cp,
            )
            pendingKey = key; pendingRecord = null
            set { it.copy(phase = DataPhase.AWAITING_CONFIRM, plan = plan, totalFiles = ix.fileCount(), totalBytes = ix.totalBytes(), files = ix.fileCount(), bytes = ix.totalBytes()) }
        }

    /**
     * Step 2: build + install the clone (normal clone queue), wait for its data helper, import the verified file.
     * If anything after the install fails, the new clone is removed again ("rollback") — nothing else on the phone
     * was touched, so no safety backup is needed.
     */
    fun confirmCreate() {
        val j = _job.value ?: return
        val plan = j.plan ?: return
        val cp = plan.create ?: return
        val key = pendingKey ?: return
        if (j.phase != DataPhase.AWAITING_CONFIRM || plan.blocks.isNotEmpty()) return
        if (graph.coordinator.isBusy) { _job.value = j.copy(phase = DataPhase.FAILED, errorCode = "busy", plan = null); return }
        _job.value = null
        launch(j.copy(phase = DataPhase.BUILDING, files = 0, bytes = 0, progress = 0f)) {
            val params = createParams(cp) ?: throw DataOpException("original_missing")
            graph.coordinator.start(params)
            graph.coordinator.batch.takeWhile { b -> b != null && !b.finished }.collect { b ->
                val s = b?.items?.firstOrNull() ?: return@collect
                set { it.copy(progress = s.progress.coerceIn(0f, 1f), waitingUser = s.phase == com.milad.micloner.core.JobPhase.WAITING_USER) }
            }
            val item = graph.coordinator.batch.value?.items?.firstOrNull() ?: throw CancellationException("clone build cancelled")
            graph.coordinator.clear()
            if (item.phase != com.milad.micloner.core.JobPhase.DONE) {
                // nothing was installed (engine / install failure): nothing to roll back
                throw DataOpException("build_failed", listOfNotNull(item.errorCode, item.errorDetail).joinToString(": "))
            }
            val pkg = item.params.clonePackage
            set { it.copy(clonePackage = pkg, label = item.params.label, phase = DataPhase.WAITING_HELPER, progress = null, waitingUser = false) }
            try {
                var waited = 0
                while (HelperClient.state(context, pkg) != HelperState.READY && waited < 30_000) { kotlinx.coroutines.delay(500); waited += 500 }
                if (HelperClient.state(context, pkg) != HelperState.READY) throw DataOpException("needs_rebuild", "the new clone's data helper did not start")
                var record: CloneRecord? = null
                waited = 0
                while (record == null && waited < 10_000) {
                    record = graph.clones.clones.first().firstOrNull { it.clonePackage == pkg }
                    if (record == null) { kotlinx.coroutines.delay(300); waited += 300 }
                }
                val rec = record ?: throw DataOpException("io", "clone record missing")
                set { it.copy(phase = DataPhase.WRITING, files = 0, bytes = 0, totalFiles = plan.files, totalBytes = plan.bytes) }
                importFrom(rec, { context.contentResolver.openInputStream(plan.uri)!! }, key)
                // verification after the commit: the clone's helper answers and the clone is still installed
                val after = runCatching { HelperClient(context, pkg).use { it.info() } }
                if (after.isFailure) throw DataOpException("helper", "the clone did not answer after the import: " + after.exceptionOrNull()?.message)
                ActivityLog.add(context, "created_from_data", pkg, rec.label)
                DiagnosticsLog.event(context, "data", "created $pkg from ${plan.sourcePackage} backup (${plan.files} files, same package=${cp.samePackage}, options=${cp.source.hasRecord})")
                set { it.copy(phase = DataPhase.DONE) }
                pendingKey = null
            } catch (t: Throwable) {
                set { it.copy(phase = DataPhase.ROLLING_BACK, progress = null) }
                val removed = withContext(NonCancellable) { rollbackNewClone(pkg) }
                set { it.copy(rolledBack = removed) }
                throw t
            }
        }
    }

    private suspend fun rollbackNewClone(pkg: String): Boolean {
        val gone = runCatching {
            if (graph.apps.isInstalled(pkg) && !graph.uninstallClone(pkg)) return@runCatching false
            var waited = 0
            while (graph.apps.isInstalled(pkg) && waited < 30_000) { kotlinx.coroutines.delay(300); waited += 300 }
            !graph.apps.isInstalled(pkg)
        }.getOrDefault(false)
        if (gone) runCatching {
            graph.clones.remove(pkg)
            com.milad.micloner.core.CloneShortcuts.forget(context, pkg)
            File(graph.iconsDir, "$pkg.png").delete()
            SafetyBackups.forget(context, pkg)
            ActivityLog.add(context, "create_rolled_back", pkg, pkg)
        }
        DiagnosticsLog.event(context, "data", "create-from-file rollback of $pkg: ${if (gone) "removed" else "kept (not removed)"}")
        return gone
    }

    /** The clone as it was (its record from the file) or a default new clone (files from Mi Cloner ≤ 1.4.0). */
    private suspend fun createParams(cp: com.milad.micloner.engine.CloneFromData.Plan): com.milad.micloner.core.CloneParams? = withContext(Dispatchers.IO) {
        val src = cp.source
        val app = graph.apps.get(src.originalPackage) ?: return@withContext null
        val icon = src.iconPng?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
        val rec0 = src.record?.let { runCatching { CloneRecord.fromJson(JSONObject(it)) }.getOrNull() }
        val groupId = restoreGroup(src.group, rec0?.groupId)
        if (rec0 != null) {
            val r = rec0.copy(clonePackage = cp.targetPackage, sourcePackage = src.originalPackage, iconFile = null, groupId = groupId,
                deletedAt = null, keyMissing = false, recovered = null, optionsUnknown = false)
            val base = graph.coordinator.paramsFor(r) ?: return@withContext null
            val pinSet = graph.settings.settings.first().lockPin != null
            base.copy(
                isUpdate = false, icon = icon, compatName = false, dataHelper = true,
                cloneId = if (cp.samePackage) r.cloneId else null, keyId = null, ownKey = r.keyId != null || r.keyKind != "shared",
                lock = r.lock?.takeIf { it != CloneRecord.LOCK_PIN || pinSet },
            )
        } else com.milad.micloner.core.CloneParams(
            sourcePackage = app.packageName, sourceLabel = app.label, sourceApks = app.apkFiles,
            sourceVersionCode = app.versionCode, sourceVersionName = app.versionName,
            clonePackage = cp.targetPackage, index = src.cloneIndex, label = src.label, icon = icon,
            removedPermissions = emptySet(),
            tweaks = com.milad.micloner.engine.ManifestTweaks(linkMode = com.milad.micloner.engine.ManifestTweaks.LINKS_STRIP_VERIFIED),
            groupId = groupId, dataHelper = true, deepRewrite = false, ownKey = true,
        )
    }

    private suspend fun restoreGroup(groupJson: String?, gid: String?): String? = runCatching {
        val groups = graph.groups.groups.first()
        gid?.let { id -> groups.firstOrNull { it.id == id }?.let { return@runCatching it.id } }
        val g = groupJson?.let { JSONObject(it) } ?: return@runCatching null
        val name = g.optString("name").takeIf { it.isNotBlank() } ?: return@runCatching null
        groups.firstOrNull { it.name == name }?.id ?: graph.groups.add(name, g.optInt("color")).id
    }.getOrNull()

    suspend fun info(record: CloneRecord): Result<HelperInfo> = withContext(Dispatchers.IO) {
        runCatching { HelperClient(context, record.clonePackage).use { it.info() } }
    }

    private fun describe(t: Throwable): Pair<String, String?> = when (t) {
        is DataOpException -> t.code to t.message
        is McDataException -> when (t.kind) {
            McDataException.Kind.WRONG_PASSWORD -> "wrong_password"
            McDataException.Kind.BAD_FORMAT, McDataException.Kind.UNSUPPORTED -> "bad_file"
            McDataException.Kind.CHECKSUM, McDataException.Kind.CORRUPTED -> "corrupted"
            McDataException.Kind.TRUNCATED, McDataException.Kind.INCOMPLETE -> "truncated"
        } to t.message
        is HelperException -> (if (t.message?.startsWith("helper_missing") == true) "needs_rebuild" else "helper") to t.message
        is java.io.IOException -> (if (t.message?.contains("ENOSPC") == true || t.message?.contains("No space") == true) "no_space" else "io") to t.message
        else -> "io" to (t.message ?: t.javaClass.simpleName)
    }
}

/** Automatic pre-import copies in private storage, encrypted with a per-install random key (raw-key slot). */
object SafetyBackups {
    private const val KEEP = 3
    private fun dir(context: Context) = File(context.filesDir, "safety").apply { mkdirs() }
    private fun cloneDir(context: Context, pkg: String) = File(dir(context), pkg).apply { mkdirs() }

    @Synchronized fun key(context: Context): ByteArray {
        val f = File(dir(context), ".key")
        if (!f.isFile || f.length() != 32L) f.writeBytes(ByteArray(32).also { SecureRandom().nextBytes(it) })
        return f.readBytes()
    }

    fun newFile(context: Context, pkg: String): File =
        File(cloneDir(context, pkg), "pre-import-${System.currentTimeMillis()}.${McData.EXTENSION}")

    fun list(context: Context, pkg: String): List<File> =
        (cloneDir(context, pkg).listFiles { f -> f.name.endsWith(".${McData.EXTENSION}") } ?: emptyArray()).sortedByDescending { it.lastModified() }

    /** The copy taken before the last import, if that import has not been undone yet. */
    fun latest(context: Context, pkg: String): File? {
        val p = context.getSharedPreferences("data_ops", Context.MODE_PRIVATE)
        val path = p.getString("undo_$pkg", null) ?: return null
        return File(path).takeIf { it.isFile }
    }

    fun markImported(context: Context, pkg: String, safety: File) =
        context.getSharedPreferences("data_ops", Context.MODE_PRIVATE).edit().putString("undo_$pkg", safety.path).putLong("imported_$pkg", System.currentTimeMillis()).apply()

    fun markUndone(context: Context, pkg: String) =
        context.getSharedPreferences("data_ops", Context.MODE_PRIVATE).edit().remove("undo_$pkg").apply()

    fun importedAt(context: Context, pkg: String): Long = context.getSharedPreferences("data_ops", Context.MODE_PRIVATE).getLong("imported_$pkg", 0)

    fun prune(context: Context, pkg: String) {
        val keepPath = latest(context, pkg)?.path
        list(context, pkg).drop(KEEP).forEach { if (it.path != keepPath) it.delete() }
    }

    fun forget(context: Context, pkg: String) {
        cloneDir(context, pkg).deleteRecursively(); markUndone(context, pkg)
    }
}
