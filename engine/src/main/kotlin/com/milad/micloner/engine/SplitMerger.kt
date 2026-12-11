package com.milad.micloner.engine

import com.reandroid.apk.ApkBundle
import com.reandroid.apk.ApkModule
import com.reandroid.app.AndroidManifest
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import java.io.File

/**
 * v1.9.2 "Merge splits into one APK" (AntiSplit).
 *
 * Apps shipped as a split set (base.apk + split_config.*) that carry Play protection or Play Core often run for a few
 * seconds and then die: Play Core's missing-splits guard and PairIP's integrity init check that the installed split set
 * matches what the base declares. A clone installed as a renamed split set no longer matches, so it is killed on launch.
 * The by-hand fix users do is: AntiSplit the `.apks` into a single APK, then kill the signature and strip the manifest.
 * This reproduces the AntiSplit step inside the engine.
 *
 * It uses REAndroid's ARSCLib (the same library AntiSplit-M and APKEditor are built on, already a dependency of the
 * engine): [ApkBundle.mergeModules] folds every split's dex, resources, assets and native libs into the base module.
 * The merged manifest then has the split markers removed (`requiredSplitTypes`, `splitTypes`, `isSplitRequired`, the
 * `com.android.vending.*` / `com.android.stamp.*` / `com.android.dynamic.apk.fused.modules` meta-data), so the single
 * APK no longer advertises splits it does not have. The result is one unsigned APK; the normal clone pipeline then
 * renames, de-licenses, and re-signs it.
 *
 * Adapted from AntiSplit-M (com.reandroid.Merger) and APKEditor (com.reandroid.apkeditor.merge.Merger), Apache-2.0.
 */
object SplitMerger {

    private const val ID_NAME = ManifestPatcher.ID_NAME

    private val SPLIT_META_PREFIXES = listOf("com.android.vending.", "com.android.stamp.")
    private const val FUSED_MODULES = "com.android.dynamic.apk.fused.modules"

    /**
     * Merge [apks] (base first, then its splits) into a single unsigned APK written under [outDir], and return it.
     * A single input APK is returned unchanged. Throws on a merge failure; the caller falls back to the split set.
     */
    fun merge(apks: List<File>, outDir: File, log: (String) -> Unit = {}): File {
        if (apks.size <= 1) return apks.first()
        outDir.mkdirs()
        // ApkBundle loads every *.apk in a directory, so stage the inputs in a clean dir of their own.
        val inDir = File(outDir, "in").apply { deleteRecursively(); mkdirs() }
        apks.forEachIndexed { i, f ->
            val name = if (i == 0) "base.apk" else (f.nameWithoutExtension.ifBlank { "split$i" } + "_$i.apk")
            f.copyTo(File(inDir, name), overwrite = true)
        }
        val out = File(outDir, "merged.apk")
        ApkBundle().use { bundle ->
            bundle.loadApkDirectory(inDir)
            log("merge: ${bundle.apkModuleList.size} module(s)")
            val merged: ApkModule = bundle.mergeModules(false)
            merged.use { m ->
                restoreNativeLibraries(m, bundle, log)
                if (m.hasAndroidManifest()) sanitizeManifest(m.androidManifest, log)
                // extractNativeLibs=true: the merged APK's .so files are extracted at install, so their compression
                // in the merged zip does not matter (a false value would require them uncompressed and page-aligned).
                runCatching { m.setExtractNativeLibs(true) }
                runCatching { m.refreshTable() }
                runCatching { m.refreshManifest() }
                m.writeApk(out)
            }
        }
        log("merge: wrote ${out.name} (${out.length() / 1024} KB)")
        return out
    }

    /** Defensive: carry over any .so a split held that the merge did not copy into the base. */
    private fun restoreNativeLibraries(merged: ApkModule, bundle: ApkBundle, log: (String) -> Unit) {
        var restored = 0
        for (module in bundle.apkModuleList) {
            val libs = try { module.listNativeLibraryFiles() } catch (e: Throwable) { continue }
            for (source in libs) {
                val alias = source.alias
                if (merged.zipEntryMap.contains(alias)) continue
                merged.zipEntryMap.add(source)
                restored++
            }
        }
        if (restored > 0) log("merge: restored $restored native library file(s)")
    }

    /** Strip split markers so the single APK no longer claims to need splits. */
    private fun sanitizeManifest(manifest: AndroidManifestBlock, log: (String) -> Unit) {
        val root = manifest.manifestElement
        val app = manifest.applicationElement
        for (id in intArrayOf(AndroidManifest.ID_requiredSplitTypes, AndroidManifest.ID_splitTypes, AndroidManifest.ID_isSplitRequired)) {
            if (id == 0) continue
            runCatching { root?.removeAttributesWithId(id) }
            runCatching { app?.removeAttributesWithId(id) }
        }
        for (name in listOf(AndroidManifest.NAME_requiredSplitTypes, AndroidManifest.NAME_splitTypes, AndroidManifest.NAME_isSplitRequired)) {
            if (name == null) continue
            runCatching { root?.removeAttributesWithName(name) }
            runCatching { app?.removeAttributesWithName(name) }
        }
        var removed = 0
        if (app != null) for (el in app.recursiveElements().asSequence().toList()) {
            if (el.name != "meta-data") continue
            val nm = el.searchAttributeByResourceId(ID_NAME)?.valueAsString ?: continue
            val hit = nm == FUSED_MODULES || SPLIT_META_PREFIXES.any { nm.startsWith(it) }
            if (hit && runCatching { el.removeSelf() }.isSuccess) removed++
        }
        if (removed > 0) log("merge: removed $removed split meta-data entr(ies)")
        runCatching { manifest.refresh() }
    }
}
