package com.milad.micloner.core.recovery

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.DiagnosticsLog
import com.milad.micloner.core.IconRenderer
import com.milad.micloner.data.CloneGroup
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.CloneManifest
import com.milad.micloner.engine.CloneMarker
import com.milad.micloner.engine.CloneRecovery
import com.milad.micloner.engine.LegacyClones
import com.milad.micloner.engine.StubInjector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * v1.3.2 — "Mi Cloner always finds its clones again" (research/10). The clone itself is the record:
 *  - every clone carries meta-data com.milad.micloner.CLONE + assets/micloner/clone.json (all its settings);
 *  - signing keys are FIXED (derived from the package name), so nothing has to be saved anywhere;
 *  - [discover] runs on every start and on every package change, merges what it finds into the database
 *    ([CloneRecovery] rules) and marks clones signed with an old (1.0–1.3.1) key.
 */
class Recovery(private val graph: AppGraph) {
    private val ctx: Context get() = graph.context
    private val mutex = Mutex()

    data class Status(
        val scanning: Boolean = false,
        val lastScanAt: Long = 0,
        val found: Int = 0,
        val added: Int = 0,
        val keysMissing: Int = 0,
        val oldKeys: Int = 0,
        val lastError: String? = null,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    /** Shown once when a start with an EMPTY database (clear data / reinstall) brought clones back. */
    data class Offer(val restored: Int, val oldKeys: Int)
    private val _offer = MutableStateFlow<Offer?>(null)
    val offer: StateFlow<Offer?> = _offer.asStateFlow()
    fun dismissOffer() { _offer.value = null }

    /** Called once per process start (background, after the first frame). */
    fun onAppStart() {
        graph.scope.launch(Dispatchers.IO) {
            delay(900)
            // v2.0.0 #1: deletion is permanent — whatever the old 30-day "Recently deleted" still held is wiped now
            runCatching { com.milad.micloner.core.ClonePurge.purgeRecentlyDeleted(graph) }
            val fresh = runCatching { graph.clones.snapshot().isEmpty() }.getOrDefault(false)
            val r = discover("start")
            if (fresh && r.created > 0) _offer.value = Offer(r.created, r.keysMissing + r.oldKeys)
        }
    }

    // ------------------------------------------------------------------------------------------- discovery

    private fun cacheFile() = File(ctx.filesDir, "recovery/scan-cache.json").apply { parentFile?.mkdirs() }

    @Volatile private var scanJob: Job? = null
    @Volatile private var lastAutoScanAt = 0L

    /** Debounced background scan with a short cooldown so batch installs don't trigger repeated full scans. */
    fun discoverAsync(reason: String) {
        if (scanJob?.isActive == true) return
        val elapsed = System.currentTimeMillis() - lastAutoScanAt
        val waitMs = if (elapsed in 0L..10_000L) maxOf(2_500L, 10_000L - elapsed) else 2_500L
        scanJob = graph.scope.launch(Dispatchers.IO) {
            delay(waitMs)
            lastAutoScanAt = System.currentTimeMillis()
            runCatching { discover(reason) }
        }
    }

    data class ScanResult(val found: Int, val created: Int, val refreshed: Int, val keysMissing: Int, val notInstalled: Int, val oldKeys: Int = 0)

    /** Scans the phone and merges. Safe to call any time; never blocks the UI (IO + mutex). */
    suspend fun discover(reason: String): ScanResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            _status.value = _status.value.copy(scanning = true)
            val t0 = System.currentTimeMillis()
            try {
                val r = scanAndMerge()
                DiagnosticsLog.event(ctx, "recovery", "scan ($reason) ${System.currentTimeMillis() - t0} ms: found ${r.found}, new ${r.created}, refreshed ${r.refreshed}, key missing ${r.keysMissing}, old key ${r.oldKeys}, not installed ${r.notInstalled}")
                _status.value = _status.value.copy(scanning = false, lastScanAt = System.currentTimeMillis(), found = r.found, added = r.created, keysMissing = r.keysMissing, oldKeys = r.oldKeys, lastError = null)
                r
            } catch (t: Throwable) {
                DiagnosticsLog.event(ctx, "recovery", "scan ($reason) failed: ${t.message}", t)
                _status.value = _status.value.copy(scanning = false, lastError = t.message)
                ScanResult(0, 0, 0, 0, 0)
            }
        }
    }

    private class Seen(val pkg: String, val info: PackageInfo, val certSha: String?, val cert: X509Certificate?)

    @Suppress("DEPRECATION")
    private fun installedPackages(pm: PackageManager): List<PackageInfo> {
        val sig = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val flags = PackageManager.GET_META_DATA or sig or PackageManager.MATCH_DISABLED_COMPONENTS
        return if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        else pm.getInstalledPackages(flags)
    }

    @Suppress("DEPRECATION")
    private fun firstCert(pi: PackageInfo): X509Certificate? = runCatching {
        val sigs = if (Build.VERSION.SDK_INT >= 28) pi.signingInfo?.let { si ->
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory?.lastOrNull()?.let { arrayOf(it) } ?: si.apkContentsSigners
        } else pi.signatures
        val raw = sigs?.firstOrNull()?.toByteArray() ?: return null
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(raw)) as X509Certificate
    }.getOrNull()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Fingerprint of the certificate an installed package is signed with (hex lower case), or null. */
    fun installedCertSha(pkg: String): String? = runCatching {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        firstCert(pm.getPackageInfo(pkg, flags))?.encoded?.let(::sha)
    }.getOrNull()

    private suspend fun scanAndMerge(): ScanResult {
        val pm = ctx.packageManager
        val self = ctx.packageName
        val all = installedPackages(pm)
        val installed = all.mapTo(HashSet()) { it.packageName }
        val knownFps = graph.cloneKeys.legacyFingerprints()
        val cache = runCatching { JSONObject(cacheFile().readText()) }.getOrDefault(JSONObject())
        val newCache = JSONObject()
        val found = ArrayList<CloneRecovery.Found>()
        val seen = HashMap<String, Seen>()
        for (pi in all) {
            val ai = pi.applicationInfo ?: continue
            if (pi.packageName == self || (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
            val meta = ai.metaData
            val marked = meta?.containsKey(CloneMarker.META_ID) == true
            val c = cache.optJSONObject(pi.packageName)
            // Cache: a package that was "not ours" at this lastUpdateTime stays not ours (unless our key set grew).
            if (!marked && c != null && c.optLong("u") == pi.lastUpdateTime && c.optString("v") == "none" && c.optInt("k") == knownFps.size) {
                newCache.put(pi.packageName, c); continue
            }
            val cert = firstCert(pi)
            val certSha = cert?.encoded?.let(::sha)
            seen[pi.packageName] = Seen(pi.packageName, pi, certSha, cert)
            if (marked) {
                val m = CloneMarker.read(File(ai.publicSourceDir ?: ai.sourceDir))
                if (m != null && m.clonePackage == pi.packageName) {
                    found += CloneRecovery.Marked(pi.packageName, m)
                    newCache.put(pi.packageName, JSONObject().put("u", pi.lastUpdateTime).put("v", "marked")); continue
                }
            }
            val signals = LegacyClones.Signals(
                packageName = pi.packageName,
                metaKeys = meta?.keySet()?.toSet() ?: emptySet(),
                appComponentFactory = if (Build.VERSION.SDK_INT >= 28) ai.appComponentFactory else null,
                certSubject = cert?.subjectX500Principal?.name, certIssuer = cert?.issuerX500Principal?.name, certSha256 = certSha,
                hasIdentityJson = meta?.containsKey(StubInjector.META_PROFILE) == true,
            )
            val v = LegacyClones.classify(signals, knownFps, self)
            if (v.strength == LegacyClones.Strength.STRONG || marked) {
                val launch = runCatching { pm.getLaunchIntentForPackage(pi.packageName)?.component?.className }.getOrNull()
                val (src, idx) = LegacyClones.guessSource(pi.packageName, installed, listOfNotNull(ai.className, launch))
                val label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(pi.packageName)
                found += CloneRecovery.Legacy(pi.packageName, if (marked) LegacyClones.Verdict(LegacyClones.Strength.STRONG, v.reasons + "marker-unreadable") else v, src, idx, label)
                newCache.put(pi.packageName, JSONObject().put("u", pi.lastUpdateTime).put("v", "legacy"))
            } else {
                newCache.put(pi.packageName, JSONObject().put("u", pi.lastUpdateTime).put("v", "none").put("k", knownFps.size))
            }
        }
        runCatching { cacheFile().writeText(newCache.toString()) }

        val before = graph.clones.snapshot()
        val plan = CloneRecovery.plan(before.map { CloneRecovery.Known(it.clonePackage, it.cloneId, it.updatedAt) }, found, installed)
        var created = 0; var refreshed = 0
        val groupsToEnsure = ArrayList<CloneGroup>()
        val built = HashMap<String, CloneRecord>()
        for (a in plan) {
            val f = a.found
            when (a.kind) {
                CloneRecovery.Kind.CREATE, CloneRecovery.Kind.REFRESH -> {
                    val m = (f as CloneRecovery.Marked).manifest
                    val old = before.firstOrNull { it.clonePackage == a.pkg }
                    val rec = fromManifest(m, old, seen[a.pkg]) ?: continue
                    m.group?.let { g -> runCatching { CloneGroup.fromJson(JSONObject(g)) }.getOrNull()?.let(groupsToEnsure::add) }
                    built[a.pkg] = rec
                    if (a.kind == CloneRecovery.Kind.CREATE) created++ else refreshed++
                }
                CloneRecovery.Kind.ADOPT -> {
                    val m = (f as CloneRecovery.Marked).manifest
                    before.firstOrNull { it.clonePackage == a.pkg }?.let { built[a.pkg] = it.copy(cloneId = m.cloneId, keySha256 = it.keySha256 ?: m.keySha256) }
                }
                CloneRecovery.Kind.CREATE_LEGACY -> {
                    legacyRecord(f as CloneRecovery.Legacy, seen[a.pkg])?.let { built[a.pkg] = it; created++ }
                }
                else -> Unit
            }
        }
        // Groups first so the records never point at a missing group.
        if (groupsToEnsure.isNotEmpty()) {
            val have = graph.groups.groups.first().mapTo(HashSet()) { it.id }
            for (g in groupsToEnsure.distinctBy { it.id }) if (g.id !in have) graph.groups.ensure(g)
        }
        // Key matching for every installed record (also the ones that did not change).
        var missing = 0
        var oldKeys = 0
        graph.clones.mutate { list ->
            val merged = LinkedHashMap<String, CloneRecord>()
            list.forEach { merged[it.clonePackage] = it }
            built.forEach { (k, v) -> merged[k] = v }
            merged.values.map { r ->
                if (r.clonePackage !in installed) r
                else {
                    val fp = seen[r.clonePackage]?.certSha ?: installedCertSha(r.clonePackage)
                    val m = matchKey(if (r.deletedAt != null) r.copy(deletedAt = null) else r, fp)
                    if (m.keyMissing) missing++ else if (m.keyKind == "legacy") oldKeys++
                    m
                }
            }
        }
        val notInstalled = plan.count { it.kind == CloneRecovery.Kind.NOT_INSTALLED }
        if (created > 0 || refreshed > 0) runCatching { com.milad.micloner.core.identity.IdentityRegistry.sync(graph) }
        return ScanResult(found.size, created, refreshed, missing, notInstalled, oldKeys)
    }

    /** A record rebuilt from the clone's own clone.json; device-local fields come from [old] or the installed package. */
    private fun fromManifest(m: CloneManifest, old: CloneRecord?, seen: Seen?): CloneRecord? = runCatching {
        val o = JSONObject(m.record)
        o.put("clonePackage", m.clonePackage)
        if (!o.has("sourcePackage")) o.put("sourcePackage", m.sourcePackage)
        if (!o.has("label")) o.put("label", m.label)
        val base = CloneRecord.fromJson(o)
        val apk = seen?.info?.applicationInfo?.let { File(it.publicSourceDir ?: it.sourceDir) }
        val icon = old?.iconFile?.takeIf { File(it).isFile }
            ?: apk?.let(CloneMarker::readIcon)?.let { saveIcon(m.clonePackage, it) }
        base.copy(
            cloneId = m.cloneId, iconFile = icon, keySha256 = seen?.certSha ?: m.keySha256,
            keyId = base.keyId ?: m.keyId, keyKind = base.keyKind ?: m.keyKind,
            recovered = old?.recovered ?: if (old == null) "marker" else null,
            note = base.note ?: old?.note, deletedAt = null, keyMissing = false,
            createdAt = minOf(base.createdAt.takeIf { it > 0 } ?: m.createdAt, old?.createdAt ?: Long.MAX_VALUE),
        )
    }.onFailure { DiagnosticsLog.event(ctx, "recovery", "clone.json of ${m.clonePackage} unreadable: ${it.message}", it) }.getOrNull()

    private fun legacyRecord(f: CloneRecovery.Legacy, seen: Seen?): CloneRecord? {
        val pi = seen?.info ?: return null
        val pm = ctx.packageManager
        val src = f.sourceGuess
        val srcLabel = src?.let { s -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(s, 0)).toString() }.getOrNull() } ?: src ?: f.label
        val meta = pi.applicationInfo?.metaData
        val icon = runCatching { pm.getApplicationIcon(pi.packageName).toBitmap(192, 192) }.getOrNull()?.let { saveIcon(pi.packageName, IconRenderer.toPng(it)) }
        @Suppress("DEPRECATION")
        val vc = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        return CloneRecord(
            clonePackage = pi.packageName,
            sourcePackage = src ?: pi.packageName,
            sourceLabel = srcLabel,
            label = f.label,
            index = f.index.coerceAtLeast(1),
            sourceVersionCode = vc,
            sourceVersionName = pi.versionName,
            createdAt = pi.firstInstallTime,
            updatedAt = pi.lastUpdateTime,
            iconFile = icon,
            removedPermissions = emptyList(),
            disableBackup = false, excludeFromRecents = false, forceOrientation = null, resizeable = null,
            fromFile = src == null,
            dataHelper = meta?.containsKey(StubInjector.META_STUB_VERSION) == true,
            // < ENGINE_REBUILD_BELOW → the Clones screen offers a data-preserving rebuild
            engineVersion = 1,
            identityJson = com.milad.micloner.core.identity.IdentityRegistry.readFromApk(ctx, pi.packageName)?.toJson(),
            packageMode = when {
                Regex(".+\\.clone\\d+$").matches(pi.packageName) -> "cloneN"
                src != null && src.length == pi.packageName.length -> "compatible"
                else -> "custom"
            },
            keySha256 = seen.certSha,
            recovered = "legacy",
            optionsUnknown = true,
            cloneId = null,
        )
    }

    private fun saveIcon(pkg: String, png: ByteArray): String? = runCatching {
        File(graph.iconsDir, "$pkg.png").also { it.writeBytes(png) }.absolutePath
    }.getOrNull()

    // ------------------------------------------------------------------------------------------- keys

    /** Fixed key → permanent; an old key we still hold → works, "rebuild once"; an old key we lost → key missing. */
    private fun matchKey(r: CloneRecord, installedFp: String?): CloneRecord {
        val fp = CloneMarker.normFp(installedFp) ?: return r
        if (graph.cloneKeys.isFixed(r.clonePackage, fp)) {
            val own = fp == CloneMarker.normFp(com.milad.micloner.engine.FixedKeys.forPackage(r.clonePackage).sha256)
            return r.copy(keySha256 = fp, keyMissing = false, keyId = if (own) com.milad.micloner.engine.FixedKeys.OWN_ID else null,
                keyKind = if (own) com.milad.micloner.engine.FixedKeys.KIND else com.milad.micloner.engine.FixedKeys.KIND_SHARED)
        }
        val held = graph.cloneKeys.resolve(r.clonePackage, r.keyId != null, fp)
        return if (held != null) r.copy(keySha256 = fp, keyMissing = false, keyId = held.keyId, keyKind = "legacy")
        else r.copy(keySha256 = fp, keyMissing = true, keyKind = "legacy")
    }
}
