package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import java.io.File
import java.util.zip.ZipFile

/**
 * v1.9.0 "Remove PairIP license lock".
 *
 * Google Play's Automatic Integrity Protection (PairIP) ships in roughly two tiers:
 *  - **License tier** — only the Play licensing / stamp manifest entries (`com.pairip.licensecheck.*` activity /
 *    provider / receiver, the `com.android.vending.CHECK_LICENSE` permission, the `com.android.stamp.*` /
 *    `com.android.vending.derived.apk.id` meta-data). The app's real code is intact. Deleting these manifest entries
 *    stops the "open with Google Play / this app wasn't installed from Play" redirect, and the app runs normally. This
 *    is the manifest edit users do by hand, and it is safe.
 *  - **VM tier** — the app's methods are stripped from the dex and restored at runtime by `com.pairip.VMRunner`
 *    (`libpairipcore.so`, encrypted `assets/`), with `android:name="com.pairip.application.Application"` bootstrapping
 *    it before any app code. Here removing the PairIP entries crashes the app (ClassNotFound / SIGSEGV), because its
 *    own code never gets decrypted. No on-device, no-root tool can beat this tier (it needs root + a Frida runtime dump).
 *
 * So this is **tier-aware**: [scan] classifies the app, and the engine only calls [removeTier1] on the license tier.
 * A VM-tier app is detected and left untouched, with a clear reason in the report, instead of producing a clone that
 * crashes on launch.
 *
 * v1.9.1: VM tier is decided ONLY by the native runtime actually shipping (`libpairipcore.so` or encrypted pairip VM
 * assets). The `com.pairip.application.Application` app class by itself does not make an app VM tier — plenty of apps
 * set it just to bootstrap the Play license check while keeping their real code, and they run once the license manifest
 * entries are removed. Earlier builds skipped those apps (treating the app class as VM tier), which is the bug this fixes.
 */
object PairipRemoval {
    const val CORE_LIB = "libpairipcore.so"
    private const val VM_APP_CLASS_PREFIX = "com.pairip"
    private const val CHECK_LICENSE = "com.android.vending.CHECK_LICENSE"
    private const val DERIVED_APK_ID = "com.android.vending.derived.apk.id"
    private const val STAMP_PREFIX = "com.android.stamp"
    // v1.9.1: Play-delivery meta-data that a sideloaded / cloned package no longer needs. Users strip these by hand
    // together with the licensing entries; leaving them can keep the "install from Play" integrity path alive.
    private const val VENDING_SPLITS = "com.android.vending.splits"
    private const val FUSED_MODULES = "com.android.dynamic.apk.fused.modules"

    private val COMPONENTS = setOf("activity", "activity-alias", "service", "receiver", "provider")

    /** meta-data names that the license-tier strip removes from the base manifest. */
    private fun isLicenseMeta(nm: String): Boolean =
        nm == DERIVED_APK_ID || nm.startsWith(STAMP_PREFIX) || nm == VENDING_SPLITS || nm == FUSED_MODULES

    /** What the base manifest says about PairIP / Play licensing. */
    data class Signals(
        val pairipComponents: Int,
        val checkLicensePerm: Boolean,
        val stampMeta: Int,
        /** `android:name` of <application> is a com.pairip.* class → the VM bootstrap (strong VM-tier signal). */
        val appClassIsPairip: Boolean,
    ) {
        val anyLicense: Boolean get() = pairipComponents > 0 || checkLicensePerm || stampMeta > 0 || appClassIsPairip
    }

    /** Overall classification across the whole APK set (base + splits). */
    data class Scan(
        /** Any PairIP / Play-licensing marker at all. */
        val present: Boolean,
        /** Has the native VM tier (libpairipcore / pairip VM assets / com.pairip.application.Application). */
        val vmTier: Boolean,
        val reason: String,
    )

    fun manifestSignals(manifest: AndroidManifestBlock): Signals {
        val app = manifest.applicationElement
        val appClass = app?.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString
        var comps = 0
        var stamp = 0
        if (app != null) for (el in app.recursiveElements().asSequence().toList()) {
            val nm = el.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString ?: continue
            when (el.name) {
                in COMPONENTS -> if (nm.startsWith("com.pairip")) comps++
                "meta-data" -> if (isLicenseMeta(nm)) stamp++
            }
        }
        val checkLic = manifest.manifestElement?.listElements("uses-permission")?.any {
            it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == CHECK_LICENSE
        } ?: false
        return Signals(comps, checkLic, stamp, appClass != null && appClass.startsWith(VM_APP_CLASS_PREFIX))
    }

    /** Classify the app. Reads native libs / assets from every APK and the license markers from the base manifest. */
    fun scan(apks: List<File>): Scan {
        var hasCore = false
        var hasVmAssets = false
        for (f in apks) runCatching {
            ZipFile(f).use { z ->
                val e = z.entries()
                while (e.hasMoreElements()) {
                    val n = e.nextElement().name
                    if (n.startsWith("lib/") && n.endsWith("/$CORE_LIB")) hasCore = true
                    else if (n.startsWith("assets/") && n.substringAfterLast('/').startsWith("pairip")) hasVmAssets = true
                }
            }
        }
        val sig = apks.firstNotNullOfOrNull { f ->
            runCatching {
                SafeApk.load(f).use { m ->
                    m.setLoadDefaultFramework(false)
                    m.androidManifest?.takeIf { !it.isSplit }?.let { manifestSignals(it) }
                }
            }.getOrNull()
        } ?: Signals(0, false, 0, false)

        val present = hasCore || hasVmAssets || sig.anyLicense
        // v1.9.1: VM tier means the dex is actually encrypted and restored at runtime — that only happens when the
        // native runtime ships, i.e. libpairipcore.so or the encrypted pairip VM assets are present. The
        // `com.pairip.application.Application` class alone is NOT proof of VM tier: many apps set it just to bootstrap
        // the license check while their real code stays intact, and those run fine once the license manifest entries
        // are stripped (verified against real apps). Gating the strip on the app class made us skip removable apps.
        val vmTier = hasCore || hasVmAssets
        val reason = buildList {
            if (hasCore) add(CORE_LIB)
            if (hasVmAssets) add("pairip VM assets")
            if (sig.appClassIsPairip) add("com.pairip.application.Application")
            if (sig.pairipComponents > 0) add("${sig.pairipComponents} pairip component(s)")
            if (sig.checkLicensePerm) add("CHECK_LICENSE")
            if (sig.stampMeta > 0) add("Play stamp")
        }.joinToString().ifEmpty { "no PairIP markers" }
        return Scan(present, vmTier, reason)
    }

    /**
     * License-tier removal on the base manifest: delete every `com.pairip.*` component, the
     * `com.android.vending.CHECK_LICENSE` permission, the Play stamp / derived-apk-id meta-data and the Play-delivery
     * split meta-data (`com.android.vending.splits`, `com.android.dynamic.apk.fused.modules`). The <application
     * android:name> is left as-is: when the app class is `com.pairip.application.Application` but the native VM runtime
     * is absent, the app still runs once these entries are gone (this matches the by-hand manifest edit). Returns the
     * number of manifest entries removed.
     */
    fun removeTier1(manifest: AndroidManifestBlock, report: PatchReport): Int {
        var removed = 0
        manifest.applicationElement?.let { app ->
            for (el in app.recursiveElements().asSequence().toList()) {
                if (el.parentElement == null) continue
                val nm = el.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString ?: continue
                val hit = when (el.name) {
                    in COMPONENTS -> nm.startsWith("com.pairip")
                    "meta-data" -> isLicenseMeta(nm)
                    else -> false
                }
                if (hit && runCatching { el.removeSelf() }.isSuccess) removed++
            }
        }
        manifest.manifestElement?.let { root ->
            for (el in root.listElements("uses-permission").toList()) {
                if (el.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == CHECK_LICENSE &&
                    runCatching { el.removeSelf() }.isSuccess) removed++
            }
        }
        if (removed > 0) report.options.merge("pairipRemoved", removed, Int::plus)
        return removed
    }
}
