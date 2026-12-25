package com.milad.micloner.engine

import java.io.File

/** Launcher densities we generate PNGs for. Key = resource qualifier, value = icon size in px. */
val ICON_DENSITIES: Map<String, Int> = linkedMapOf(
    "mdpi" to 48,
    "hdpi" to 72,
    "xhdpi" to 96,
    "xxhdpi" to 144,
    "xxxhdpi" to 192,
)

/** A replacement launcher icon: one PNG per density qualifier (see [ICON_DENSITIES]). */
class IconPngs(val byQualifier: Map<String, ByteArray>, val adaptive: AdaptiveIconPngs? = null) {
    init { require(byQualifier.isNotEmpty()) { "icon needs at least one density" } }
}

/** Launcher icon layer sizes (108 dp) in px per density qualifier. */
val ADAPTIVE_LAYER_PX: Map<String, Int> = linkedMapOf("mdpi" to 108, "hdpi" to 162, "xhdpi" to 216, "xxhdpi" to 324, "xxxhdpi" to 432)

/**
 * v1.3.1 (research/09 S9): adaptive icon layers (108 dp, PNG per density). Written as appended drawable entries plus an
 * `anydpi-v26` variant of the icon entry pointing to an `<adaptive-icon>` XML; the flat PNGs stay for API < 26.
 * [monochrome] (themed icons, API 33+) is optional.
 */
class AdaptiveIconPngs(val foreground: Map<String, ByteArray>, val background: Map<String, ByteArray>, val monochrome: Map<String, ByteArray>?) {
    init { require(foreground.isNotEmpty() && background.isNotEmpty()) }
}

/** Manifest-level switches applied to the base APK of a clone. `null` = keep original. */
data class ManifestTweaks(
    /** v1.4.0 component editor (#26): absolute class names set android:enabled=false at build time. */
    val disabledComponents: Set<String> = emptySet(),
    val disableBackup: Boolean = false,
    val stripDebuggable: Boolean = true,
    val excludeFromRecents: Boolean = false,
    /** android:screenOrientation value for every activity, e.g. 1 = portrait, 0 = landscape, 4 = sensor. */
    val forceOrientation: Int? = null,
    /** android:resizeableActivity on <application>. */
    val resizeable: Boolean? = null,
    /**
     * Lock mode: the clone's launcher entries lose android.intent.category.LAUNCHER (replaced by
     * [LOCKED_CATEGORY]) and are marked exported, so only Mi Cloner's lock gate starts them.
     */
    val hideLauncher: Boolean = false,
    /** v1.3 link handling: [LINKS_KEEP], [LINKS_STRIP_VERIFIED] (verified https App Links) or [LINKS_STRIP_ALL]. */
    val linkMode: Int = LINKS_KEEP,
    // ---- v1.3 clone options (research/08 §2.1); defaults = keep the original ----
    /** false → remove SEND / SEND_MULTIPLE actions (+ chooser_target_service meta-data). */
    val shareTargets: Boolean = true,
    /** false → remove PROCESS_TEXT actions (text-selection menu). */
    val processText: Boolean = true,
    /** false → remove static app shortcuts (meta-data android.app.shortcuts). */
    val staticShortcuts: Boolean = true,
    /** false → android:enabled=false on app-widget receivers (kept, not deleted). */
    val widgets: Boolean = true,
    /** false → android:enabled=false on Quick Settings tile services. */
    val qsTiles: Boolean = true,
    val autoRemoveFromRecents: Boolean = false,
    /** exported=false on components other apps don't need (launcher, links, permission-guarded, widgets exempt). */
    val privateComponents: Boolean = false,
    /** v1.7.2 (App Cloner "Single process"): every component runs in the app's main process (android:process removed). */
    val singleProcess: Boolean = false,
    /** v1.7.2 (App Cloner "Optional dependencies"): uses-library / uses-feature become required=false. */
    val optionalDeps: Boolean = false,
    /** v1.7.2: replaces the Google Maps API key meta-data value (null = keep). */
    val mapsApiKey: String? = null,
    /** v1.7.7 "Remove ads": activities / services / receivers of ad SDKs ([AdRules]) get android:enabled=false (providers kept). */
    val removeAdComponents: Boolean = false,
    /** v1.7.2 (App Cloner "Local activities"): res/xml `targetPackage` names the clone also in Loader / manifest-only clones. */
    val localActivities: Boolean = false,
    /** usesCleartextTraffic=false (skipped when the app ships a network security config). */
    val blockCleartext: Boolean = false,
    /** Official "collection off" meta-data switches of Firebase / Google Analytics / Crashlytics / Perf / Facebook. */
    val analyticsOff: Boolean = false,
    /** hasFragileUserData=true (uninstall dialog offers to keep data). */
    val keepDataOnUninstall: Boolean = false,
    /** requestLegacyExternalStorage=false (part of "no shared storage"). */
    val noLegacyStorage: Boolean = false,
    // ---- v1.3.1 "Version & SDK" quick edit (Apktool M style); null = keep the original ----
    /** android:versionName (all APKs). */
    val versionName: String? = null,
    /** android:versionCode (all APKs: Android requires base + splits to match). versionCodeMajor is kept. */
    val versionCode: Int? = null,
    /** uses-sdk minSdkVersion (base). */
    val minSdk: Int? = null,
    /** uses-sdk targetSdkVersion (base). */
    val targetSdk: Int? = null,
    /** android:installLocation on <manifest>: [INSTALL_LOC_UNSET] removes it, 0 auto, 1 internalOnly, 2 preferExternal. */
    val installLocation: Int? = null,
    /** <application> android:largeHeap. */
    val largeHeap: Boolean? = null,
    /** <application> android:supportsRtl. */
    val supportsRtl: Boolean? = null,
    /** <application> android:extractNativeLibs — only `true` is applied (false needs page-aligned stored libs). */
    val extractNativeLibs: Boolean? = null,
    // ---- v2.5.0 App Cloner manifest options (all off/keep by default) ----
    /** android:showWhenLocked="true" on launcher activities (API 27+). */
    val showWhenLocked: Boolean = false,
    /** android:supportsPictureInPicture="true" + resizeableActivity="true" on launcher activities. */
    val pictureInPicture: Boolean = false,
    /** Add LEANBACK_LAUNCHER category + optional leanback/touchscreen uses-feature for Android TV. */
    val tvMode: Boolean = false,
    /** Soft keyboard mode for activities: "" (keep), "resize", "pan", or "hidden". */
    val softInputMode: String = "",
    /** Declare REQUEST_IGNORE_BATTERY_OPTIMIZATIONS so the clone can request exemption without Shizuku. */
    val askBatteryUnrestricted: Boolean = false,
    /** Developer option: set android:debuggable="true" (overrides stripDebuggable). */
    val makeDebuggable: Boolean = false,
    /** <application> android:forceDarkAllowed="true" (API 29+ View-based apps). */
    val forceDark: Boolean = false,
    // v2.8.0 manifest options
    /** #10 disable Sentry auto-init / tracing / ANR reporting via manifest meta-data. */
    val disableSentry: Boolean = false,
    /** #13 OR orientation|screenSize|keyboardHidden|screenLayout|smallestScreenSize onto activities. */
    val noRelayoutOnRotate: Boolean = false,
    /** #21 inject network_security_config.xml trusting system + user CA certificates. */
    val trustUserCa: Boolean = false,
) {
    companion object {
        const val LOCKED_CATEGORY = "com.milad.micloner.category.LOCKED"
        const val LINKS_KEEP = 0
        const val LINKS_STRIP_VERIFIED = 1
        const val LINKS_STRIP_ALL = 2
        const val INSTALL_LOC_UNSET = -1
    }
}

data class CloneRequest(
    /** Base APK first, then any split APKs. */
    val sourceApks: List<File>,
    val newPackage: String,
    val label: String? = null,
    val icon: IconPngs? = null,
    val removePermissions: Set<String> = emptySet(),
    val tweaks: ManifestTweaks = ManifestTweaks(),
    /** Inject Mi Cloner's data export/import helper (API 28+ devices). */
    val dataStub: DataStubSpec? = null,
    /** Rewrite provider authorities that the app hard-codes in its dex (research/06 §4). */
    val patchDexAuthorities: Boolean = true,
    /** On device: true when a content provider authority already exists (PackageManager.resolveContentProvider). */
    val authorityTaken: (String) -> Boolean = { false },
    /**
     * v1.3 compatible package names: same-length candidates in order of preference (already filtered against
     * installed and recorded packages). The engine picks the first that is not queried by the app and keeps
     * every dex string table sorted; [newPackage] must equal the first candidate. Empty = use [newPackage].
     */
    val packageCandidates: List<String> = emptyList(),
    /** v1.3 classified rewrite of package-derived strings in dex / res/xml / manifest (research/07 A.5). */
    val deepRewrite: Boolean = false,
    /** Runs a full dex string-pool rewrite (in → out with old→new strings). null = in this process. */
    val fullDexRewriter: ((File, File, Map<String, String>) -> Unit)? = null,
    /** true when an installed package has this name (sibling apps like com.whatsapp.w4b are never renamed). */
    val packageExists: (String) -> Boolean = { false },
    /** Aggressive mode: same-length patch of the package inside native libraries (off by default). */
    val patchNativeLibs: Boolean = false,
    /** v1.3 device profile (identity.json) baked into the clone and applied by the stub; needs [dataStub] dex. */
    val identityJson: String? = null,
    /** false = inject the stub (factory + profile) without the data export/import provider. */
    val stubProvider: Boolean = true,
    /** v1.3: extra keys for micloner/stub.properties (ui.secure, ui.keepScreenOn, ui.fullscreen, ui.cutout, start.clearCache, locale). */
    val stubProps: Map<String, String> = emptyMap(),
    /** v1.3: native-library ABIs to leave out (ABIs this phone can't run; computed on the device). */
    val dropAbis: Set<String> = emptySet(),
    /**
     * v1.3.2 self-describing clone (research/10): clone id + clone.json producer, called with the FINAL package name
     * (the engine may pick another compatible candidate). null = no marker (tests / legacy).
     */
    val markerId: String? = null,
    val markerJson: ((String) -> String)? = null,
    val markerIcon: ByteArray? = null,
    /** v1.3.2 fixed keys: the signing key for the FINAL package name (own-key clones). null = the engine's key. */
    val signingKeyFor: ((String) -> SigningKey)? = null,
    /**
     * v1.4.0 (research/11, Lucky Patcher's "Modify only AndroidManifest.xml"): rename the package in the manifest (+ the
     * byte-exact resources.arsc package field) and nothing else — no dex/res-xml rewrite, no helper stub, no device
     * profile. An alternative compatibility strategy for apps the deep rewrite upsets.
     */
    val manifestOnly: Boolean = false,
    /** v1.4.0: android:sharedUserId handling — [SharedUserIds.REMOVE] (default since 1.0), RENAME (LP "Change sharedUserId"), KEEP. */
    val sharedUserMode: String = SharedUserIds.REMOVE,
    /**
     * v1.7.0 "Repackage – loader" (research/16): the app's dex, res/xml and resource strings stay byte-for-byte; the
     * manifest (package, authorities, permissions) is renamed and a small runtime ([loaderDex], assets/micloner/loader.dex)
     * redirects the names the code still uses at the binder boundary. Needs the helper stub ([dataStub], Android 9+).
     */
    val loaderMode: Boolean = false,
    val loaderDex: ByteArray? = null,
    /** v1.7.7 dex-level "Remove ads" / "Allow screenshots" (research/18). null = off. */
    val codePatch: CodePatchSpec? = null,
    /**
     * v1.8.0 "Bypass signature check": the clone reports the ORIGINAL signing certificate to its own code, so an app
     * that verifies its own signature keeps working after re-signing. Needs the helper stub ([dataStub], Android 9+);
     * the engine reads the original cert from the source APK and bakes it into the helper. Ignored in manifest-only mode.
     */
    val bypassSignature: Boolean = false,
    /**
     * v1.9.0 "Remove PairIP license lock": strip Google Play licensing / stamp (PairIP license tier) components from
     * the base manifest so the app stops redirecting to Google Play. v1.9.5 best-effort VM tier: VM-tier apps
     * (libpairipcore / pairip VM assets) are no longer skipped — the engine keeps the com.pairip.application.Application
     * bootstrap in place (so the VM still restores the app's own code) and still strips the licensing entries + neuters
     * the license code. Enough for a weak VM; a hard VM tier may still crash (needs root + Frida). Works in the full,
     * loader and manifest-only pipelines (manifest edit only; the license-code neuter needs a dex-rewrite pipeline).
     */
    val removePairip: Boolean = false,
    /**
     * v1.9.6 "Bypass root detection": rewrite the app's client-side root detectors (RootBeer + the
     * isRooted/isDeviceRooted/isJailBroken/checkRoot… name sweep) to return false so the clone runs on a rooted phone.
     * Pure dex edit — ignored in manifest-only mode. Does NOT beat server-verified Play Integrity / SafetyNet, strong
     * native (.so) anti-tamper, or server-side re-checks.
     */
    val bypassRoot: Boolean = false,
    /** v2.8.0 #11: client-side Play Integrity neuter (ART-verifier-clean; skipped in manifest-only mode). */
    val disablePlayIntegrity: Boolean = false,
    /**
     * v2.2.0 free bytes where the engine writes (the work dir); checked before the build starts so a full phone gets a
     * clear "needs about X MB" instead of a half-written APK. null = the work dir's usable space; ≤ 0 = unknown (skip).
     */
    val freeBytes: (() -> Long)? = null,
)

/**
 * v1.7.7 dex-level code patches. [rtDex] = micloner-rt.dex (added to the clone when a call site was rewritten).
 * [patcher] rewrites one dex in another process (in → out, plan JSON → stats JSON); null = in this process.
 */
class CodePatchSpec(
    val removeAds: Boolean,
    val allowShots: Boolean,
    val rtDex: ByteArray,
    val patcher: ((File, File, String) -> String)? = null,
    // v2.6.2 runtime patches (all off/empty by default for backwards compatibility)
    val privateClipboard: Boolean = false,
    val spoofAndroidId: Boolean = false,
    val hideDevOptions: Boolean = false,
    val hideVpn: Boolean = false,
    val hideMockLocation: Boolean = false,
    val disableVibration: Boolean = false,
    val blockWakeLocks: Boolean = false,
    val webViewUserAgent: Boolean = false,
    val fakeLocation: Boolean = false,
    // v2.8.0 runtime patches
    val spoofInstaller: Boolean = false,
    val hideAccessibility: Boolean = false,
    val fakeBattery: Boolean = false,
    val fakeOperator: Boolean = false,
    val hideWifiInfo: Boolean = false,
    val fakeTime: Boolean = false,
    val disableLogcat: Boolean = false,
    val hideProxyProps: Boolean = false,
    val disableSentry: Boolean = false,
    val disableAudioFocus: Boolean = false,
    val disableWebJs: Boolean = false,
    val blockPlayStore: Boolean = false,
    /** Key-value entries baked into micloner/rt.properties when the runtime dex is added. */
    val rtProps: Map<String, String> = emptyMap(),
) {
    val any: Boolean get() = removeAds || allowShots || privateClipboard || spoofAndroidId ||
        hideDevOptions || hideVpn || hideMockLocation || disableVibration || blockWakeLocks ||
        webViewUserAgent || fakeLocation ||
        spoofInstaller || hideAccessibility || fakeBattery || fakeOperator || hideWifiInfo ||
        fakeTime || disableLogcat || hideProxyProps || disableSentry || disableAudioFocus ||
        disableWebJs || blockPlayStore
}

enum class CloneStep { PREPARE, PATCH, ICON, WRITE, SIGN, DONE }

sealed interface CloneEvent {
    /**
     * [fraction] is the overall 0…1 position; [until] is where the current [stage] ends (v2.2.0), so the UI can
     * ease forward through a long write/sign instead of sitting still. [apk]/[apkCount] = which APK of the set (1-based).
     */
    data class Progress(
        val step: CloneStep,
        val fraction: Float,
        val detail: String = "",
        val stage: CloneStage? = null,
        val until: Float = fraction,
        val apk: Int = 0,
        val apkCount: Int = 0,
        val bytesTotal: Long = 0L,
    ) : CloneEvent
    data class Finished(val result: CloneResult) : CloneEvent
    data class Failed(val error: CloneException) : CloneEvent
}

data class CloneResult(
    val originalPackage: String,
    val newPackage: String,
    /** Signed APKs ready to install, base first. */
    val apks: List<File>,
    val report: PatchReport,
)

/** What the patcher changed; useful for UI and tests. */
data class PatchReport(
    var classNamesMadeAbsolute: Int = 0,
    var authoritiesRewritten: Int = 0,
    var permissionsRenamed: Int = 0,
    var permissionReferencesRewritten: Int = 0,
    var permissionsRemoved: Int = 0,
    /** v1.4.0: uses-feature entries set to required=false because only removed permissions implied them. */
    var featuresRelaxed: Int = 0,
    var iconReplaced: Boolean = false,
    var labelSet: Boolean = false,
    /** Name of the dex the data helper was added as (null = not injected). */
    var dataStubDex: String? = null,
    var originalComponentFactory: String? = null,
    /** Hard-coded authority → same-length replacement written into the dex and the manifest. */
    var dexAuthorities: Map<String, String> = emptyMap(),
    /** dex strings rewritten (authorities / content:// URIs). */
    var dexStringsPatched: Int = 0,
    /** Hard-coded authorities that could not be rewritten safely (feature may still reach the original app). */
    var dexAuthoritiesSkipped: List<String> = emptyList(),
    /** Code constants equal to the original package name (diagnostics only; not rewritten). */
    var barePackageRefs: Int = 0,
    /** resources.arsc: only the package name field changed (true) / icon entry appended. */
    var iconResId: Int = 0,
    /** v1.3: "compatible" (same length) / "cloneN" / "custom". */
    var packageMode: String = "",
    /** v1.3 deep rewrite outcome: off / in-place / full / aborted: reason / skipped: reason. */
    var deepRewrite: String = "off",
    /** v1.3 per-category counts of package-derived strings found in dex (research/07 A.3 classes). */
    var categories: MutableMap<String, Int> = sortedMapOf(),
    var dexInPlace: Int = 0,
    var dexFull: Int = 0,
    var resXml: MutableList<String> = mutableListOf(),
    var nativeHits: MutableList<String> = mutableListOf(),
    var nativePatched: Int = 0,
    var manifestNamesRenamed: Int = 0,
    var processesRenamed: Int = 0,
    var linkFiltersRemoved: Int = 0,
    var identityProfile: String? = null,
    /** v1.3 clone options applied (research/08 §2.2 diagnostics). */
    var options: MutableMap<String, Int> = sortedMapOf(),
    var cleartextSkippedReason: String? = null,
    var abisDropped: MutableSet<String> = sortedSetOf(),
    var abiBytesSaved: Long = 0,
    /** v1.5.0 #80 step → milliseconds (insertion order = pipeline order). */
    val timings: MutableMap<String, Long> = LinkedHashMap(),
    /** v1.6.0 resource-table strings rewritten in place (authorities / package-derived values). */
    var arscStringsRewritten: Int = 0,
    /** v1.6.0 every signed APK re-checked with apksig's verifier before install. */
    var signaturesVerified: Int = 0,
    /** v1.6.0 an older Mi Cloner helper dex found in the source and replaced. */
    var staleStubsRemoved: Int = 0,
    /** v1.7.0 loader mode: names redirected at runtime (authorities + permissions in the map). */
    var loaderMode: Boolean = false,
    var loaderNames: Int = 0,
    /** v1.9.0 "Remove PairIP license lock": "off" / "nothing to remove" / "removed N …" / "skipped: VM tier (…)". */
    var pairip: String = "off",
    /** v1.9.3 license-tier dex fix: number of com.pairip.licensecheck* methods no-op'd so the check never runs. */
    var pairipDexNeutered: Int = 0,
    /** v1.9.6 "Bypass root detection": "off" / "nothing to patch" / "neutralised N …". */
    var rootBypass: String = "off",
    /** v1.9.6 number of client-side root-check methods (RootBeer + name sweep) rewritten to return false. */
    var rootChecksNeutered: Int = 0,
    /** v1.9.7 generic native/self-signature check bypass (fingerprint swap): "off" / "patched N fingerprint(s) …". */
    var nativeSig: String = "off",
    var nativeSigPatched: Int = 0,
    var nativeSigFiles: Int = 0,
    var nativeSigForms: MutableSet<String> = mutableSetOf(),
    /** v1.5.0 #78 the source analysis came from the batch cache (patch once, sign many). */
    var analysisCached: Boolean = false,
    /** v1.7.7 code patches: ad networks found (id → evidence), entry points patched per network, screenshot counts. */
    var adNetworksFound: MutableMap<String, Int> = sortedMapOf(),
    var adPatched: MutableMap<String, Int> = sortedMapOf(),
    var adComponentsDisabled: Int = 0,
    var adHostCalls: Int = 0,
    /** v1.7.8: the app's own ad-wait texts found, call sites routed through the runtime, and sites left. */
    var adWaitTexts: Int = 0,
    var adWaitSites: Int = 0,
    var adWaitLeft: Int = 0,
    var shotSites: Int = 0,
    var shotConstsCleared: Int = 0,
    /** "off" / "applied" / "nothing to patch" / "skipped: reason". */
    var codePatch: String = "off",
    /** what the build was asked for (Diagnostics shows "remove ads: on/off", "screenshot patch: on/off"). */
    var adsAsked: Boolean = false,
    var shotsAsked: Boolean = false,
    var rtDexName: String? = null,
    /** Static check after patching: FLAG_SECURE call sites left, ad entry points left. */
    var shotLeft: Int = 0,
    var adLeft: Int = 0,
    /** v2.6.2: call sites routed through CloneRt for privacy/stealth/behavior/battery/WebView UA options. */
    var runtimePatchCalls: Int = 0,
    /** Human-readable build log for the Diagnostics screen. */
    val log: MutableList<String> = mutableListOf(),
) {
    /** Adds [ms] to [step] (steps repeat once per APK of a split set). */
    fun time(step: String, ms: Long) { timings.merge(step, ms, Long::plus) }

    /** One line, e.g. "analyse 820 ms · dex scan 2.1 s · …". */
    fun timingLine(): String = timings.entries.joinToString(" · ") { (k, v) -> "$k " + if (v >= 1000) String.format(java.util.Locale.US, "%.1f s", v / 1000.0) else "$v ms" }

    /** Compact per-clone diagnostics block (A.7 #1). */
    fun summary(): String = buildString {
        append("package mode: ").append(packageMode.ifEmpty { "-" }).append('\n')
        append("deep rewrite: ").append(deepRewrite).append(" (dex in place ").append(dexInPlace).append(", full ").append(dexFull).append(")\n")
        append("dex categories: ").append(if (categories.isEmpty()) "none" else categories.entries.joinToString { "${it.key}=${it.value}" }).append('\n')
        append("authorities: manifest ").append(authoritiesRewritten).append(", dex strings ").append(dexStringsPatched)
            .append(if (dexAuthoritiesSkipped.isNotEmpty()) ", skipped ${dexAuthoritiesSkipped.size}" else "").append('\n')
        append("manifest: names renamed ").append(manifestNamesRenamed).append(", processes ").append(processesRenamed)
            .append(", link filters removed ").append(linkFiltersRemoved).append('\n')
        append("resource strings: ").append(arscStringsRewritten).append(", signatures verified: ").append(signaturesVerified).append('\n')
        append("res/xml: ").append(if (resXml.isEmpty()) "none" else resXml.joinToString("; ")).append('\n')
        append(".so: ").append(if (nativeHits.isEmpty()) "none" else nativeHits.joinToString("; ")).append(if (nativePatched > 0) " (patched $nativePatched)" else "").append('\n')
        if (loaderMode) append("loader: ").append(loaderNames).append(" name(s) redirected at runtime\n")
        if (pairip != "off") append("pairip: ").append(pairip).append('\n')
        if (rootBypass != "off") append("root bypass: ").append(rootBypass).append('\n')
        if (nativeSig != "off") append("native signature: ").append(nativeSig).append('\n')
        append("device profile: ").append(identityProfile ?: "real device").append('\n')
        if (codePatch != "off") {
            append("code patches: ").append(codePatch).append('\n')
            append("remove ads: ").append(if (!adsAsked) "off" else if (codePatch == "applied" || codePatch == "nothing to patch") "applied" else "NOT applied")
                .append("; screenshot patch: ").append(if (!shotsAsked) "off" else if (codePatch == "applied" || codePatch == "nothing to patch") "applied ($shotSites sites)" else "NOT applied").append('\n')
            append("ads: networks ").append(if (adNetworksFound.isEmpty()) "none" else adNetworksFound.keys.joinToString { AdRules.BY_ID[it]?.name ?: it })
                .append("; patched per network ").append(if (adPatched.isEmpty()) "0" else adPatched.entries.joinToString { "${AdRules.BY_ID[it.key]?.name ?: it.key} ${it.value}" })
                .append("; components off ").append(adComponentsDisabled).append("; host checks ").append(adHostCalls)
                .append(if (adLeft > 0) "; NOT patched $adLeft" else "").append('\n')
            if (adWaitTexts > 0) append("ad-wait box/dialog: texts ").append(adWaitTexts).append(", call sites ").append(adWaitSites)
                .append(if (adWaitLeft > 0) ", left $adWaitLeft" else ", none left").append('\n')
            append("screenshots: call sites ").append(shotSites).append(", constants cleared ").append(shotConstsCleared)
                .append(if (shotLeft > 0) ", left $shotLeft (runtime fallback)" else ", none left").append('\n')
        }
        append("options: ").append(if (options.isEmpty()) "none" else options.entries.joinToString { "${it.key}=${it.value}" })
            .append(cleartextSkippedReason?.let { "; cleartext skipped: $it" } ?: "")
            .append(if (abisDropped.isNotEmpty()) "; ABIs dropped ${abisDropped.joinToString()} (${abiBytesSaved / 1024} KB)" else "").append('\n')
    }
}

/** Version of the cloning method; clones built with an older one are offered a data-preserving rebuild. */
const val ENGINE_VERSION = 7

/** Clones built with an engine older than this are offered a rebuild (1.2.1 fixed the table corruption). */
const val ENGINE_REBUILD_BELOW = 2

class CloneException(
    val kind: Kind,
    message: String,
    cause: Throwable? = null,
    /** v2.2.0 [Kind.STORAGE]: bytes the build needs and bytes that were free (0 = unknown). */
    val needBytes: Long = 0L,
    val freeBytes: Long = 0L,
) : Exception(message, cause) {
    /** v2.2.0: [STORAGE] (disk full / not enough free space) and [MEMORY] (out of memory) split out of [IO]. */
    enum class Kind { BAD_INPUT, PARSE, PATCH, SIGN, IO, CANCELLED, STORAGE, MEMORY }
}

object PackageNames {
    private val SEGMENT = Regex("[A-Za-z][A-Za-z0-9_]*")

    fun isValid(name: String): Boolean {
        val parts = name.split('.')
        return parts.size >= 2 && parts.all { SEGMENT.matches(it) } && name.length <= 255
    }

    /** com.foo.bar + 2 -> com.foo.bar.clone2 */
    fun cloneName(original: String, index: Int): String = "$original.clone$index"
}
