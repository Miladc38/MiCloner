package com.milad.micloner.core

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.ContextCompat
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.CloneEngine
import com.milad.micloner.engine.CloneEvent
import com.milad.micloner.engine.CloneRequest
import com.milad.micloner.engine.CloneStep
import com.milad.micloner.engine.ManifestTweaks
import com.milad.micloner.installer.InstallState
import com.milad.micloner.installer.PendingConfirm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Everything the editor decided; enough to build (and later rebuild) a clone. */
data class CloneParams(
    val sourcePackage: String,
    val sourceLabel: String,
    val sourceApks: List<File>,
    val sourceVersionCode: Long,
    val sourceVersionName: String?,
    val clonePackage: String,
    val index: Int,
    val label: String,
    /** Final 192px launcher icon, or null to keep the original icon. */
    val icon: Bitmap?,
    val removedPermissions: Set<String>,
    val tweaks: ManifestTweaks,
    val fromFile: Boolean = false,
    val isUpdate: Boolean = false,
    val groupId: String? = null,
    /** null, [CloneRecord.LOCK_BIOMETRIC] or [CloneRecord.LOCK_PIN]. */
    val lock: String? = null,
    val styleJson: String? = null,
    /** Inject the data export/import helper (Android 9+). */
    val dataHelper: Boolean = true,
    /**
     * Batch clones: icon rendered lazily at build time from this base bitmap + [styleJson]
     * (keeps memory flat for hundreds of clones and lets a resumed queue rebuild icons).
     */
    val iconBase: File? = null,
    /** A pre-rendered final icon on disk (resumed queue). */
    val iconFile: File? = null,
    /** v1.3: same-length "compatible" package name (new clones; the engine may pick the next candidate). */
    val compatName: Boolean = false,
    /** v1.3: classified rewrite of package-derived strings (research/07 A.5). */
    val deepRewrite: Boolean = false,
    /** v1.3: sign with the clone's own key ([keyId], created on first build when null). false = shared key. */
    val ownKey: Boolean = false,
    val keyId: String? = null,
    /** v1.3 device profile: a fixed profile (rebuilds) … */
    val identityJson: String? = null,
    /** … or one to generate at build time: brand key + marketing name (null = random model of the brand). */
    val profileBrand: String? = null,
    val profileModel: String? = null,
    /** v1.3 aggressive: same-length package patch in native libraries (experimental). */
    val patchNativeLibs: Boolean = false,
    /** v1.3 clone-menu options (research/08). */
    val options: CloneOptions = CloneOptions.NEW,
    /** Filled after the build: the engine's package mode (diagnostics / record). */
    val packageModeOut: String? = null,
    /** v1.3.2: the clone's stable id (kept across rebuilds; new clones get one at build time). */
    val cloneId: String? = null,
    /** v1.3.2: SHA-256 of the signing certificate + key kind, filled at build time. */
    val keySha256: String? = null,
    val keyKind: String? = null,
    /** v1.4.1 tags (kept on rebuild; the existing record's tags win). */
    val tags: List<String> = emptyList(),
)


/**
 * Runs engine -> installer -> repository. Work is a sequential queue: each install needs its own confirmation
 * without root, so the next session is only created after the previous one finished. Updates of clones we
 * installed are silent on Android 12+ (USER_ACTION_NOT_REQUIRED, Mi Cloner is the installer of record).
 */
class CloneCoordinator(private val graph: AppGraph) {
    private val _batch = MutableStateFlow<BatchState?>(null)
    val batch: StateFlow<BatchState?> = _batch.asStateFlow()
    private val _job = MutableStateFlow<CloneJobState?>(null)
    /** The item currently running (or the last one), for the single-clone hero screen. */
    val job: StateFlow<CloneJobState?> = _job.asStateFlow()
    private var running: Job? = null
    /**
     * v2.3.5 multi-clone batches build EVERY clone first and only then show the install dialogs, one after another
     * (same dialogs as before). While true, [run] keeps each built clone in [pendingInstalls] instead of installing it.
     */
    @Volatile private var buildAllFirst = false
    private val pendingInstalls = java.util.Collections.synchronizedList(mutableListOf<Pair<Int, Built>>())

    val isBusy: Boolean get() = _batch.value?.finished == false

    /** v2.3.0 clone packages a queued / running build or install is working on (never auto-removed mid-way). */
    fun busyPackages(): Set<String> {
        val b = _batch.value ?: return emptySet()
        return b.items.filter { !it.finished }.mapTo(HashSet()) { it.params.clonePackage }
    }

    /** An unfinished queue saved before the process died (resume card). */
    private val _resumable = MutableStateFlow<Int>(0)
    val resumable: StateFlow<Int> = _resumable.asStateFlow()

    /** Base icon bitmaps of batch clones (rendered per clone at build time). */
    fun saveBatchBase(bmp: Bitmap): File? = runCatching {
        File(File(queueDir, "base").apply { mkdirs() }, "base-${System.nanoTime()}.png").also { it.writeBytes(IconRenderer.toPng(bmp)) }
    }.getOrNull()

    private val queueDir get() = File(graph.context.filesDir, "queue").apply { mkdirs() }
    private val queueFile get() = File(queueDir, "queue.json")

    init {
        graph.scope.launch(Dispatchers.IO) { _resumable.value = runCatching { QueueStore.load(queueFile)?.second?.size ?: 0 }.getOrDefault(0) }
    }

    fun start(params: CloneParams) = startBatch(listOf(params), if (params.isUpdate) BatchKind.UPDATE else BatchKind.CREATE)

    fun startBatch(list0: List<CloneParams>, kind: BatchKind) {
        if (list0.isEmpty()) return
        // v2.3.5 clones run (and are listed) from number 1 upward; clones of different apps stay grouped per app
        val apps = list0.map { it.sourcePackage }.distinct()
        val list = list0.sortedWith(compareBy<CloneParams>({ apps.indexOf(it.sourcePackage) }, { it.index }))
        running?.cancel()
        dropKept() // v2.2.1 a new queue replaces the result screen that offered Install / Save
        _resumable.value = 0
        val items = list.map { CloneJobState(it, phase = JobPhase.QUEUED) }
        _batch.value = BatchState(kind, items, 0)
        _job.value = items.first()
        runCatching {
            ContextCompat.startForegroundService(graph.context, Intent(graph.context, CloneService::class.java))
        }
        buildAllFirst = list.size > 1
        pendingInstalls.clear()
        running = graph.scope.launch {
            try {
                withContext(Dispatchers.IO) { persist(kind, list) }
                for (i in list.indices) {
                    _batch.update { it?.copy(current = i) }
                    val now = System.currentTimeMillis()
                    val bytes = withContext(Dispatchers.IO) { list[i].sourceApks.sumOf { runCatching { it.length() }.getOrDefault(0L) } }
                    setItem(i) { it.copy(phase = JobPhase.BUILDING, startedAt = now, progressAt = now, bytesTotal = bytes) }
                    try {
                        run(i, list[i])
                    } catch (c: CancellationException) {
                        throw c
                    } catch (oom: OutOfMemoryError) {
                        // v2.2.0: was unreachable behind `catch (t: Throwable)`; now its own, actionable message
                        DiagnosticsLog.event(graph.context, "build", "${list[i].clonePackage}: out of memory", oom)
                        setItem(i) { it.copy(phase = JobPhase.FAILED, errorCode = "engine_memory", errorDetail = "out of memory") }
                    } catch (t: Throwable) {
                        val code = when {
                            com.milad.micloner.engine.CloneErrors.isNoSpace(t) -> "engine_storage"
                            com.milad.micloner.engine.CloneErrors.isOutOfMemory(t) -> "engine_memory"
                            else -> "engine_io"
                        }
                        setItem(i) { it.copy(phase = JobPhase.FAILED, errorCode = code, errorDetail = t.message) }
                    }
                    // Remaining work survives a process death (resume card on next start). v2.3.5: while building everything
                    // first, nothing is installed yet, so the whole list stays resumable until its install phase.
                    if (!buildAllFirst) withContext(Dispatchers.IO) { persist(kind, list.subList(i + 1, list.size)) }
                }
                // v2.3.5 phase 2: every clone is built; now the install dialogs, one after another, in queue order.
                if (buildAllFirst) {
                    buildAllFirst = false
                    val toInstall = synchronized(pendingInstalls) { pendingInstalls.sortedBy { it.first }.also { pendingInstalls.clear() } }
                    for ((n, entry) in toInstall.withIndex()) {
                        val (idx, built) = entry
                        _batch.update { it?.copy(current = idx) }
                        try {
                            installBuilt(idx, built, installOnly = true)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (t: Throwable) {
                            DiagnosticsLog.event(graph.context, "install", "${built.params.clonePackage}: install error", t)
                            setItem(idx) { it.copy(phase = JobPhase.FAILED, errorCode = "install_failure", errorDetail = t.message) }
                        }
                        withContext(Dispatchers.IO) { persist(kind, toInstall.drop(n + 1).map { it.second.params }) }
                    }
                }
                _batch.update { it?.copy(finished = true) }
                withContext(Dispatchers.IO) { clearQueue() }
                graph.updates.refreshAsync()
            } finally {
                if (running === coroutineContext[Job]) {
                    buildAllFirst = false
                    pendingInstalls.clear()
                }
            }
        }
    }


    fun cancel() {
        running?.cancel(); running = null
        buildAllFirst = false; pendingInstalls.clear()
        PendingConfirm.clear()
        dropKept()
        _batch.value = null; _job.value = null
        graph.scope.launch(Dispatchers.IO) { clearQueue() }
    }

    /** Continues a queue interrupted by a process death. */
    fun resume(): Boolean {
        val (kind, list) = runCatching { QueueStore.load(queueFile) }.getOrNull() ?: return false
        val fresh = list.mapNotNull { p ->
            if (p.fromFile) p.takeIf { f -> f.sourceApks.all { it.canRead() } }
            else graph.apps.get(p.sourcePackage)?.let { app -> p.copy(sourceApks = app.apkFiles, sourceVersionCode = app.versionCode, sourceVersionName = app.versionName) }
        }
        if (fresh.isEmpty()) { discardResume(); return false }
        startBatch(fresh, kind)
        return true
    }

    fun discardResume() {
        _resumable.value = 0
        graph.scope.launch(Dispatchers.IO) { clearQueue() }
    }

    private fun persist(kind: BatchKind, rest: List<CloneParams>) {
        runCatching {
            if (rest.isEmpty()) { clearQueue(); return }
            QueueStore.save(queueFile, queueDir, kind, rest)
        }
    }

    private fun clearQueue() {
        runCatching { queueDir.listFiles()?.forEach { if (it.name != "base") it.deleteRecursively() } }
        runCatching { File(queueDir, "base").listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 7L * 24 * 3600 * 1000) it.delete() } }
    }

    fun clear() {
        if (_batch.value?.finished != false) { _batch.value = null; _job.value = null; dropKept() }
    }

    // ---- v2.2.1 built clones whose install the user cancelled ------------------------------------------------------

    /** Everything needed to install an already-built clone again (no rebuild). */
    private class Built(
        val params: CloneParams,
        val apks: List<File>,
        val timings: Map<String, Long>,
        val cachedAnalysis: Boolean,
        val icon: Bitmap?,
        val hasStub: Boolean,
        val previousOptions: CloneOptions?,
    )

    /** clonePackage → its kept build (moved out of the work dir so launch cleanup leaves it alone). */
    private val kept = java.util.concurrent.ConcurrentHashMap<String, Built>()

    private val keptRoot get() = File(graph.context.cacheDir, StorageCleanup.KEPT)

    /** Moves the built APKs into cache/kept/<pkg>-<n> (a rename on the same partition, no copy). */
    private fun keepFiles(pkg: String, apks: List<File>): List<File> {
        val dir = File(keptRoot, pkg + "-" + System.nanoTime()).apply { mkdirs() }
        val moved = apks.map { f -> File(dir, f.name).also { t -> if (!f.renameTo(t)) { f.copyTo(t, overwrite = true); f.delete() } } }
        apks.firstOrNull()?.parentFile?.let { runCatching { it.deleteRecursively() } }
        return moved
    }

    private fun protectKept() {
        StorageCleanup.inUse = kept.values.mapNotNull { it.apks.firstOrNull()?.parentFile?.absolutePath }.toSet()
    }

    private fun dropKept() {
        val all = kept.values.toList(); kept.clear(); protectKept()
        if (all.isNotEmpty()) graph.scope.launch(Dispatchers.IO) {
            all.forEach { b -> runCatching { b.apks.firstOrNull()?.parentFile?.deleteRecursively() } }
        }
    }

    /** The kept APKs of a built-but-not-installed clone (Save), or null. */
    fun keptApks(clonePackage: String): List<File>? = kept[clonePackage]?.apks?.takeIf { l -> l.all { it.isFile } }

    /** "Install": opens the system install dialog again for a clone that was built but not installed. */
    fun installAgain(index: Int) {
        val b = _batch.value ?: return
        if (!b.finished) return
        val item = b.items.getOrNull(index)?.takeIf { it.phase == JobPhase.NOT_INSTALLED } ?: return
        val built = kept[item.params.clonePackage] ?: return
        running?.cancel()
        _batch.update { it?.copy(current = index, finished = false) }
        running = graph.scope.launch {
            try { installBuilt(index, built, installOnly = true) }
            finally { _batch.update { it?.copy(finished = true) } }
        }
    }

    /** Installs every built clone that was left in NOT_INSTALLED, one after another. */
    fun installAllRemaining() {
        val b = _batch.value ?: return
        if (!b.finished) return
        val targets = b.items.mapIndexedNotNull { idx, item ->
            if (item.phase != JobPhase.NOT_INSTALLED) null
            else kept[item.params.clonePackage]?.let { idx to it }
        }
        if (targets.isEmpty()) return
        running?.cancel()
        _batch.update { it?.copy(current = targets.first().first, finished = false) }
        running = graph.scope.launch {
            try {
                for ((idx, built) in targets) {
                    _batch.update { it?.copy(current = idx) }
                    try {
                        installBuilt(idx, built, installOnly = true)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        DiagnosticsLog.event(graph.context, "install", "${built.params.clonePackage}: install error", t)
                        setItem(idx) { it.copy(phase = JobPhase.FAILED, errorCode = "install_failure", errorDetail = t.message) }
                    }
                }
            } finally {
                _batch.update { it?.copy(finished = true) }
            }
        }
    }

    /** "Save": writes the built clone (.apk, or .apks for a split set) to [uri] picked with the system file picker. */
    suspend fun saveBuilt(clonePackage: String, uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        val apks = keptApks(clonePackage) ?: return@withContext false
        runCatching {
            graph.context.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                com.milad.micloner.engine.BuiltCloneExport.write(apks, out.buffered(1 shl 16))
            }
            DiagnosticsLog.event(graph.context, "save", "$clonePackage: built clone saved (${apks.size} APK(s), ${apks.sumOf { it.length() } / 1024} KB)")
        }.onFailure {
            DiagnosticsLog.event(graph.context, "save", "$clonePackage: save failed: ${it.message}", it)
            runCatching { android.provider.DocumentsContract.deleteDocument(graph.context.contentResolver, uri) }
        }.isSuccess
    }

    /** Retry only the failed items of the last batch. */
    fun retryFailed() {
        val b = _batch.value ?: return
        startBatch(b.items.filter { it.phase == JobPhase.FAILED }.map { it.params }, b.kind)
    }

    private fun setItem(i: Int, f: (CloneJobState) -> CloneJobState) {
        _batch.update { b ->
            if (b == null || i !in b.items.indices) b
            else b.copy(items = b.items.toMutableList().also { it[i] = f(it[i]) })
        }
        _batch.value?.items?.getOrNull(i)?.let { _job.value = it }
    }

    private fun fail(i: Int, code: String, detail: String?, needBytes: Long = 0L, freeBytes: Long = 0L) {
        _batch.value?.items?.getOrNull(i)?.params?.clonePackage?.let { FollowUpPending.failed(graph.context, it) }
        setItem(i) { it.copy(phase = JobPhase.FAILED, errorCode = code, errorDetail = detail, needBytes = needBytes, freeBytes = freeBytes) }
    }

    /** v2.2.0 free bytes where clones are built (the app's cache partition); 0 when unknown. */
    private fun freeBytes(): Long = runCatching { android.os.StatFs(graph.workDir.path).availableBytes }.getOrDefault(0L)

    /** v2.2.0 the label of the clone being built right now (busy guard in the editor), or null when idle. */
    fun runningLabel(): String? = _batch.value?.takeIf { !it.finished }?.let { b -> b.items.getOrNull(b.current)?.params?.label }

    private suspend fun run(i: Int, p0: CloneParams) {
        var p = p0
        val ctx = graph.context
        val pm = ctx.packageManager
        // ---- signing key (v1.3.2 fixed keys): own = derived from the FINAL package name, shared = fixed; an installed
        // clone is always rebuilt with the key that signed it (old 1.0–1.3.1 key while we still hold it)
        val installedFp = withContext(Dispatchers.IO) { if (isInstalledNow(p.clonePackage)) graph.recovery.installedCertSha(p.clonePackage) else null }
        val resolved = withContext(Dispatchers.IO) { runCatching { graph.cloneKeys.resolve(p.clonePackage, p.ownKey, installedFp) } }
            .onFailure { DiagnosticsLog.event(ctx, "key", "${p.clonePackage}: ${it.message}", it) }.getOrNull()
        if (resolved == null) {
            withContext(Dispatchers.IO) { graph.clones.update(p.clonePackage) { it.copy(keyMissing = true) } }
            fail(i, "key_missing", "the installed clone is signed with an old key Mi Cloner no longer has — rebuild it once"); return
        }
        val key = resolved.key
        val keyId = resolved.keyId
        // own fixed key + not installed yet: the engine may still pick another compatible package name → key follows it
        val ownFixed = keyId == com.milad.micloner.engine.FixedKeys.OWN_ID && installedFp == null
        p = p.copy(keyId = keyId)
        val existing0 = withContext(Dispatchers.IO) { graph.clones.snapshot().firstOrNull { it.clonePackage == p.clonePackage } }
        p = p.copy(
            cloneId = p.cloneId ?: existing0?.cloneId ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16),
            keySha256 = com.milad.micloner.engine.CloneMarker.normFp(key.sha256), keyKind = resolved.kind,
        )

        // ---- device profile: fixed (refreshed to this phone's Android release) or generated unique now
        val identity = try {
            withContext(Dispatchers.IO) {
                p.identityJson?.let(com.milad.micloner.engine.DeviceIdentity::fromJson)
                    ?.let { com.milad.micloner.core.identity.IdentityRegistry.refresh(ctx, it) }
                    ?: p.profileBrand?.let { b ->
                        com.milad.micloner.core.identity.IdentityRegistry.generate(graph, b, p.profileModel, exceptPackage = if (p.isUpdate) p.clonePackage else null)
                    }
            }
        } catch (t: Throwable) { DiagnosticsLog.event(ctx, "identity", "${p.clonePackage}: ${t.message}", t); fail(i, "identity", t.message); return }
        p = p.copy(identityJson = identity?.toJson(), profileBrand = null, profileModel = null)

        val iconBitmap = withContext(Dispatchers.Default) { resolveIcon(p) }
        // v1.3.1 S9: adaptive + monochrome layers when the clone uses the launcher's shape and the original icon is adaptive
        val layers = if (iconBitmap == null) null else withContext(Dispatchers.Default) {
            runCatching {
                IconStyle.fromJson(p.styleJson)?.takeIf { it.wantsAdaptive }?.let { st -> IconRenderer.adaptiveLayers(sourceIconDrawable(p), st) }
            }.onFailure { DiagnosticsLog.event(ctx, "icon", "adaptive layers: ${it.message}", it) }.getOrNull()
        }
        val icon = iconBitmap?.let { IconRenderer.densityPngs(it, layers) }
        val opts = p.options

        // v2.2.0 free-space check up front (build + the installer's own copy), so a full phone gets a clear message
        // with the numbers instead of a half-written APK or an install error minutes later.
        val preSizes = p.sourceApks.map { runCatching { it.length() }.getOrDefault(0L) }
        val preNeed = com.milad.micloner.engine.Preflight.buildAndInstallBytes(preSizes)
        val preFree = withContext(Dispatchers.IO) { freeBytes() }
        if (preFree in 1 until preNeed) {
            DiagnosticsLog.event(ctx, "storage", "${p.clonePackage}: needs ~${preNeed / 1048576} MB, ${preFree / 1048576} MB free")
            fail(i, "engine_storage", "needs about ${preNeed / 1048576} MB, ${preFree / 1048576} MB free", preNeed, preFree); return
        }
        // v1.9.2: a split app (base + split_config.*) that is being de-licensed is merged into ONE APK first (AntiSplit),
        // exactly like the by-hand flow. A renamed split clone fails Play Core's missing-splits guard / PairIP's split
        // integrity check and dies a few seconds after launch; a single merged APK has no splits to mismatch. Only on the
        // de-license path and only when there is more than one APK, so ordinary split clones are untouched; on any merge
        // failure we keep the split set and carry on.
        var mergeDir: File? = null
        if (opts.removePairipLicense && p.sourceApks.size > 1) {
            val splitCount = p.sourceApks.size
            runCatching {
                val md = File(graph.workDir, "merge-" + p.clonePackage).apply { deleteRecursively(); mkdirs() }
                mergeDir = md
                val merged = withContext(Dispatchers.IO) {
                    com.milad.micloner.engine.SplitMerger.merge(p.sourceApks, md) { msg -> DiagnosticsLog.event(ctx, "merge", msg) }
                }
                p = p.copy(sourceApks = listOf(merged))
                DiagnosticsLog.event(ctx, "merge", "merged $splitCount APKs -> single APK for ${p.clonePackage}")
            }.onFailure { DiagnosticsLog.event(ctx, "merge", "split merge failed, cloning as split set: ${it.message}", it) }
        }
        val needStub = p.dataHelper || identity != null || opts.needsStub
        val stub = if (needStub) withContext(Dispatchers.IO) { com.milad.micloner.core.data.HostIdentity.dataStubSpec(ctx) } else null

        // ---- package name candidates (new clones with a compatible name)
        val candidates = if (p.compatName && !p.isUpdate) withContext(Dispatchers.IO) {
            val recorded = graph.clones.clones.first().mapTo(HashSet()) { it.clonePackage }
            fun free(n: String) = n !in recorded && !isInstalledNow(n)
            val list = com.milad.micloner.engine.CompatPackageName.candidates(p.sourcePackage).filter(::free)
            (listOf(p.clonePackage).filter { free(it) && it in list } + list).distinct()
        } else emptyList()
        if (candidates.isNotEmpty() && candidates.first() != p.clonePackage) p = p.copy(clonePackage = candidates.first())
        val markerParams = p
        val groupJson = withContext(Dispatchers.IO) { markerParams.groupId?.let { gid -> graph.groups.groups.first().firstOrNull { it.id == gid }?.toJson()?.toString() } }
        val markerIcon = iconBitmap?.let { runCatching { IconRenderer.toPng(it) }.getOrNull() }

        val request = CloneRequest(
            sourceApks = p.sourceApks,
            newPackage = p.clonePackage,
            label = p.label,
            icon = icon,
            removePermissions = p.removedPermissions + opts.permissionRemovals(),
            tweaks = opts.applyTo(p.tweaks, p.sourceVersionCode).copy(hideLauncher = p.lock != null || opts.hideIcon || opts.disguiseActive, disabledComponents = opts.disabledComponents),
            manifestOnly = opts.manifestOnly && !opts.loader,
            loaderMode = opts.loader && stub != null,
            loaderDex = if (opts.loader) com.milad.micloner.core.data.HostIdentity.loaderDex(ctx) else null,
            sharedUserMode = opts.sharedUser,
            stubProps = opts.stubProps(),
            dropAbis = opts.abisToDrop(),
            dataStub = stub,
            stubProvider = p.dataHelper,
            identityJson = identity?.toJson(),
            authorityTaken = { a -> runCatching { pm.resolveContentProvider(a, 0) != null }.getOrDefault(false) },
            packageCandidates = candidates,
            deepRewrite = p.deepRewrite,
            fullDexRewriter = { input, output, map -> DexRewriteService.rewrite(ctx, input, output, map) },
            codePatch = if (!opts.wantsCodePatch) null else com.milad.micloner.core.data.HostIdentity.rtDex(ctx)?.let { rt ->
                val spoofedAid = if (opts.spoofAndroidId) {
                    identity?.androidId?.takeIf { it.isNotBlank() }
                        ?: com.milad.micloner.engine.IdentityGenerator.androidId(
                            java.security.MessageDigest.getInstance("SHA-256")
                                .digest("micloner/aid/${p.cloneId ?: p.clonePackage}".toByteArray(Charsets.UTF_8))
                        )
                } else null
                com.milad.micloner.engine.CodePatchSpec(
                    removeAds = opts.removeAds, allowShots = opts.allowScreenshots && !opts.noScreenshots, rtDex = rt,
                    patcher = { input, output, plan -> DexRewriteService.codePatch(ctx, input, output, plan) },
                    privateClipboard = opts.privateClipboard,
                    spoofAndroidId = opts.spoofAndroidId,
                    hideDevOptions = opts.hideDevOptions,
                    hideVpn = opts.hideVpn,
                    hideMockLocation = opts.hideMockLocation,
                    disableVibration = opts.disableVibration,
                    blockWakeLocks = opts.blockWakeLocks,
                    webViewUserAgent = opts.userAgent.isNotBlank(),
                    fakeLocation = opts.fakeLocation,
                    spoofInstaller = opts.spoofInstaller,
                    hideAccessibility = opts.hideAccessibility,
                    fakeBattery = opts.fakeBattery,
                    fakeOperator = opts.fakeOperator,
                    hideWifiInfo = opts.hideWifiInfo,
                    fakeTime = opts.fakeTime,
                    disableLogcat = opts.disableLogcat,
                    hideProxyProps = opts.hideProxyProps,
                    disableSentry = opts.disableSentry,
                    disableAudioFocus = opts.disableAudioFocus,
                    disableWebJs = opts.disableWebJs,
                    blockPlayStore = opts.blockPlayStore,
                    rtProps = opts.rtProps(spoofedAid),
                )
            },
            bypassSignature = opts.bypassSignatureCheck,
            removePairip = opts.removePairipLicense,
            bypassRoot = opts.bypassRootDetection,
            disablePlayIntegrity = opts.disablePlayIntegrity,
            packageExists = { n -> isInstalledNow(n) },
            patchNativeLibs = p.patchNativeLibs,
            markerId = p.cloneId,
            markerJson = { finalPkg ->
                val now = System.currentTimeMillis()
                val rec = recordOf(markerParams.copy(clonePackage = finalPkg), null, existing0, now)
                com.milad.micloner.engine.CloneManifest(
                    cloneId = markerParams.cloneId!!, clonePackage = finalPkg, sourcePackage = markerParams.sourcePackage,
                    label = markerParams.label, engineVersion = com.milad.micloner.engine.ENGINE_VERSION,
                    createdAt = rec.createdAt, updatedAt = now,
                    keySha256 = if (ownFixed) com.milad.micloner.engine.CloneMarker.normFp(com.milad.micloner.engine.FixedKeys.forPackage(finalPkg).sha256) else markerParams.keySha256,
                    keyId = markerParams.keyId, keyKind = markerParams.keyKind,
                    record = rec.toCloneJson().toString(), group = groupJson,
                    writer = "Mi Cloner " + com.milad.micloner.BuildConfigShim.versionName(ctx),
                ).toJson()
            },
            markerIcon = markerIcon,
            signingKeyFor = if (ownFixed) { n -> com.milad.micloner.engine.FixedKeys.forPackage(n) } else null,
            freeBytes = { freeBytes() },
        )
        if (p.sourceApks.any { !it.canRead() }) { fail(i, "source", p.sourceApks.joinToString { it.path }); return }

        var outputs: List<File>? = null
        var timings: Map<String, Long> = emptyMap()
        var cachedAnalysis = false
        val started = System.currentTimeMillis()
        try {
        CloneEngine(key).clone(request, graph.workDir).collect { ev ->
            when (ev) {
                is CloneEvent.Progress -> setItem(i) {
                    it.copy(
                        progress = ev.fraction * 0.8f, step = ev.step, stage = ev.stage ?: it.stage, until = ev.until * 0.8f,
                        apk = ev.apk, apkCount = ev.apkCount, progressAt = System.currentTimeMillis(),
                        bytesTotal = if (ev.bytesTotal > 0) ev.bytesTotal else it.bytesTotal,
                    )
                }
                is CloneEvent.Finished -> {
                    outputs = ev.result.apks
                    ev.result.report.identityProfile = identity?.let { "${it.brandKey} ${it.marketingName} (${it.build["MODEL"]})" }
                    if (ev.result.newPackage != p.clonePackage) {
                        p = p.copy(clonePackage = ev.result.newPackage)
                        if (ownFixed) p = p.copy(keySha256 = com.milad.micloner.engine.CloneMarker.normFp(com.milad.micloner.engine.FixedKeys.forPackage(ev.result.newPackage).sha256))
                    }
                    p = p.copy(packageModeOut = ev.result.report.packageMode)
                    if (request.codePatch == null && opts.removeAds) {
                        // the runtime dex was not available: nothing was patched, so the switch is not recorded as on
                        setItem(i) { it.copy(code = CodePatchResult(true, false, emptyList(), 0, ev.result.report.adComponentsDisabled, 0, "skipped: runtime missing")) }
                        p = p.copy(options = p.options.copy(removeAds = false))
                    }
                    if (request.codePatch != null) {
                        val rep = ev.result.report
                        val res = CodePatchResult(opts.removeAds, opts.allowScreenshots && !opts.noScreenshots,
                            rep.adNetworksFound.keys.map { com.milad.micloner.engine.AdRules.BY_ID[it]?.name ?: it },
                            rep.adPatched.values.sum(), rep.adComponentsDisabled, rep.shotSites, rep.codePatch, rep.adWaitSites)
                        setItem(i) { it.copy(code = res) }
                        // a code patch that did not get through is not recorded as on (the switch shows what really applies)
                        if (!res.ok) p = p.copy(options = p.options.copy(removeAds = false))
                    }
                    timings = LinkedHashMap(ev.result.report.timings); cachedAnalysis = ev.result.report.analysisCached
                    val extra = "signing: " + resolved.kind + (keyId?.let { " ($it)" } ?: "") + "\n"
                        .plus(if (request.codePatch == null && opts.wantsCodePatch) "code patches: NOT applied (runtime missing)\n" else "")
                    DiagnosticsLog.build(ctx, p.clonePackage, p.sourcePackage, ev.result.report.log, null, System.currentTimeMillis() - started, ev.result.report.summary() + extra)
                }
                is CloneEvent.Failed -> {
                    DiagnosticsLog.build(ctx, p.clonePackage, p.sourcePackage, emptyList(), ev.error, System.currentTimeMillis() - started)
                    fail(i, "engine_" + ev.error.kind.name.lowercase(), ev.error.message, ev.error.needBytes, ev.error.freeBytes)
                }
            }
        }
        } finally {
            // v1.9.4: the AntiSplit merge dir (a full copy of every split + the merged APK) is no longer needed once the
            // engine has read it — delete it so a few de-licensed split clones don't grow the cache to gigabytes.
            // v2.2.0: in a finally, so a cancelled build removes it too.
            mergeDir?.let { md -> withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { md.deleteRecursively() } } }
        }
        val apks = outputs ?: return
        val pFinal = p
        val previousOptions = withContext(Dispatchers.IO) { graph.clones.clones.first().firstOrNull { it.clonePackage == pFinal.clonePackage }?.optionsJson?.let(CloneOptions::fromJson) }
        // v1.3.2 S14: keep the currently installed version for rollback (one copy per clone)
        if (pFinal.isUpdate && isInstalledNow(pFinal.clonePackage) && graph.settings.settings.first().keepRollback) {
            withContext(Dispatchers.IO) { runCatching { Rollback.save(graph, pFinal.clonePackage) }.onFailure { DiagnosticsLog.event(ctx, "rollback", "copy failed: ${it.message}", it) } }
        }
        val built = Built(pFinal, apks, timings, cachedAnalysis, iconBitmap, stub != null, previousOptions)
        if (buildAllFirst) {
            // v2.3.5: keep it (out of the work dir, safe from cleanup) and move on to building the next clone; it waits
            // in the queue at "built" until the install phase shows its system dialog.
            val moved = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { keepFiles(pFinal.clonePackage, apks) }.getOrNull() }
            if (moved != null) {
                val k = Built(pFinal, moved, timings, cachedAnalysis, iconBitmap, stub != null, previousOptions)
                kept[pFinal.clonePackage] = k
                protectKept()
                pendingInstalls.add(i to k)
                setItem(i) {
                    it.copy(
                        params = pFinal,
                        phase = JobPhase.BUILT,
                        progress = 0.8f,
                        stage = null,
                        progressAt = System.currentTimeMillis(),
                        buildComplete = true,
                    )
                }
                return
            }
        }
        installBuilt(i, built)
    }

    /**
     * Installs a built clone and records it. v2.2.1: when the user cancels the system install dialog the clone is not
     * failed: it becomes [JobPhase.NOT_INSTALLED] and its APKs are kept (Install again / Save); anything else that ends
     * the install deletes them as before.
     */
    /** @param installOnly v2.3.5 the clone was built earlier (batch install phase): its bar shows the install alone, 0 to 100%. */
    private suspend fun installBuilt(i: Int, b: Built, installOnly: Boolean = false) {
        val ctx = graph.context
        val pFinal = b.params
        val opts = pFinal.options
        val base = if (installOnly) 0f else 0.8f
        val span = if (installOnly) 0.95f else 0.15f
        setItem(i) {
            it.copy(
                params = pFinal,
                phase = JobPhase.INSTALLING,
                progress = base,
                stage = null,
                until = base + span,
                progressAt = System.currentTimeMillis(),
                errorCode = null,
                errorDetail = null,
                buildComplete = installOnly || it.buildComplete,
            )
        }
        val installStarted = System.currentTimeMillis()
        var keep = false
        suspend fun onInstalled() {
            // v1.5.0 #80 build timings (engine steps + install) for Diagnostics
            BuildTimings.add(ctx, pFinal.clonePackage, pFinal.label, b.timings + ("install" to System.currentTimeMillis() - installStarted), b.cachedAnalysis)
            saveRecord(pFinal.copy(icon = b.icon, dataHelper = pFinal.dataHelper && b.hasStub))
            // v2.3.0 seen installed on this phone: an uninstall from outside Mi Cloner now removes it from the list
            CloneAutoRemove.markInstalled(ctx, pFinal.clonePackage)
            FollowUpPending.applied(ctx, pFinal.clonePackage)
            setItem(i) { it.copy(phase = JobPhase.DONE, progress = 1f, step = CloneStep.DONE, errorCode = null, errorDetail = null) }
            val prevOpts = b.previousOptions
            if (pFinal.lock != null || opts.hideIcon || opts.pinShortcut) LockShortcuts.publish(ctx, pFinal.clonePackage, pFinal.label, b.icon)
            else LockShortcuts.remove(ctx, pFinal.clonePackage)
            // v1.3 post-install options through Shizuku (never fails the clone)
            if (opts.needsShizuku || prevOpts?.needsShizuku == true) graph.scope.launch(Dispatchers.IO) {
                PostInstall.apply(graph, pFinal.clonePackage, pFinal.sourcePackage, opts, prevOpts)
            }
        }
        try {
            installFlow(b.apks, pFinal.clonePackage).collect { st ->
                when (st) {
                    is InstallState.Writing -> setItem(i) { it.copy(progress = base + st.fraction * span, progressAt = System.currentTimeMillis()) }
                    InstallState.WaitingForUser -> setItem(i) { it.copy(phase = JobPhase.WAITING_USER, progress = 0.95f) }
                    is InstallState.Success -> onInstalled()
                    is InstallState.Failure -> {
                        val raw = st.message.split('|', limit = 2).getOrNull(1)
                        // v2.3.5: never trust the status alone. Check the phone: a clone that is installed is a success
                        // whatever the dialog reported; a Cancel (or a vague ROM failure) keeps the built clone.
                        val installedNow = withContext(Dispatchers.IO) { installedSince(pFinal.clonePackage, installStarted) }
                        when (com.milad.micloner.engine.InstallOutcome.verdict(st.status, st.message, installedNow)) {
                            com.milad.micloner.engine.InstallOutcome.Verdict.INSTALLED -> {
                                DiagnosticsLog.event(ctx, "install", "${pFinal.clonePackage}: installer reported ${st.message} but the clone IS installed; treated as success")
                                onInstalled()
                            }
                            com.milad.micloner.engine.InstallOutcome.Verdict.NOT_INSTALLED -> {
                                // v2.2.1: the user said no to the install dialog: built fine, nothing failed
                                keep = true
                                DiagnosticsLog.event(ctx, "install", "${pFinal.clonePackage}: not installed (cancelled on the system dialog: ${st.message}); built clone kept for Install / Save")
                                setItem(i) { it.copy(phase = JobPhase.NOT_INSTALLED, progress = 1f, errorCode = "install_aborted", errorDetail = raw) }
                            }
                            com.milad.micloner.engine.InstallOutcome.Verdict.FAILED -> {
                                DiagnosticsLog.event(ctx, "install", "${pFinal.clonePackage}: install failed: ${st.message}")
                                fail(i, com.milad.micloner.engine.InstallOutcome.errorCode(st.message), raw)
                            }
                        }
                    }
                }
            }
        } finally {
            PendingConfirm.clear()
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                if (keep) {
                    val already = kept[pFinal.clonePackage]?.takeIf { k -> k.apks == b.apks }
                    if (already == null) {
                        val moved = runCatching { keepFiles(pFinal.clonePackage, b.apks) }.getOrNull()
                        if (moved != null) kept[pFinal.clonePackage] = Built(pFinal, moved, b.timings, b.cachedAnalysis, b.icon, b.hasStub, b.previousOptions)
                    }
                    protectKept()
                } else {
                    // v2.2.0 NonCancellable: a cancelled / failed / finished install still removes the built APKs
                    kept.remove(pFinal.clonePackage)
                    protectKept()
                    runCatching { b.apks.firstOrNull()?.parentFile?.deleteRecursively() }
                }
            }
        }
    }

    /** v2.3.5 the package is on the phone and was (re)installed since [since] (ms), i.e. by this install. */
    private fun installedSince(pkg: String, since: Long): Boolean = runCatching {
        graph.context.packageManager.getPackageInfo(pkg, 0).lastUpdateTime >= since - 5_000
    }.getOrDefault(false)

    private fun isInstalledNow(pkg: String): Boolean =
        runCatching { graph.context.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    private fun sourceIconDrawable(p: CloneParams): android.graphics.drawable.Drawable? = runCatching {
        val pm = graph.context.packageManager
        if (!p.fromFile) pm.getApplicationIcon(p.sourcePackage)
        else ArchiveIcons.load(graph.context, p.sourceApks).icon // v2.0.0 #5: splits too (bundles)
    }.getOrNull()

    private fun resolveIcon(p: CloneParams): Bitmap? {
        p.icon?.let { return it }
        p.iconFile?.takeIf { it.isFile }?.let { f -> runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull()?.let { return it } }
        val base = p.iconBase?.takeIf { it.isFile }?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() } ?: return null
        val style = IconStyle.fromJson(p.styleJson) ?: return null
        return IconRenderer.render(base, style)
    }

    /**
     * Install route: Shizuku (when enabled and permitted) per the chosen mode, otherwise the normal session
     * (silent for updates of clones Mi Cloner installed, one tap for new ones).
     * "auto" = shell session first; if the ROM restricts shell installs (HyperOS without "Install via USB")
     * remember that and use Mi Cloner's own session approved through Shizuku.
     */
    private suspend fun installFlow(apks: List<File>, pkg: String): kotlinx.coroutines.flow.Flow<InstallState> {
        val s = graph.settings.settings.first()
        graph.installer.requestUpdateOwnership = s.updateOwnership
        val shizukuOk = s.useShizuku && com.milad.micloner.installer.ShizukuBridge.isReady
        // v1.5.0 #89: root channel when Shizuku is not connected (pm install-create/write/commit through su)
        if (!shizukuOk && s.useShizuku && com.milad.micloner.installer.Privileged.rootReady) {
            return kotlinx.coroutines.flow.flow {
                var failed = false
                com.milad.micloner.installer.RootInstaller(graph.context).install(apks, pkg).collect { st ->
                    if (st is InstallState.Failure && st.message.startsWith("root|")) failed = true else emit(st)
                }
                if (failed) graph.installer.install(apks, pkg).collect { emit(it) }
            }
        }
        if (!shizukuOk) return graph.installer.install(apks, pkg)
        val approver: suspend (Int) -> Boolean = { id -> graph.shizukuInstaller.approve(id) }
        val prefs = graph.context.getSharedPreferences("shizuku", android.content.Context.MODE_PRIVATE)
        val mode = s.shizukuMode
        return when {
            mode == "approve" || (mode == "auto" && prefs.getBoolean("shell_restricted", false)) -> graph.installer.install(apks, pkg, approver)
            mode == "shell" -> graph.shizukuInstaller.installShell(apks, pkg)
            else -> kotlinx.coroutines.flow.flow {
                var retry = false
                graph.shizukuInstaller.installShell(apks, pkg).collect { st ->
                    if (st is InstallState.Failure && (st.message.contains("USER_RESTRICTED") || st.message.startsWith("shizuku|"))) {
                        if (st.message.contains("USER_RESTRICTED")) prefs.edit().putBoolean("shell_restricted", true).apply()
                        retry = true
                    } else emit(st)
                }
                if (retry) graph.installer.install(apks, pkg, approver).collect { emit(it) }
            }
        }
    }

    private suspend fun saveRecord(p: CloneParams) = withContext(Dispatchers.IO) {
        val iconFile = p.icon?.let { bmp ->
            File(graph.iconsDir, "${p.clonePackage}.png").also { f -> f.writeBytes(IconRenderer.toPng(bmp)) }
        }
        val now = System.currentTimeMillis()
        val existing = graph.clones.clones.first().firstOrNull { it.clonePackage == p.clonePackage }
        graph.clones.upsert(recordOf(p, iconFile?.absolutePath, existing, now))
        ActivityLog.add(graph.context, if (existing == null) "created" else "rebuilt", p.clonePackage, p.label)
    }

    /** The record for [p] (also written into the clone as clone.json, without the device-local icon path). */
    private fun recordOf(p: CloneParams, iconPath: String?, existing: CloneRecord?, now: Long) = CloneRecord(
        clonePackage = p.clonePackage,
        sourcePackage = p.sourcePackage,
        sourceLabel = p.sourceLabel,
        label = p.label,
        index = p.index,
        sourceVersionCode = p.sourceVersionCode,
        sourceVersionName = p.sourceVersionName,
        createdAt = existing?.createdAt ?: now,
        updatedAt = now,
        iconFile = iconPath ?: existing?.iconFile,
        removedPermissions = p.removedPermissions.toList(),
        disableBackup = p.tweaks.disableBackup,
        excludeFromRecents = p.tweaks.excludeFromRecents,
        forceOrientation = p.tweaks.forceOrientation,
        resizeable = p.tweaks.resizeable,
        fromFile = p.fromFile,
        groupId = p.groupId,
        lock = p.lock,
        styleJson = p.styleJson ?: existing?.styleJson,
        note = existing?.note,
        stripDebuggable = p.tweaks.stripDebuggable,
        dataHelper = p.dataHelper,
        engineVersion = com.milad.micloner.engine.ENGINE_VERSION,
        deepRewrite = p.deepRewrite,
        linkMode = p.tweaks.linkMode,
        keyId = p.keyId,
        identityJson = p.identityJson,
        patchNativeLibs = p.patchNativeLibs,
        packageMode = p.packageModeOut ?: existing?.packageMode,
        optionsJson = p.options.toJson(),
        cloneId = p.cloneId ?: existing?.cloneId,
        keySha256 = p.keySha256 ?: existing?.keySha256,
        keyKind = p.keyKind ?: existing?.keyKind,
        skipVersionCode = existing?.skipVersionCode,
        pinnedVersion = existing?.pinnedVersion ?: false,
        tags = existing?.tags?.takeIf { it.isNotEmpty() } ?: p.tags,
        hidden = existing?.hidden ?: false,
    )

    /** Params to rebuild a clone from its record against the currently installed original (keeps data: same key). */
    fun paramsFor(record: CloneRecord): CloneParams? {
        val app = graph.apps.get(record.sourcePackage) ?: return null
        val icon = record.iconFile?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
        return CloneParams(
            sourcePackage = app.packageName,
            sourceLabel = app.label,
            sourceApks = app.apkFiles,
            sourceVersionCode = app.versionCode,
            sourceVersionName = app.versionName,
            clonePackage = record.clonePackage,
            index = record.index,
            label = record.label,
            icon = icon,
            removedPermissions = record.removedPermissions.toSet(),
            tweaks = ManifestTweaks(
                disableBackup = record.disableBackup,
                stripDebuggable = record.stripDebuggable,
                excludeFromRecents = record.excludeFromRecents,
                forceOrientation = record.forceOrientation,
                resizeable = record.resizeable,
                linkMode = record.linkMode,
            ),
            isUpdate = true,
            groupId = record.groupId,
            lock = record.lock,
            styleJson = record.styleJson,
            dataHelper = record.dataHelper,
            deepRewrite = record.deepRewrite,
            ownKey = record.keyId != null,
            keyId = record.keyId,
            // the installed clone's own copy wins when the record lost it (Mi Cloner reinstall / old backup)
            identityJson = record.identityJson ?: com.milad.micloner.core.identity.IdentityRegistry.readFromApk(graph.context, record.clonePackage)?.toJson(),
            patchNativeLibs = record.patchNativeLibs,
            options = CloneOptions.fromJson(record.optionsJson) ?: CloneOptions.LEGACY,
            cloneId = record.cloneId,
            tags = record.tags,
        )
    }

    /**
     * v1.3.2 key missing: the installed clone is signed with a key we no longer have, so Android refuses updates.
     * Uninstall it (its data goes — the guided path exports first), then build it again with a NEW key, same package.
     */
    suspend fun rekey(record: CloneRecord): Boolean {
        val p = paramsFor(record) ?: return false
        // v2.3.0 Mi Cloner uninstalls it on purpose to rebuild: the record must survive that uninstall
        CloneAutoRemove.forgetInstalled(graph.context, record.clonePackage)
        if (isInstalledNow(record.clonePackage) && !graph.uninstallClone(record.clonePackage)) { CloneAutoRemove.markInstalled(graph.context, record.clonePackage); return false }
        var waited = 0
        while (isInstalledNow(record.clonePackage) && waited < 30_000) { kotlinx.coroutines.delay(300); waited += 300 }
        if (isInstalledNow(record.clonePackage)) return false
        graph.clones.update(record.clonePackage) { it.copy(keyMissing = false, keyId = null, keySha256 = null) }
        ActivityLog.add(graph.context, "rekey", record.clonePackage, record.label)
        start(p.copy(ownKey = true, keyId = null, isUpdate = true))
        return true
    }

    /** v1.3.2 S14: install already-built APKs (rollback) through the normal / Shizuku route. */
    suspend fun installApks(apks: List<File>, pkg: String): String? {
        var err: String? = "cancelled"
        try {
            installFlow(apks, pkg).collect { st ->
                when (st) {
                    is InstallState.Success -> err = null
                    is InstallState.Failure -> err = st.message
                    else -> Unit
                }
            }
        } finally { PendingConfirm.clear() }
        return err
    }

    fun reclone(record: CloneRecord): Boolean {
        val p = paramsFor(record) ?: return false
        start(p); return true
    }

    /** Rebuild several clones in one queue. @return how many were queued. */
    fun recloneAll(records: List<CloneRecord>, kind: BatchKind = BatchKind.UPDATE): Int {
        val list = records.mapNotNull { paramsFor(it) }
        startBatch(list, kind)
        return list.size
    }
}
