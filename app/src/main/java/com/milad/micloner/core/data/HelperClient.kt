package com.milad.micloner.core.data

import android.content.ContentProviderClient
import com.milad.micloner.core.DiagnosticsLog
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.milad.micloner.engine.DataStubSpec
import com.milad.micloner.engine.StubInjector
import com.milad.micloner.stub.Exporter
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.security.MessageDigest

/** Mi Cloner's own identity, baked into every clone's helper. */
object HostIdentity {
    /** 2 = 1.2.1 helper (no self-kill race, stack traces, short fence); 3 = 1.3.2 crash reports; 4 = 1.5.0 clear cache + runtime options (#14–#39); 5 = 1.7.1 health stamps + lock changes after install; 6 = 1.8.0 signature-check bypass (SigKill); 7 = 2.6.0 live SharedPreferences + SQLite data editor. */
    const val STUB_VERSION = 7
    const val LIVE_EDITOR_STUB_VERSION = 7
    @Volatile private var cert: String? = null
    @Volatile private var dex: ByteArray? = null

    /** SHA-256 of Mi Cloner's signing certificate (lowercase hex). */
    fun certSha256(context: Context): String = cert ?: run {
        @Suppress("DEPRECATION")
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!
            if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory.let { arrayOf(it.last()) }
        } else context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures!!
        val d = MessageDigest.getInstance("SHA-256").digest(sigs[0].toByteArray()).joinToString("") { "%02x".format(it) }
        cert = d; d
    }

    fun stubDex(context: Context): ByteArray = dex ?: context.assets.open("stub/micloner-stub.dex").use { it.readBytes() }.also { dex = it }

    /** null on Android 8.x (no appComponentFactory) → the feature is hidden there. */
    /** v1.7.0 loader runtime (assets/stub/micloner-loader.dex), for "Repackage – loader" clones. */
    fun loaderDex(context: Context): ByteArray? =
        if (Build.VERSION.SDK_INT < 28) null
        else runCatching { context.assets.open("stub/micloner-loader.dex").use { it.readBytes() } }.getOrNull()

    /** v1.7.7 runtime of the "Remove ads" / "Allow screenshots" code patches (API 21+, no helper needed). */
    fun rtDex(context: Context): ByteArray? =
        runCatching { context.assets.open("stub/micloner-rt.dex").use { it.readBytes() } }.getOrNull()

    fun dataStubSpec(context: Context): DataStubSpec? =
        if (Build.VERSION.SDK_INT < 28) null
        else runCatching { DataStubSpec(stubDex(context), context.packageName, certSha256(context), STUB_VERSION) }.getOrNull()
}

enum class HelperState { NOT_INSTALLED, OS_TOO_OLD, NEEDS_REBUILD, READY }

data class HelperInfo(
    val stubVersion: Int,
    val versionCode: Long,
    val versionName: String?,
    val targetSdk: Int,
    val files: Int,
    val bytes: Long,
    val internalBytes: Long,
    val externalBytes: Long,
    val cacheBytes: Long,
    val keystoreAliases: List<String>,
    val encryptedPrefs: List<String>,
    val json: String,
) {
    /** none / medium (Keystore keys exist) / high (EncryptedSharedPreferences etc.). */
    val keystoreRisk: String get() = when {
        encryptedPrefs.isNotEmpty() -> "high"
        keystoreAliases.isNotEmpty() -> "medium"
        else -> "none"
    }

    companion object {
        fun parse(json: String): HelperInfo {
            val o = JSONObject(json)
            val roots = o.optJSONObject("roots") ?: JSONObject()
            fun rb(k: String) = roots.optJSONObject(k)?.optLong("bytes") ?: 0L
            fun list(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
            return HelperInfo(
                stubVersion = o.optInt("stubVersion"),
                versionCode = o.optLong("versionCode"),
                versionName = o.optString("versionName").takeIf { !o.isNull("versionName") },
                targetSdk = o.optInt("targetSdk"),
                files = o.optInt("files"),
                bytes = o.optLong("bytes"),
                internalBytes = rb("ce") + rb("de"),
                externalBytes = rb("ext"),
                cacheBytes = o.optLong("cacheBytes"),
                keystoreAliases = list("keystoreAliases"),
                encryptedPrefs = list("encryptedPrefs"),
                json = json,
            )
        }
    }
}

/** [helperTrace] = stack trace reported by the helper inside the clone (if any). */
class HelperException(message: String, cause: Throwable? = null, val helperTrace: String? = null) : IOException(message, cause)

/**
 * Talks to the helper inside one clone through an UNSTABLE provider client (the helper process exits after
 * each operation; a stable reference would take Mi Cloner down with it).
 */
class HelperClient(private val context: Context, val clonePackage: String) : Closeable {
    private val authority = StubInjector.authority(clonePackage)
    private var client: ContentProviderClient = acquire()

    private fun acquire(): ContentProviderClient =
        context.contentResolver.acquireUnstableContentProviderClient(authority) ?: throw HelperException("helper_missing")

    private fun describe(e: Throwable) = "${e.javaClass.simpleName}${e.message?.let { ": $it" } ?: ""}"

    /**
     * [retry] = idempotent calls (info / begin / progress): if the helper process died (DeadObjectException, e.g. a
     * 1.2.0 helper that exits 600 ms after "end"), re-acquire once — the system starts a fresh helper process.
     */
    private fun call(method: String, arg: String? = null, extras: Bundle? = null, retry: Boolean = false): Bundle {
        val b = try {
            client.call(method, arg, extras)
        } catch (e: SecurityException) {
            throw HelperException("helper_denied: ${describe(e)}", e)
        } catch (e: android.os.DeadObjectException) {
            if (!retry) throw HelperException("helper_died: the helper process inside the clone stopped during '$method' (${describe(e)})", e)
            DiagnosticsLog.event(context, "helper", "helper died during '$method'; restarting it once", e)
            runCatching { client.close() }
            Thread.sleep(300)
            client = acquire()
            try { client.call(method, arg, extras) } catch (e2: Exception) {
                throw HelperException("helper_died: '$method' failed again after restart (${describe(e2)})", e2)
            }
        } catch (e: Exception) {
            throw HelperException("helper_died: '$method' → ${describe(e)}", e)
        } ?: throw HelperException("helper_no_reply: '$method'")
        if (b.containsKey("ok") && !b.getBoolean("ok")) {
            throw HelperException(b.getString("error") ?: "helper error in '$method'", null, b.getString("trace"))
        }
        return b
    }

    /** v1.5.0 #49: deletes the clone's cache folders (helper 4+). @return bytes freed. */
    fun clearCache(): Long = call("clearCache").getLong("freed")

    fun info(): HelperInfo = HelperInfo.parse(call("info", retry = true).getString("json") ?: throw HelperException("no info"))
    fun begin(op: String): String = call("begin", null, Bundle().apply { putString("op", op) }, retry = true).getString("token") ?: throw HelperException("no token")
    /** v1.3.2 S10: crash reports recorded inside the clone (stub ≥ 3), newest first. */
    fun crashes(): String = call("crashes", retry = true).getString("text") ?: ""
    fun clearCrashes(): Int = call("clearCrashes", retry = true).getInt("cleared")
    /** v1.7.1 lock change after install (stub ≥ 5): lock.* keys; an empty lock.type turns the lock off. */
    fun lockSet(props: Map<String, String>): Bundle = call("lockSet", null, Bundle().apply { props.forEach { (k, v) -> putString(k, v) } })
    fun lockClear(): Bundle = call("lockClear")
    /** v2.8.0 #26: live CloneRt overlay without rebuilding APK. */
    fun rtSet(props: Map<String, String>): Bundle = call("rtSet", null, Bundle().apply { props.forEach { (k, v) -> putString(k, v) } })
    fun rtClear(): Bundle = call("rtClear")
    fun progress(): Pair<Int, Long> = call("progress", retry = true).let { it.getInt("files") to it.getLong("bytes") }
    fun commit(token: String): Bundle = call("commit", token)
    fun abort(token: String) = runCatching { call("abort", token) }
    fun end(token: String) = runCatching { call("end", token) }

    /** Reuses this client's retry, DeadObject recovery, and error wrapping for live Data Editor calls (stub ≥ 7). */
    internal fun callBundle(method: String, extras: Bundle? = null, retry: Boolean = false): Bundle =
        call(method, null, extras, retry)

    fun openExport(token: String, opts: Exporter.Options): ParcelFileDescriptor =
        client.openFile(Uri.parse("content://$authority/export/$token?${opts.toQuery()}"), "r") ?: throw HelperException("no export stream")

    fun openImport(token: String): ParcelFileDescriptor =
        client.openFile(Uri.parse("content://$authority/import/$token"), "w") ?: throw HelperException("no import stream")

    override fun close() { runCatching { client.close() } }

    companion object {
        fun state(context: Context, clonePackage: String): HelperState {
            val pm = context.packageManager
            val ai = runCatching { pm.getApplicationInfo(clonePackage, PackageManager.GET_META_DATA) }.getOrNull()
                ?: return HelperState.NOT_INSTALLED
            if (Build.VERSION.SDK_INT < 28) return HelperState.OS_TOO_OLD
            val v = ai.metaData?.get(StubInjector.META_STUB_VERSION)?.toString()?.toIntOrNull() ?: 0
            if (v < 1) return HelperState.NEEDS_REBUILD
            if (pm.resolveContentProvider(StubInjector.authority(clonePackage), 0) == null) return HelperState.NEEDS_REBUILD
            return HelperState.READY
        }
    }
}
