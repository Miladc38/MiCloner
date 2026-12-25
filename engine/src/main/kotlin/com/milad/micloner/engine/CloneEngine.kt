package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.TableBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.util.zip.ZipEntry

/** Basic facts read straight from an APK file (used for user-picked .apk files). */
data class ApkInfo(
    val packageName: String,
    val label: String?,
    val versionCode: Int,
    val versionName: String?,
    val minSdk: Int,
    val targetSdk: Int,
    val usesPermissions: List<String>,
    val isSplit: Boolean,
    /** v2.2.0 the split's name (`config.arm64_v8a`, `feature_x`); null for a base APK. */
    val splitName: String? = null,
)

object ApkReader {
    fun read(file: File): ApkInfo {
        val module = SafeApk.load(file)
        try {
            module.setLoadDefaultFramework(false)
            val m = module.androidManifest
                ?: throw CloneException(CloneException.Kind.PARSE, "No AndroidManifest.xml in ${file.name}")
            var label = m.applicationLabelString
            if (label == null) {
                val ref = m.applicationLabelReference
                if (ref != null && module.hasTableBlock()) {
                    label = runCatching {
                        module.tableBlock.getResource(ref)?.get()?.valueAsString
                    }.getOrNull()
                }
            }
            return ApkInfo(
                packageName = m.packageName ?: throw CloneException(CloneException.Kind.PARSE, "Manifest has no package"),
                label = label,
                versionCode = m.versionCode ?: 0,
                versionName = m.versionName,
                minSdk = m.minSdkVersion ?: 1,
                targetSdk = m.targetSdkVersion ?: 1,
                usesPermissions = m.usesPermissions ?: emptyList(),
                isSplit = m.isSplit,
                splitName = runCatching { m.split }.getOrNull(),
            )
        } finally {
            runCatching { module.close() }
        }
    }
}

/**
 * The whole on-device pipeline:
 * load every APK -> patch manifest/resources -> strip old signatures -> store resources.arsc
 * uncompressed -> sign each APK with the same key (apksig v2/v3, 16 KB alignment).
 * Installation is a separate step (installer module) so the engine stays pure JVM.
 */
class CloneEngine(private val key: SigningKey) {

    fun clone(input: CloneRequest, workDir: File): Flow<CloneEvent> = flow {
        // v2.2.0: whatever the build wrote is removed when it fails or is cancelled (a half-written 500 MB game used to
        // stay in the cache until the next cleanup).
        val scratch = ArrayList<File>()
        try {
            cloneInto(input, workDir, scratch)
        } catch (t: Throwable) {
            for (f in scratch) runCatching { f.deleteRecursively() }
            throw t
        }
    }.catch { t ->
        if (t is kotlinx.coroutines.CancellationException) throw t
        emit(CloneEvent.Failed(CloneErrors.classify(t)))
    }.flowOn(Dispatchers.IO)

    private suspend fun FlowCollector<CloneEvent>.cloneInto(input: CloneRequest, workDir: File, scratch: MutableList<File>) {
        // v1.4.0 manifest-only mode: everything beyond the manifest (and the arsc package field) is switched off here.
        val request0 = if (!input.manifestOnly) input else input.copy(
            dataStub = null, deepRewrite = false, patchDexAuthorities = false, identityJson = null, patchNativeLibs = false,
            stubProps = emptyMap(), stubProvider = false, loaderMode = false,
        )
        // v1.7.0 loader mode: nothing inside the app's code or resources is rewritten (the runtime redirects instead).
        val request = if (!request0.loaderMode) request0 else request0.copy(deepRewrite = false, patchDexAuthorities = false, patchNativeLibs = false)
        if (request.loaderMode && (request.dataStub == null || request.loaderDex == null)) {
            throw CloneException(CloneException.Kind.BAD_INPUT, "Loader mode needs Mi Cloner's helper (Android 9 or newer)")
        }
        val untouched = request.manifestOnly || request.loaderMode
        if (request.sourceApks.isEmpty()) throw CloneException(CloneException.Kind.BAD_INPUT, "No APK to clone")
        if (!PackageNames.isValid(request.newPackage)) {
            throw CloneException(CloneException.Kind.BAD_INPUT, "Invalid package name: ${request.newPackage}")
        }
        // v2.2.0 sizes drive the progress split and the free-space check
        val sizes0 = request.sourceApks.map { it.length() }
        val bytesTotal = sizes0.sum()
        emit(CloneEvent.Progress(CloneStep.PREPARE, 0.02f, stage = CloneStage.ANALYSE, until = ProgressPlan.PLAN_END, apkCount = sizes0.size, bytesTotal = bytesTotal))
        val free = request.freeBytes?.invoke() ?: workDir.apply { mkdirs() }.usableSpace
        Preflight.check(Preflight.engineBytes(sizes0), free)
        val report = PatchReport()
        val tStart = System.currentTimeMillis()
        var t0 = tStart
        fun lap(step: String) { val now = System.currentTimeMillis(); report.time(step, now - t0); t0 = now }
        val total = request.sourceApks.size
        val outputs = ArrayList<File>()
        var minSdk = 21

        // Find the base: the APK whose manifest is not a split.
        // v2.2.0: each APK is read once (sortedBy re-read it per comparison) and the set is checked (one base, one app)
        val ordered = SourceSet.order(request.sourceApks)
        val slots = ProgressPlan.slots(ordered.map { it.length() })
        fun progress(i: Int, step: CloneStep, stage: CloneStage, detail: String) = CloneEvent.Progress(
            step, slots[i].at(stage), detail, stage, slots[i].until(stage), i + 1, total, bytesTotal,
        )
        val log = report.log
        log += "engine v$ENGINE_VERSION → ${request.newPackage}; ${ordered.size} APK(s): " + ordered.joinToString { "${it.name} (${it.length() / 1024} KB)" }

        // ---- plan (read-only pass + deep dex rewrite into temp files) ------------------------------------
        emit(CloneEvent.Progress(CloneStep.PREPARE, 0.03f, stage = CloneStage.ANALYSE, until = ProgressPlan.PLAN_END, apkCount = total, bytesTotal = bytesTotal))
        val baseArsc = readEntry(ordered[0], TableBlock.FILE_NAME)
        val planDir = File(workDir, "plan-" + request.newPackage).apply { deleteRecursively(); mkdirs() }
        lap("prepare")
        val plan = try {
            plan(ordered, baseArsc, request, report, planDir) { f ->
                emit(CloneEvent.Progress(CloneStep.PREPARE, 0.03f + 0.07f * f, stage = CloneStage.ANALYSE, until = ProgressPlan.PLAN_END, apkCount = total, bytesTotal = bytesTotal))
            }
        } catch (e: CloneException) { throw e } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (t: Throwable) {
            if (CloneErrors.isOutOfMemory(t) || CloneErrors.isNoSpace(t)) throw CloneErrors.classify(t)
            throw CloneException(CloneException.Kind.PARSE, "Analysing the app failed: ${t.javaClass.simpleName}: ${t.message}", t)
        }
        t0 = System.currentTimeMillis()
        val newPkg = plan.newPkg
        if (request.manifestOnly) report.deepRewrite = "manifest-only"
        if (request.loaderMode) report.deepRewrite = "loader"
        val signKey = request.signingKeyFor?.invoke(newPkg) ?: key
        // v1.9.7 the clone's own signing certificate (DER), used to patch native self-signature checks to the clone's hash.
        val signCertDer: ByteArray? = runCatching { signKey.certificate.encoded }.getOrNull()
        // v1.9.7 the app's ORIGINAL signer certificate(s) (DER). A native self-check embeds a fingerprint of these; we
        // swap it to the clone's. Read once from the first source APK that yields a signer. Empty ⇒ nothing to swap.
        val originalCertsForSig: List<ByteArray> =
            if (request.bypassSignature && !request.manifestOnly && signCertDer != null)
                ordered.firstNotNullOfOrNull { f -> OriginalSignature.certificates(f).ifEmpty { null } } ?: emptyList()
            else emptyList()
        val outDir = File(workDir, newPkg).apply { deleteRecursively(); mkdirs() }
        scratch += outDir
        val authorityRenames = HashMap<String, String>()
        // v1.6.0: permissions declared per APK, so references in one split to a permission another declares follow.
        val declaredPerms: List<Set<String>> = ordered.map { f ->
            runCatching { SafeApk.load(f).use { m -> m.setLoadDefaultFramework(false); ManifestPatcher(plan.oldPkg, newPkg).declaredPermissions(m) } }.getOrDefault(emptySet())
        }
        // v1.7.0 loader mode: the names the runtime maps (original → clone), computed with the manifest's own rules.
        // v1.8.0 "Bypass signature check": bake the ORIGINAL signing certificate into the helper, so the clone reports
        // it to its own code (apps that verify their own signature keep working). Needs the helper stub (Android 9+)
        // and the full pipeline (not manifest-only).
        val sigProps: Map<String, String> = if (request.bypassSignature && request.dataStub != null && !request.manifestOnly) {
            val b64 = runCatching { OriginalSignature.derBase64(ordered) }.getOrNull()
            if (!b64.isNullOrEmpty()) {
                log += "bypass signature check: original certificate baked into the helper"
                mapOf("sig.bypass" to "1", "sig.orig" to b64)
            } else {
                log += "WARN bypass signature check: could not read the original certificate; skipped"
                emptyMap()
            }
        } else emptyMap()

        // v1.9.0/v1.9.5 "Remove PairIP license lock": classify the app and strip the Play licensing / stamp (PairIP
        // license tier) from the base manifest + neutralise the license code.
        // v1.9.5 best-effort VM tier: VM-tier apps (libpairipcore / pairip VM assets) are no longer skipped outright.
        // [removeTier1] keeps the `com.pairip.application.Application` bootstrap in place, so the VM still restores the
        // app's own code at runtime; we only strip the licensing/stamp manifest entries and no-op com.pairip.licensecheck*.
        // For a "weak" VM whose only real gate was the Play license this is enough to run (seen on real apps); for a hard
        // VM tier the clone may still crash, and that genuinely needs root + a Frida runtime dump. Nothing here touches
        // the app's own code, and apps that already produced a working clone are unaffected (they were never VM tier).
        var pairipVmBestEffort = false
        val pairipTier1: Boolean = if (request.removePairip) {
            val s = runCatching { PairipRemoval.scan(ordered) }.getOrNull()
            when {
                s == null -> { log += "WARN remove PairIP: could not scan the app; skipped"; report.pairip = "skipped: scan failed"; false }
                !s.present -> { log += "remove PairIP: no PairIP / Play-licensing markers found"; report.pairip = "nothing to remove"; false }
                s.vmTier -> {
                    pairipVmBestEffort = true
                    log += "remove PairIP: VM tier (${s.reason}) — best-effort: keeping the PairIP app bootstrap, stripping Play licensing from the manifest and neutralising the license code. If the clone still crashes, this tier needs root + a Frida runtime dump."
                    report.pairip = "VM tier (${s.reason}): best-effort attempted"
                    true
                }
                else -> { log += "remove PairIP: license tier (${s.reason}) — stripping Play licensing from the manifest"; true }
            }
        } else false

        val req = run {
            val loaderExtra: Map<String, String> = if (!request.loaderMode) emptyMap() else {
                val mp0 = ManifestPatcher(plan.oldPkg, newPkg, emptyMap(), baseArsc)
                val auth = plan.authorities.flatMap { it.split(';') }.map { it.trim() }.filter { it.isNotEmpty() }
                    .associateWith { mp0.rewriteAuthority(it) }.filter { it.key != it.value }
                val perms = declaredPerms.flatten().toSet().associateWith { mp0.renamedPermission(it) }.filter { it.key != it.value }
                report.loaderMode = true; report.loaderNames = auth.size + perms.size + 1
                log += "loader: ${auth.size} authorit(ies), ${perms.size} permission(s) redirected at runtime"
                LoaderProps.build(plan.oldPkg, auth, perms)
            }
            if (loaderExtra.isEmpty() && sigProps.isEmpty()) request
            else request.copy(stubProps = request.stubProps + loaderExtra + sigProps)
        }

        // v1.7.7 code patches (research/18) + v2.6.2 privacy/stealth/behavior/battery/WebView UA patches.
        val cp = request.codePatch?.takeIf { it.any }
        var cpPlan: DexPatcher.Plan? = null
        val cpStats = DexPatcher.Stats()
        if (cp != null) {
            report.adsAsked = cp.removeAds; report.shotsAsked = cp.allowShots
            if (request.manifestOnly) report.codePatch = "skipped: manifest-only mode"
            else try {
                val all = ordered.flatMap { f -> java.util.zip.ZipFile(f).use { z -> z.entries().asSequence()
                    .filter { Regex("classes\\d*\\.dex").matches(it.name) }.map { e -> z.getInputStream(e).use { it.readBytes() } }
                    .filter { !StubInjector.isStubDex(it) && !DexPatcher.isRtDex(it) }.toList() } }
                // v1.7.8: the app's own ad-wait texts (base + language splits), research/19
                val waitIds = if (!cp.removeAds) emptyMap() else runCatching {
                    AdGate.adWaitIds(ordered.mapNotNull { f -> readEntry(f, TableBlock.FILE_NAME) })
                }.getOrDefault(emptyMap())
                cpPlan = DexPatcher.plan(
                    all, cp.removeAds, cp.allowShots, waitIds.keys,
                    privateClipboard = cp.privateClipboard,
                    spoofAndroidId = cp.spoofAndroidId,
                    hideDevOptions = cp.hideDevOptions,
                    hideVpn = cp.hideVpn,
                    hideMockLocation = cp.hideMockLocation,
                    disableVibration = cp.disableVibration,
                    blockWakeLocks = cp.blockWakeLocks,
                    webViewUserAgent = cp.webViewUserAgent,
                    fakeLocation = cp.fakeLocation,
                    spoofInstaller = cp.spoofInstaller,
                    hideAccessibility = cp.hideAccessibility,
                    fakeBattery = cp.fakeBattery,
                    fakeOperator = cp.fakeOperator,
                    hideWifiInfo = cp.hideWifiInfo,
                    fakeTime = cp.fakeTime,
                    disableLogcat = cp.disableLogcat,
                    hideProxyProps = cp.hideProxyProps,
                    disableSentry = cp.disableSentry,
                    disableAudioFocus = cp.disableAudioFocus,
                    disableWebJs = cp.disableWebJs,
                    blockPlayStore = cp.blockPlayStore,
                )
                report.adNetworksFound.putAll(cpPlan.found)
                if (waitIds.isNotEmpty()) log += "ad-wait texts: " + waitIds.entries.take(6).joinToString { "0x" + Integer.toHexString(it.key) + " \"" + it.value.take(60) + "\"" }
                log += "code patches: plan ${if (cp.removeAds) "ads" else ""}${if (cp.removeAds && cp.allowShots) "+" else ""}${if (cp.allowShots) "screenshots" else ""}; " +
                    "networks ${cpPlan.found.keys.joinToString().ifEmpty { "none" }}; AdMob loads ${cpPlan.admobLoads.size}, AdMob views ${cpPlan.admobViews.size}"
            } catch (t: Throwable) {
                report.codePatch = "skipped: ${t.javaClass.simpleName}"
                log += "WARN code patches skipped: ${t.javaClass.simpleName}: ${t.message}"
            }
            lap("code plan")
        }
        val patchedDexes = ArrayList<ByteArray>()
        var cpFailed: String? = null

        try {
        for ((i, src) in ordered.withIndex()) {
            currentCoroutineContext().ensureActive()
            emit(progress(i, CloneStep.PATCH, CloneStage.MANIFEST, src.name))
            val module = try {
                SafeApk.load(src)
            } catch (t: Throwable) {
                throw CloneException(CloneException.Kind.PARSE, "Cannot read ${src.name}: ${t.message}", t)
            }
            val unsigned = File(outDir, "unsigned_$i.apk")
            val signed = File(outDir, if (i == 0) "base.apk" else "split_$i.apk")
            try {
                module.setLoadDefaultFramework(false)
                val manifest = module.androidManifest
                    ?: throw CloneException(CloneException.Kind.PARSE, "${src.name} has no manifest")
                val pkg = manifest.packageName
                    ?: throw CloneException(CloneException.Kind.PARSE, "${src.name} has no package")
                val isBase = i == 0 && !manifest.isSplit
                if (isBase) {
                    minSdk = manifest.minSdkVersion ?: 21
                    // v1.7.0 (research/15): a clone signed with an EC key carries a JAR signature that Android verifies
                    // from 5.0 (API 21); the manifest says so too, so the APK is consistent for every verifier.
                    if (signKey.privateKey.algorithm == "EC" && (manifest.minSdkVersion ?: 1) < 21) {
                        log += "minSdkVersion ${manifest.minSdkVersion ?: 1} → 21 (EC signature)"
                        manifest.setMinSdkVersion(21)
                        minSdk = 21
                    }
                }
                if (pkg == newPkg) {
                    throw CloneException(CloneException.Kind.BAD_INPUT, "New package equals the original")
                }
                val iconId = if (isBase) plan.iconResId else 0
                lap("read APK")
                try {
                    val siblings = declaredPerms.filterIndexed { k, _ -> k != i }.flatten().toSet() - declaredPerms[i]
                    val mp = ManifestPatcher(pkg, newPkg, plan.dexAuthorities, baseArsc, plan.modernFileProvider, plan.coupled, siblings, pairipTier1)
                    mp.patch(module, isBase, req, report, iconId, if (isBase) plan.nscResId else 0)
                    if (isBase && req.loaderMode) {
                        module.removeInputSource(LoaderProps.ASSET)
                        module.add(ByteInputSource(req.loaderDex!!, LoaderProps.ASSET))
                    }
                    authorityRenames += mp.authorityRenames
                } catch (e: CloneException) {
                    throw e
                } catch (t: Throwable) {
                    throw CloneException(CloneException.Kind.PATCH, "Patching ${src.name} failed: ${t.javaClass.simpleName}: ${t.message}", t)
                }
                // v1.6.0: the helper dex is stored like the app's own dex (read from the source zip: Play delivers
                // uncompressed dex on Android 10+, and android:useEmbeddedDex="true" refuses compressed dex).
                report.dataStubDex?.takeIf { isBase }?.let { stubName ->
                    val m = runCatching { java.util.zip.ZipFile(src).use { z -> z.getEntry("classes.dex")?.method } }.getOrNull()
                    if (m == java.util.zip.ZipEntry.STORED) module.getInputSource(stubName)?.method = m
                }
                lap("manifest")
                currentCoroutineContext().ensureActive()
                emit(progress(i, if (isBase && request.icon != null) CloneStep.ICON else CloneStep.PATCH, CloneStage.RESOURCES, src.name))

                // res/xml: package-derived attribute values (accountType coupled with the dex rewrite).
                try {
                    val hits = if (!untouched) ResXmlRewriter(plan.names, authorityRenames, plan.coupled != null).rewrite(module)
                        else if (request.tweaks.localActivities) ResXmlRewriter(plan.names, emptyMap(), false, targetPackageOnly = true).rewrite(module)
                        else emptyList()
                    for (h in hits) report.resXml += "${h.file.substringAfterLast('/')}@${h.attr}" + (if (h.new != null) "→rewritten" else "→kept")
                    if (hits.isNotEmpty()) log += "${src.name}: res/xml " + hits.joinToString { "${it.file}@${it.attr}='${it.old}'" + (it.new?.let { n -> "→'$n'" } ?: " (kept)") }
                } catch (t: Throwable) {
                    throw CloneException(CloneException.Kind.PATCH, "Rewriting res/xml in ${src.name} failed: ${t.message}", t)
                }

                // resources.arsc: original bytes + package name (+ icon entry in the base). Never re-encoded.
                if (module.zipEntryMap.contains(TableBlock.FILE_NAME)) {
                    val arsc = readSource(module, TableBlock.FILE_NAME)
                    val renamed = ArscPatcher.renamePackage(arsc, pkg, newPkg)
                        .let { n -> if (n == 0) ArscPatcher.renamePackage(arsc, null, newPkg) else n }
                    // v1.6.0: resource strings that hold an authority (android:authorities="@string/…") or, with the
                    // coupled dex rewrite, a package-derived value (accountType, actions, …) follow the same rename, so
                    // code that reads them with getString() agrees with the manifest. Same length, in place.
                    if (!untouched) {
                        val changed = runCatching { ArscPatcher.rewriteGlobalStrings(arsc, arscStringRule(plan, authorityRenames)) }
                            .onFailure { log += "WARN ${src.name}: resource string rewrite skipped (${it.javaClass.simpleName}: ${it.message})" }
                            .getOrDefault(emptyList())
                        if (changed.isNotEmpty()) {
                            report.arscStringsRewritten += changed.size
                            log += "${src.name}: ${changed.size} resource string(s) rewritten in place: " + changed.take(8).joinToString { "'${it.first}'→'${it.second}'" }
                        }
                    }
                    var out = arsc
                    if (isBase && plan.iconResId != 0) {
                        out = addIcon(arsc, request.icon!!, plan, module)
                        report.iconResId = plan.iconResId
                        log += "icon entry 0x${Integer.toHexString(plan.iconResId)} (${plan.iconType}) above every split's ids"
                    }
                    if (isBase && plan.nscResId != 0) {
                        val nscXml = NetworkSecurityConfigXml.build(!request.tweaks.blockCleartext)
                        module.removeInputSource(NetworkSecurityConfigXml.FILE_PATH)
                        module.add(ByteInputSource(nscXml, NetworkSecurityConfigXml.FILE_PATH).apply { method = java.util.zip.ZipEntry.STORED })
                        val (o2, nid) = ArscPatcher.addFileEntry(out, "xml", NetworkSecurityConfigXml.ENTRY_NAME, plan.nscIndex, listOf(ArscPatcher.FileVariant(0, NetworkSecurityConfigXml.FILE_PATH)))
                        if (nid != plan.nscResId) throw CloneException(CloneException.Kind.PATCH, "nsc id mismatch ${Integer.toHexString(nid)}")
                        out = o2
                        log += "network_security_config entry 0x${Integer.toHexString(plan.nscResId)} added (trust user CA, cleartext=${!request.tweaks.blockCleartext})"
                    }
                    replaceSource(module, TableBlock.FILE_NAME, out, java.util.zip.ZipEntry.STORED)
                    log += "${src.name}: resources.arsc kept byte-exact, package name patched in $renamed package(s)"
                }
                lap("resources")
                currentCoroutineContext().ensureActive()
                emit(progress(i, CloneStep.PATCH, CloneStage.CODE, src.name))
                // dex: deep rewrite results (prepared in plan) or the v1.2.1 same-length authority rewrite.
                val deep = plan.deepDex[src.path].orEmpty()
                if (plan.coupled != null && deep.isNotEmpty()) {
                    for ((name, file) in deep) {
                        val method = module.getInputSource(name)?.method ?: java.util.zip.ZipEntry.DEFLATED
                        replaceSource(module, name, file.readBytes(), method)
                    }
                    log += "${src.name}: ${deep.size} dex file(s) with package-derived strings rewritten"
                } else if (plan.dexAuthorities.isNotEmpty()) {
                    for (name in dexNames(module)) {
                        if (name !in plan.dexWithUsages[src.path].orEmpty()) continue
                        val bytes = readSource(module, name)
                        val n = try { DexStrings.patch(bytes, plan.dexAuthorities) } catch (t: Throwable) {
                            throw CloneException(CloneException.Kind.PATCH, "Rewriting $name failed: ${t.message}", t)
                        }
                        if (n > 0) {
                            val method = module.getInputSource(name)?.method ?: java.util.zip.ZipEntry.STORED
                            replaceSource(module, name, bytes, method)
                            report.dexStringsPatched += n
                            log += "${src.name}/$name: $n hard-coded authority string(s) rewritten"
                        }
                    }
                }
                // v1.3: leave out native code for ABIs this phone can't run (never an ABI it supports).
                if (request.dropAbis.isNotEmpty()) {
                    val victims = module.zipEntryMap.listInputSources().map { it.alias }
                        .filter { it.startsWith("lib/") && it.substringAfter("lib/").substringBefore('/') in request.dropAbis }
                    for (v in victims) {
                        report.abiBytesSaved += runCatching { module.getInputSource(v)!!.length }.getOrDefault(0L)
                        report.abisDropped += v.substringAfter("lib/").substringBefore('/')
                        module.removeInputSource(v)
                    }
                    if (victims.isNotEmpty()) log += "${src.name}: left out ${victims.size} native file(s) for ${report.abisDropped.joinToString()}"
                }
                // native libraries: scan + report; optional same-length patch (aggressive mode).
                currentCoroutineContext().ensureActive()
                emit(progress(i, CloneStep.PATCH, CloneStage.NATIVE, src.name))
                nativeLibs(module, pkg, newPkg, request, plan, report)

                // v1.9.7 "Bypass signature check" (native side, GENERIC): defeats apps that verify their own signing
                // certificate in C/C++ (e.g. a jni/integrity verifySign in JNI_OnLoad) and refuse to load when re-signed.
                // No per-app constant: we swap every embedded form of the app's ORIGINAL certificate fingerprint to the
                // clone's own, in place (same length), so the native check recomputes the clone's hash and matches. Scans
                // native libs, dex, resources and assets; skips media and the signature files themselves. No-op when the
                // library embeds no recognizable form of the original fingerprint.
                if (request.bypassSignature && !request.manifestOnly && originalCertsForSig.isNotEmpty() && signCertDer != null) {
                    val targets = module.zipEntryMap.listInputSources().map { it.alias }.filter { scanForSig(it) }
                    for (t in targets) {
                        val bytes = runCatching { readSource(module, t) }.getOrNull() ?: continue
                        if (!NativeSignatureBypass.containsAny(bytes, originalCertsForSig)) continue
                        val r = try { NativeSignatureBypass.patch(bytes, originalCertsForSig, signCertDer) } catch (th: Throwable) {
                            log += "WARN ${src.name}/$t: signature-fingerprint patch failed, kept unchanged: ${th.javaClass.simpleName}: ${th.message}"; continue
                        }
                        if (r.bytes != null && r.hits.isNotEmpty()) {
                            val method = module.getInputSource(t)?.method ?: java.util.zip.ZipEntry.DEFLATED
                            replaceSource(module, t, r.bytes, method)
                            report.nativeSigPatched += r.hits.size
                            report.nativeSigFiles++
                            r.hits.forEach { report.nativeSigForms.add(it.form) }
                            log += "${src.name}/$t: self-signature check patched to the clone's certificate (${r.hits.size} site(s): ${r.hits.joinToString { it.form }.take(120)})"
                        }
                    }
                    if (report.nativeSigPatched > 0 && report.nativeSig == "off")
                        report.nativeSig = "patched ${report.nativeSigPatched} fingerprint(s) in ${report.nativeSigFiles} file(s) [${report.nativeSigForms.joinToString().take(140)}]"
                }

                // v1.7.7 code patches: each app dex rewritten with the plan; the runtime dex goes into the base.
                if (cp != null && cpPlan != null) {
                    var usesRt = false
                    for (name in dexNames(module)) {
                        val bytes = readSource(module, name)
                        if (StubInjector.isStubDex(bytes)) continue
                        if (DexPatcher.isRtDex(bytes)) { module.removeInputSource(name); log += "${src.name}: earlier code-patch runtime $name replaced"; continue }
                        var stats: DexPatcher.Stats
                        var out: ByteArray?
                        var extra: ByteArray? = null
                        try {
                        if (cp.patcher != null) {
                            val inF = File(planDir.parentFile, "cp-in-$i-$name").apply { writeBytes(bytes) }
                            val outF = File(planDir.parentFile, "cp-out-$i-$name")
                            try {
                                stats = DexPatcher.Stats.fromJson(cp.patcher.invoke(inF, outF, cpPlan.toJson()))
                                out = if (outF.exists()) outF.readBytes() else null
                                val exF = File(outF.path + ".extra")
                                if (exF.exists()) { extra = exF.readBytes(); exF.delete() }
                            } finally { inF.delete(); outF.delete() }
                        } else {
                            val r = DexPatcher.patch(bytes, cpPlan); stats = r.stats; out = r.bytes; extra = r.extra
                        }
                        } catch (t: Throwable) {
                            // this dex keeps its original code; the result line then says the patch is incomplete
                            stats = DexPatcher.Stats(); out = null; cpFailed = "${src.name}/$name: ${t.javaClass.simpleName}"
                            log += "WARN code patches failed for ${src.name}/$name, kept unchanged: " + generateSequence(t) { it.cause }.take(4).joinToString(" ← ") { "${it.javaClass.simpleName}: ${it.message}" }
                        }
                        cpStats.merge(stats)
                        if (out != null) {
                            val method = module.getInputSource(name)?.method ?: java.util.zip.ZipEntry.DEFLATED
                            replaceSource(module, name, out, method)
                            log += "${src.name}/$name: code patches — ads ${stats.adTotal}, screenshot sites ${stats.secureTotal}, consts ${stats.constsCleared}, host checks ${stats.netCalls}, runtime ${stats.runtimeCalls}"
                            patchedDexes += out; usesRt = true
                            if (extra != null) {
                                val exName = StubInjector.nextDexName(module.zipEntryMap.listInputSources().map { it.alias }.toSet())
                                module.add(ByteInputSource(extra, exName).apply { this.method = method })
                                patchedDexes += extra
                                log += "${src.name}/$name was full (64K references): patched classes moved to $exName"
                            }
                        } else {
                            patchedDexes += bytes
                            if (DexPatcher.usesRt(bytes)) usesRt = true
                        }
                    }
                    if (isBase) {
                        // the runtime is needed whenever any APK of the set calls it; the base is written first, so decide
                        // from the plan (anything to patch at all) and from this APK's own result.
                        val need = usesRt || cpPlan.admobLoads.isNotEmpty() || cpPlan.admobViews.isNotEmpty()
                        if (need) {
                            val rtName = StubInjector.nextDexName(module.zipEntryMap.listInputSources().map { it.alias }.toSet())
                            val m = module.getInputSource("classes.dex")?.method ?: java.util.zip.ZipEntry.DEFLATED
                            module.add(ByteInputSource(cp.rtDex, rtName).apply { method = m })
                            report.rtDexName = rtName
                            log += "code-patch runtime added as $rtName"
                        }
                        // v1.7.8: the ad-wait ids the runtime compares texts with (replaces one from an earlier clone)
                        if (module.zipEntryMap.contains(AdGate.ASSET)) module.removeInputSource(AdGate.ASSET)
                        if (need && cpPlan.adWaitIds.isNotEmpty()) {
                            module.add(ByteInputSource(AdGate.assetBytes(cpPlan.adWaitIds), AdGate.ASSET))
                            log += "ad-wait ids for the runtime: ${cpPlan.adWaitIds.size}"
                        }
                        // v2.6.2: standalone runtime config for CloneRt (id.android, hide.devOptions, hide.mockLocation, net.userAgent)
                        val rtPropsPath = "micloner/rt.properties"
                        if (module.zipEntryMap.contains(rtPropsPath)) module.removeInputSource(rtPropsPath)
                        if (need && (cp.rtProps.isNotEmpty() || newPkg.isNotEmpty())) {
                            val p = java.util.Properties()
                            p.setProperty("self.pkg", newPkg)
                            for ((k, v) in cp.rtProps) p.setProperty(k, v)
                            val bos = java.io.ByteArrayOutputStream()
                            p.store(bos, "micloner-rt")
                            module.add(ByteInputSource(bos.toByteArray(), rtPropsPath))
                            log += "runtime config written (${(cp.rtProps.keys + "self.pkg").sorted().joinToString()})"
                        }
                    }
                }

                // v1.9.3 "Remove PairIP license lock" (dex side): the manifest strip removed the com.pairip.licensecheck.*
                // components (incl. LicenseActivity), but the LicenseClient CODE stays in the dex and still runs from the
                // app's com.pairip.application.Application. On a re-signed / renamed clone the check fails and
                // LicenseClient.handleError → startErrorDialogActivity tries to open the now-missing LicenseActivity →
                // ActivityNotFoundException a few seconds after launch. So no-op every com.pairip.licensecheck* method
                // (constructors kept) and the check never runs. v1.9.5: also runs for a VM-tier best-effort pass (the
                // app bootstrap is kept, so only the license code is neutralised).
                if (pairipTier1) {
                    for (name in dexNames(module)) {
                        val bytes = readSource(module, name)
                        if (StubInjector.isStubDex(bytes) || DexPatcher.isRtDex(bytes)) continue
                        if (!PairipLicenseNeuter.contains(bytes)) continue
                        val r = try { PairipLicenseNeuter.neuter(bytes) } catch (t: Throwable) {
                            log += "WARN ${src.name}/$name: PairIP license neuter failed, kept unchanged: ${t.javaClass.simpleName}: ${t.message}"; continue
                        }
                        if (r.bytes != null) {
                            val method = module.getInputSource(name)?.method ?: java.util.zip.ZipEntry.DEFLATED
                            replaceSource(module, name, r.bytes, method)
                            report.pairipDexNeutered += r.methods
                            log += "${src.name}/$name: PairIP license check neutralised (${r.classes} class(es), ${r.methods} method(s))"
                        }
                    }
                    if (report.pairipDexNeutered > 0) report.pairip =
                        if (pairipVmBestEffort) "VM tier: best-effort — Play licensing stripped, license code neutralised (${report.pairipDexNeutered} method(s)); may still crash"
                        else "removed (license tier); license code neutralised (${report.pairipDexNeutered} method(s))"
                }

                // v1.9.6 "Bypass root detection": rewrite the app's client-side root detectors (RootBeer + the
                // isRooted/isDeviceRooted/isJailBroken/checkRoot… name sweep) to return false. Pure dex edit, so it
                // needs a dex-rewrite pipeline (skipped in manifest-only mode). Does not beat Play Integrity / native
                // anti-tamper / server-side checks — the UI says so.
                if (request.bypassRoot && !request.manifestOnly) {
                    for (name in dexNames(module)) {
                        val bytes = readSource(module, name)
                        if (StubInjector.isStubDex(bytes) || DexPatcher.isRtDex(bytes)) continue
                        if (!RootDetectionNeuter.contains(bytes)) continue
                        val r = try { RootDetectionNeuter.neuter(bytes) } catch (t: Throwable) {
                            log += "WARN ${src.name}/$name: root-detection neuter failed, kept unchanged: ${t.javaClass.simpleName}: ${t.message}"; continue
                        }
                        if (r.bytes != null) {
                            val method = module.getInputSource(name)?.method ?: java.util.zip.ZipEntry.DEFLATED
                            replaceSource(module, name, r.bytes, method)
                            report.rootChecksNeutered += r.methods
                            log += "${src.name}/$name: root detection neutralised (${r.classes} class(es), ${r.methods} method(s))"
                        }
                    }
                    if (report.rootChecksNeutered > 0 && report.rootBypass == "off")
                        report.rootBypass = "neutralised ${report.rootChecksNeutered} root-check method(s)"
                }

                // v2.8.0 #11: client-side Play Integrity neuter (ART-verifier-clean; skipped in manifest-only mode).
                if (request.disablePlayIntegrity && !request.manifestOnly) {
                    val hasTasks = PlayIntegrityNeuter.hasTasks(
                        dexNames(module).mapNotNull { runCatching { readSource(module, it) }.getOrNull() }
                    )
                    if (hasTasks) {
                        var piCount = 0
                        for (name in dexNames(module)) {
                            val bytes = readSource(module, name)
                            if (StubInjector.isStubDex(bytes) || DexPatcher.isRtDex(bytes)) continue
                            if (!PlayIntegrityNeuter.contains(bytes)) continue
                            val r = try { PlayIntegrityNeuter.neuter(bytes) } catch (t: Throwable) {
                                log += "WARN ${src.name}/$name: Play Integrity neuter failed, kept unchanged: ${t.javaClass.simpleName}: ${t.message}"; continue
                            }
                            if (r.bytes != null) {
                                val method = module.getInputSource(name)?.method ?: java.util.zip.ZipEntry.DEFLATED
                                replaceSource(module, name, r.bytes, method)
                                piCount += r.methods
                                log += "${src.name}/$name: Play Integrity neutralised (${r.classes} class(es), ${r.methods} method(s))"
                            }
                        }
                        if (piCount > 0) report.options.merge("playIntegrityNeutered", piCount, Int::plus)
                    } else {
                        log += "${src.name}: Play Integrity neuter skipped (com.google.android.gms.tasks.Tasks not found)"
                    }
                }

                if (isBase && request.identityJson != null && request.dataStub == null) {
                    log += "WARN device profile needs the Mi Cloner stub (Android 9+): not applied"
                }

                stripSignatures(module)
                lap("dex & native")
                currentCoroutineContext().ensureActive()
                emit(progress(i, CloneStep.WRITE, CloneStage.WRITE, src.name))
                try {
                    ZipMethods.sync(module)
                    module.writeApk(unsigned)
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    throw CloneErrors.classify(CloneException(CloneException.Kind.IO, "Writing ${src.name} failed: ${t.message}", t))
                }
            } finally {
                runCatching { module.close() }
            }
            lap("write")
            currentCoroutineContext().ensureActive()
            emit(progress(i, CloneStep.SIGN, CloneStage.SIGN, src.name))
            try {
                ApkSigning.sign(unsigned, signed, signKey, minSdk)
                val schemes = ApkSigning.verify(signed, signKey, minSdk)
                report.signaturesVerified++
                if (i == 0) log += "signature verified (${schemes.joinToString("+")}, minSdk $minSdk)"
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                throw CloneErrors.classify(CloneException(CloneException.Kind.SIGN, "Signing failed: ${t.message}", t))
            } finally {
                unsigned.delete()
            }
            lap("sign")
            outputs += signed
        }
        } finally { planDir.deleteRecursively() }
        if (cp != null && cpPlan != null) {
            report.adPatched.putAll(cpStats.adPatched)
            report.adHostCalls = cpStats.netCalls
            report.adWaitTexts = cpPlan.adWaitIds.size
            report.adWaitSites = cpStats.adWaitSites
            report.shotSites = cpStats.secureTotal
            report.shotConstsCleared = cpStats.constsCleared
            report.runtimePatchCalls = cpStats.runtimeCalls
            val v = runCatching { DexPatcher.verify(patchedDexes, cpPlan) }.getOrNull()
            if (v != null) {
                report.shotLeft = v.secureLeft.size + v.lpLeft
                report.adLeft = v.adLeft.size
                if (v.secureLeft.isNotEmpty()) log += "screenshots: ${v.secureLeft.size} call site(s) left for the runtime fallback: " + v.secureLeft.take(5).joinToString()
                if (v.adLeft.isNotEmpty()) log += "WARN ads: ${v.adLeft.size} entry point(s) not patched: " + v.adLeft.take(5).joinToString()
                report.adWaitLeft = v.adWaitLeft.size
                if (cpPlan.adWaitIds.isNotEmpty()) log += "ad-wait: ${v.adWaitMethods} method(s) load an ad-wait text; ${cpStats.adWaitSites} call(s) routed, ${v.adWaitLeft.size} left"
            }
            report.codePatch = when {
                cpFailed != null -> "incomplete: $cpFailed"
                cpStats.adTotal + cpStats.secureTotal + cpStats.netCalls + cpStats.adWaitSites + cpStats.runtimeCalls + report.adComponentsDisabled > 0 -> "applied"
                else -> "nothing to patch"
            }
            if (report.rtDexName == null && (cpStats.adTotal + cpStats.secureTotal + cpStats.netCalls + cpStats.adWaitSites + cpStats.runtimeCalls) > 0) {
                // a split held all patched code and the base did not get the runtime: refuse to ship a clone that would crash
                throw CloneException(CloneException.Kind.PATCH, "Code patches need the runtime in the base APK")
            }
            for (d in cpStats.adDetails.take(40)) log += "  ad: $d"
            for (d in cpStats.secureDetails.take(20)) log += "  screenshot: $d"
        }
        report.time("total", System.currentTimeMillis() - tStart)
        log += "timings: " + report.timingLine() + (if (report.analysisCached) " (analysis reused from this batch)" else "")
        log += "report: $report".replace(Regex(", log=\\[.*"), ")")
        log += report.summary().trimEnd().lines().joinToString("\n") { "  · $it" }
        emit(CloneEvent.Progress(CloneStep.DONE, 1f, stage = CloneStage.SIGN, apk = total, apkCount = total, bytesTotal = bytesTotal))
        emit(CloneEvent.Finished(CloneResult(plan.oldPkg, newPkg, outputs, report)))
    }

    private fun nativeLibs(module: ApkModule, oldPkg: String, newPkg: String, request: CloneRequest, plan: Plan, report: PatchReport) {
        val libs = module.zipEntryMap.listInputSources().map { it.alias }.filter { it.startsWith("lib/") && it.endsWith(".so") }
        for (name in libs) {
            val src = module.getInputSource(name) ?: continue
            if (src.length > 64L * 1024 * 1024) continue
            val bytes = runCatching { src.openStream().use { it.readBytes() } }.getOrNull() ?: continue
            val hits = NativeLibs.scan(name, bytes, oldPkg)
            if (hits.isEmpty()) continue
            val kinds = hits.groupingBy { it.kind }.eachCount()
            val canPatch = request.patchNativeLibs && plan.coupled != null && oldPkg.length == newPkg.length
            var note = "${name.substringAfterLast('/')}: " + kinds.entries.joinToString { "${it.key}×${it.value}" }
            if (canPatch) {
                val n = NativeLibs.patch(bytes, hits, newPkg)
                val method = src.method
                replaceSource(module, name, bytes, method)
                report.nativePatched += n
                note += " patched"
            }
            report.nativeHits += note
            report.log += ".so $note"
        }
    }

    private class Plan(
        val oldPkg: String,
        val newPkg: String,
        val dexAuthorities: Map<String, String>,
        /** APK path → dex entry names that contain at least one affected string. */
        val dexWithUsages: Map<String, Set<String>>,
        val iconResId: Int,
        val iconType: String?,
        val iconIndex: Int,
        val modernFileProvider: Boolean,
        /** Classifier for res/xml and manifest (always available). */
        val names: DerivedStrings,
        /** Non-null when the deep dex rewrite succeeded: manifest/res/xml coupled renames are allowed. */
        val coupled: DerivedStrings?,
        /** APK path → dex name → rewritten dex file. */
        val deepDex: Map<String, Map<String, File>>,
        /** Every provider authority declared by the APKs (original names). */
        val authorities: Set<String> = emptySet(),
        /** v2.8.0 #21: resource id & entry index for injected network_security_config.xml (0 = none). */
        val nscResId: Int = 0,
        val nscIndex: Int = 0,
    )

    private suspend fun plan(
        ordered: List<File>, baseArsc: ByteArray?, request: CloneRequest, report: PatchReport, planDir: File,
        progress: suspend (Float) -> Unit,
    ): Plan {
        val log = report.log
        var tp = System.currentTimeMillis()
        fun lapP(step: String) { val now = System.currentTimeMillis(); report.time(step, now - tp); tp = now }
        // v1.5.0 #78: everything up to the dex scan depends only on the source APKs → reused across a batch.
        val key = SourceAnalysis.key(ordered, request.deepRewrite, request.patchDexAuthorities)
        val cached = SourceAnalysis.get(key)
        val an = cached ?: analyse(ordered, baseArsc, request.newPackage, request.deepRewrite, request.patchDexAuthorities, ::lapP).also { SourceAnalysis.put(key, it) }
        if (cached != null) { report.analysisCached = true; lapP("analysis (cached)") }
        val pkg = an.oldPkg; val authorities = an.authorities; val queries = an.queries
        val scans = an.scans; val classNames = an.classNames; val bare = an.bare; val modernFp = an.modernFp
        log += an.scanLog
        var deep = request.deepRewrite
        if (deep && an.blocking.isNotEmpty()) {
            deep = false
            report.deepRewrite = "skipped: ${an.blocking.joinToString { it.lowercase() }} (Sandbox recommended)"
            log += "deep rewrite skipped for a protected app (${an.blocking.joinToString()})"
        }
        report.barePackageRefs = bare
        progress(0.3f)

        // 4) sibling packages (installed or queried) are never renamed
        val protectedNames = HashSet<String>(queries)
        val probe = HashSet<String>()
        for (s in scans) for (e in s.entries) {
            val v = e.value
            if (v.startsWith("$pkg.")) { var c = v; while (c.length > pkg.length) { probe += c; val k = c.lastIndexOf('.'); if (k <= pkg.length) break; c = c.substring(0, k) } }
        }
        for (c in probe) if (c !in classNames && runCatching { request.packageExists(c) }.getOrDefault(false)) protectedNames += c

        // 5) choose the package: first candidate not queried by the app that keeps every dex sorted in place
        val candidates = request.packageCandidates.filter { it !in queries && it != pkg }.ifEmpty { listOf(request.newPackage) }
        var newPkg = candidates.first()
        if (deep && request.packageCandidates.isNotEmpty()) {
            val fit = candidates.take(60).firstOrNull { c ->
                val n = DerivedStrings(pkg, c, classNames, protectedNames, authorities)
                scans.all { s -> DeepRewrite.changes(s, n::rewrite).isEmpty() || DeepRewrite.fitsInPlace(s, n::rewrite) }
            }
            if (fit != null) newPkg = fit
            if (newPkg != candidates.first()) log += "compatible name ${candidates.first()} breaks dex order; using $newPkg"
        }
        report.packageMode = when {
            newPkg.length == pkg.length -> "compatible"
            newPkg.startsWith("$pkg.clone") -> "cloneN"
            else -> "custom"
        }
        val names = DerivedStrings(pkg, newPkg, classNames, protectedNames, authorities)
        for (s in scans) for (e in s.entries) names.classify(e.value)?.let { c -> report.categories.merge(c.name.lowercase(), 1, Int::plus) }

        // 6) authorities that the classifier does not rename (not package-derived) → v1.2.1 same-length plan
        fun authorityPlan(anyOrder: Boolean = false, only: (String) -> Boolean): Pair<Map<String, String>, Map<String, Set<String>>> {
            val usages = HashMap<String, MutableList<DexStrings.Usage>>()
            val dexWith = HashMap<String, MutableSet<String>>()
            for (s in scans) for (e in s.entries) for (a in authorities) {
                if (!only(a) || !DexStrings.refersTo(e.value, a)) continue
                usages.getOrPut(a) { ArrayList() } += DexStrings.Usage(s.name, e.value, e.pred, e.succ, null)
                dexWith.getOrPut(s.apk.path) { HashSet() } += s.name
            }
            val map = LinkedHashMap<String, String>()
            val skipped = ArrayList<String>()
            for ((a, l) in usages) {
                // v1.7.0 (research/15, SMSSecure): in the deep pass a dex whose sorted order a same-length rewrite would
                // break is rewritten in full, so the order of the neighbouring strings no longer rules a name out.
                val c = DexStrings.chooseReplacement(a, l, newPkg, request.authorityTaken)
                    ?: if (anyOrder) DexStrings.chooseReplacementAnyOrder(a, l, newPkg, request.authorityTaken) else null
                if (c != null) map[a] = c else skipped += a
            }
            report.dexAuthoritiesSkipped = skipped
            if (skipped.isNotEmpty()) log += "WARN no safe same-length rewrite for: ${skipped.joinToString()}"
            return map to dexWith
        }

        // 7) deep rewrite: in place where possible, full rewrite of the affected dex otherwise; abort on any failure
        var coupled: DerivedStrings? = null
        val deepDex = HashMap<String, MutableMap<String, File>>()
        var dexAuth: Map<String, String> = emptyMap()
        var dexWith: Map<String, Set<String>> = emptyMap()
        if (deep) {
            val (authMap, _) = authorityPlan(anyOrder = true) { a -> names.rewrite(a) == null }
            val f: (String) -> String? = { v ->
                names.rewrite(v) ?: authMap.entries.firstOrNull { DexStrings.refersTo(v, it.key) }?.let { DexStrings.substitute(v, it.key, it.value) }
            }
            try {
                var inPlace = 0; var full = 0
                for ((k, s) in scans.withIndex()) {
                    val changes = DeepRewrite.changes(s, f)
                    if (changes.isEmpty()) continue
                    val bytes = java.util.zip.ZipFile(s.apk).use { z -> z.getInputStream(z.getEntry(s.name)).use { it.readBytes() } }
                    val out = File(planDir, "${k}_${s.name}")
                    if (DeepRewrite.fitsInPlace(s, f)) {
                        val n = DeepRewrite.patchInPlace(bytes, changes)
                        out.writeBytes(bytes)
                        inPlace++
                        report.dexStringsPatched += n
                        log += "${s.apk.name}/${s.name}: $n package-derived string(s) rewritten in place"
                    } else {
                        if (s.version >= "041") throw DexStrings.DexFormatException("${s.name}: dex container format")
                        val input = File(planDir, "${k}_in_${s.name}").also { it.writeBytes(bytes) }
                        val t0 = System.currentTimeMillis()
                        val rw = request.fullDexRewriter
                        if (rw != null) rw(input, out, changes) else DeepRewrite.fullRewriteFile(input, out, changes)
                        // verify here too (the output may come from another process)
                        DeepRewrite.verifyFull(bytes, out.readBytes(), changes)
                        input.delete()
                        full++
                        report.dexStringsPatched += changes.size
                        log += "${s.apk.name}/${s.name}: ${changes.size} package-derived string(s) rewritten (full string pool, ${System.currentTimeMillis() - t0} ms, verified)"
                    }
                    deepDex.getOrPut(s.apk.path) { LinkedHashMap() }[s.name] = out
                    progress(0.3f + 0.7f * (k + 1) / scans.size)
                }
                coupled = names
                dexAuth = authMap
                report.dexInPlace = inPlace; report.dexFull = full
                report.deepRewrite = when { full > 0 -> "full"; inPlace > 0 -> "in-place"; else -> "nothing to rewrite" }
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (t: Throwable) {
                deepDex.clear(); planDir.listFiles()?.forEach { it.delete() }
                report.dexStringsPatched = 0
                report.deepRewrite = "aborted: ${t.javaClass.simpleName}: ${t.message}"
                log += "WARN deep rewrite aborted (${t.javaClass.simpleName}: ${t.message}) → v1.2.1 behaviour (authorities only)"
                coupled = null
            } catch (oom: OutOfMemoryError) {
                deepDex.clear(); planDir.listFiles()?.forEach { it.delete() }
                report.dexStringsPatched = 0
                report.deepRewrite = "aborted: out of memory"
                log += "WARN deep rewrite aborted (out of memory) → v1.2.1 behaviour"
                coupled = null
            }
        }
        if (coupled == null) {
            if (request.patchDexAuthorities && authorities.isNotEmpty()) {
                val (m, w) = authorityPlan { true }
                dexAuth = m; dexWith = w
            }
        }
        report.dexAuthorities = dexAuth
        if (dexAuth.isNotEmpty()) log += "hard-coded authorities: " + dexAuth.entries.joinToString { "${it.key} → ${it.value}" }
        lapP("deep rewrite")
        if (bare > 0 && coupled == null) log += "note: the original package name is a code constant in $bare dex file(s) (left as is; features that build names from it may still reach the original app)"

        // 8) icon entry: above the highest id of the type in the base AND in every split
        var iconId = 0; var iconType: String? = null; var iconIndex = 0
        if (request.icon != null && baseArsc != null) {
            iconType = listOf("drawable", "mipmap").firstOrNull { runCatching { ArscPatcher.hasType(baseArsc, it) }.getOrDefault(false) }
            if (iconType != null) {
                iconIndex = ordered.maxOf { f -> readEntry(f, TableBlock.FILE_NAME)?.let { runCatching { ArscPatcher.specEntryCount(it, iconType) }.getOrDefault(0) } ?: 0 }
                val pkgId = runCatching { ArscPatcher.packages(baseArsc).firstOrNull { it.first == 0x7f }?.first ?: 0x7f }.getOrDefault(0x7f)
                val tid = runCatching { typeIdOf(baseArsc, iconType) }.getOrDefault(0)
                if (tid > 0) iconId = (pkgId shl 24) or (tid shl 16) or iconIndex
            } else log += "WARN no drawable/mipmap type: icon not changed"
        }
        // v2.8.0 #21: network_security_config.xml entry above every split's xml ids
        var nscId = 0; var nscIndex = 0
        if (request.tweaks.trustUserCa && baseArsc != null) {
            if (runCatching { ArscPatcher.hasType(baseArsc, "xml") }.getOrDefault(false)) {
                nscIndex = ordered.maxOf { f -> readEntry(f, TableBlock.FILE_NAME)?.let { runCatching { ArscPatcher.specEntryCount(it, "xml") }.getOrDefault(0) } ?: 0 }
                val pkgId = runCatching { ArscPatcher.packages(baseArsc).firstOrNull { it.first == 0x7f }?.first ?: 0x7f }.getOrDefault(0x7f)
                val tid = runCatching { typeIdOf(baseArsc, "xml") }.getOrDefault(0)
                if (tid > 0 && nscIndex < 0xfffe) nscId = (pkgId shl 24) or (tid shl 16) or nscIndex
            } else log += "WARN no xml resource type: Trust User CA config skipped"
        }
        return Plan(pkg, newPkg, dexAuth, dexWith, iconId, iconType, iconIndex, modernFp, names, coupled, deepDex, authorities, nscId, nscIndex)
    }

    private fun typeIdOf(arsc: ByteArray, type: String): Int = ArscPatcher.typeId(arsc, type)

    /** Which resource strings follow the rename (see [ArscPatcher.rewriteGlobalStrings]); same-length only. */
    private fun arscStringRule(plan: Plan, authorityRenames: Map<String, String>): (String) -> String? = { v ->
        authorityRenames[v]?.takeIf { it.length == v.length }
            ?: plan.coupled?.let { c -> if (v.contains(plan.oldPkg)) c.rewrite(v)?.takeIf { it.length == v.length } else null }
    }

    private fun addIcon(arsc: ByteArray, icon: IconPngs, plan: Plan, module: ApkModule): ByteArray {
        val variants = ArrayList<ArscPatcher.FileVariant>()
        val densities = mapOf("mdpi" to 160, "hdpi" to 240, "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640, "" to 0)
        for ((q, png) in icon.byQualifier) {
            val path = "res/mc_icon/ic_clone_${q.ifEmpty { "default" }}.png"
            module.removeInputSource(path)
            module.add(ByteInputSource(png, path).apply { method = java.util.zip.ZipEntry.STORED })
            variants += ArscPatcher.FileVariant(densities[q] ?: 0, path)
        }
        if (variants.none { it.density == 0 }) {
            val biggest = icon.byQualifier.entries.maxByOrNull { it.value.size }!!.value
            val path = "res/mc_icon/ic_clone_default.png"
            module.removeInputSource(path)
            module.add(ByteInputSource(biggest, path).apply { method = java.util.zip.ZipEntry.STORED })
            variants += ArscPatcher.FileVariant(0, path)
        }
        val ad = icon.adaptive
        if (ad != null) variants += ArscPatcher.FileVariant(ArscPatcher.DENSITY_ANY, ADAPTIVE_XML_PATH, sdk = 26)
        var (out, id) = ArscPatcher.addFileEntry(arsc, plan.iconType!!, ManifestPatcher.ICON_ENTRY_NAME, plan.iconIndex, variants)
        if (id != plan.iconResId) throw CloneException(CloneException.Kind.PATCH, "icon id mismatch ${Integer.toHexString(id)}")
        if (ad != null) {
            // v1.3.1 S9: append-only — three more entries right after the icon (still above every split's ids).
            fun layer(suffix: String, pngs: Map<String, ByteArray>, index: Int): Int {
                val vs = ArrayList<ArscPatcher.FileVariant>()
                for ((q, png) in pngs) {
                    val path = "res/mc_icon/ic_clone_${suffix}_${q.ifEmpty { "default" }}.png"
                    module.removeInputSource(path)
                    module.add(ByteInputSource(png, path).apply { method = java.util.zip.ZipEntry.STORED })
                    vs += ArscPatcher.FileVariant(densities[q] ?: 0, path)
                }
                if (vs.none { it.density == 0 }) vs += ArscPatcher.FileVariant(0, vs.maxByOrNull { it.density }!!.path)
                val (o2, lid) = ArscPatcher.addFileEntry(out, plan.iconType!!, "${ManifestPatcher.ICON_ENTRY_NAME}_$suffix", index, vs)
                out = o2
                return lid
            }
            val fg = layer("fg", ad.foreground, plan.iconIndex + 1)
            val bg = layer("bg", ad.background, plan.iconIndex + 2)
            val mono = ad.monochrome?.let { layer("mono", it, plan.iconIndex + 3) }
            val xml = AdaptiveIconXml.build(bg, fg, mono)
            module.removeInputSource(ADAPTIVE_XML_PATH)
            module.add(ByteInputSource(xml, ADAPTIVE_XML_PATH))
        }
        return out
    }

    private fun readEntry(f: File, name: String): ByteArray? = runCatching {
        java.util.zip.ZipFile(f).use { z -> z.getEntry(name)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
    }.getOrNull()

    /** v1.9.7 which entries to scan for an embedded signing-cert fingerprint: code/data, not media or the signature files. */
    private fun scanForSig(alias: String): Boolean {
        if (alias.startsWith("META-INF/")) return false // the signature itself; never touch it
        val a = alias.lowercase()
        val skip = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".ico", ".svg",
            ".mp3", ".mp4", ".ogg", ".oga", ".wav", ".m4a", ".aac", ".opus", ".flac", ".webm", ".mkv",
            ".ttf", ".otf", ".woff", ".woff2", ".zip", ".jar")
        if (skip.any { a.endsWith(it) }) return false
        return a.endsWith(".so") || a.endsWith(".dex") || a == "resources.arsc" ||
            a.startsWith("assets/") || a.startsWith("lib/") || a.startsWith("res/") || !a.contains('/')
    }

    private fun readSource(module: ApkModule, name: String): ByteArray =
        module.getInputSource(name)!!.openStream().use { it.readBytes() }

    private fun replaceSource(module: ApkModule, name: String, bytes: ByteArray, method: Int) {
        module.removeInputSource(name)
        module.add(ByteInputSource(bytes, name).apply { this.method = method })
    }

    private fun dexNames(module: ApkModule): List<String> =
        module.zipEntryMap.listInputSources().map { it.alias }.filter { DEX_NAME.matches(it) }

    companion object {
        /** Read-only source analysis (manifests, compat scan, dex string scan). Shared by [plan] and v1.5.0 #73 [preview]. */
        internal fun analyse(ordered: List<File>, baseArsc: ByteArray?, newPackage: String, deep: Boolean, dexAuth: Boolean, lapP: (String) -> Unit): SourceAnalysis.Result {
            // 1) authorities declared by every manifest; <queries> packages of the base
            var oldPkg: String? = null
            val authorities = LinkedHashSet<String>()
            val queries = HashSet<String>()
            val components = HashSet<String>()
            for (f in ordered) {
                val m = SafeApk.load(f)
                try {
                    m.setLoadDefaultFramework(false)
                    val pkg = m.androidManifest?.packageName ?: continue
                    if (oldPkg == null) oldPkg = pkg
                    val mp = ManifestPatcher(pkg, newPackage, emptyMap(), baseArsc)
                    authorities += mp.declaredAuthorities(m)
                    components += mp.componentNames(m)
                    m.androidManifest?.manifestElement?.listElements("queries")?.forEach { q ->
                        q.listElements("package").forEach { p -> p.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString?.let { queries += it } }
                    }
                } finally { runCatching { m.close() } }
            }
            val pkg = oldPkg ?: throw CloneException(CloneException.Kind.PARSE, "No package name found")
            lapP("analyse manifests")

            // 2) deep rewrite allowed? Never for apps that the compat scanner routes to the Sandbox.
            val blocking = if (deep) {
                val risks = runCatching { CompatScanner.scan(ordered).risks }.getOrDefault(emptySet())
                risks.filter { it == CompatScanner.Risk.ANTI_TAMPER || it == CompatScanner.Risk.BANKING || it == CompatScanner.Risk.INTEGRITY || it == CompatScanner.Risk.LICENSING }
            } else emptyList()
            lapP("compatibility scan")

            // 3) scan dex strings, one file at a time (small facts only)
            val scans = ArrayList<DeepRewrite.DexScan>()
            val classNames = HashSet<String>()
            var bare = 0
            var modernFp = false
            val scanLog = ArrayList<String>()
            val needScan = (deep && blocking.isEmpty()) || (dexAuth && authorities.isNotEmpty())
            if (needScan) for (f in ordered) {
                java.util.zip.ZipFile(f).use { z ->
                    val names = z.entries().asSequence().map { it.name }.filter { DEX_NAME.matches(it) }.toList()
                    for (n in names) {
                        val bytes = z.getInputStream(z.getEntry(n)).use { it.readBytes() }
                        val r = DeepRewrite.scan(f, n, bytes, pkg, authorities) ?: continue
                        if (r.version >= "041") scanLog += "skip: $n dex container format ${r.version}"
                        bare += r.barePackageRefs
                        if (r.modernFileProvider) modernFp = true
                        classNames += r.classNames
                        if (r.entries.isNotEmpty()) scans += r
                    }
                }
            }
            lapP("dex scan")
            // v1.7.1: names the manifest declares (incl. activity-aliases, which are not classes) stay as they are
            classNames += components.filter { it.startsWith("$pkg.") }
            return SourceAnalysis.Result(pkg, authorities, queries, blocking.map { it.name }, scans, classNames, bare, modernFp, scanLog)
        }

        private val DEX_NAME = Regex("classes\\d*\\.dex")
        const val ADAPTIVE_XML_PATH = "res/mc_icon/ic_clone_adaptive.xml"
    }

    private fun stripSignatures(module: ApkModule) {
        module.setApkSignatureBlock(null)
        val sigFiles = module.zipEntryMap.listInputSources().map { it.alias }.filter { n ->
            val u = n.uppercase()
            u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".DSA") ||
                u.endsWith(".EC") || u == "META-INF/MANIFEST.MF") || n == "stamp-cert-sha256"
        }
        sigFiles.forEach { module.removeInputSource(it) }
    }
}
