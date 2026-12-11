package com.milad.micloner.engine

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume
import org.junit.Test
import java.io.File

/**
 * v1.7.0 corpus run (research/15): every app of CORPUS_LIST through the whole clone pipeline with several option mixes.
 * Not part of :engine:test (env-driven). CORPUS_LIST lines: `id<TAB>file[,file…]` (a .apk, a bundle, or base + splits).
 * Writes OUT_DIR/<id>/<mix>/{base.apk,split_N.apk,report.txt} and appends one JSON line per clone to OUT_DIR/results.jsonl.
 * MIXES (comma list) limits the mixes; SHARD=k/n runs every n-th app starting at k.
 */
class CorpusHarness {
    private val list = System.getenv("CORPUS_LIST")?.let(::File)
    private val out = System.getenv("OUT_DIR")?.let(::File)

    private fun esc(s: String?) = (s ?: "").replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\t", " ")

    @Test
    fun run() = runBlocking {
        Assume.assumeTrue(list != null && list.isFile && out != null)
        out!!.mkdirs()
        val mixesWanted = System.getenv("MIXES")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()?.takeIf { it.isNotEmpty() }
        val (shardK, shardN) = (System.getenv("SHARD") ?: "0/1").split('/').let { it[0].toInt() to it[1].toInt() }
        val stub = System.getProperty("stubDex")?.let(::File)?.takeIf { it.isFile }?.readBytes()
        val loaderDex = System.getProperty("loaderDex")?.let(::File)?.takeIf { it.isFile }?.readBytes()
        val rtDex = System.getProperty("rtDex")?.let(::File)?.takeIf { it.isFile }?.readBytes()
        val catalog = System.getProperty("devicesJson")?.let(::File)?.takeIf { it.isFile }?.let { DeviceCatalog.parse(it.readText()) }
        val results = File(out, "results.jsonl")
        val lines = list!!.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        for ((idx, line) in lines.withIndex()) {
            if (idx % shardN != shardK) continue
            val (id, files) = line.split('\t').let { it[0] to it[1].split(',').map(::File) }
            val appDir = File(out, id)
            // open bundles like the app does (BundleReader), arm64 phone
            val apks: List<File> = try {
                if (files.size == 1 && !files[0].name.endsWith(".apk")) {
                    val o = BundleReader.open(files[0], File(appDir, "_in"), listOf("arm64-v8a", "armeabi-v7a", "armeabi"), 34)
                    listOf(o.base) + o.splits
                } else files
            } catch (t: Throwable) {
                results.appendText("{\"app\":\"$id\",\"mix\":\"open\",\"ok\":false,\"error\":\"${esc(t.javaClass.simpleName + ": " + t.message)}\"}\n")
                continue
            }
            val info = runCatching { ApkReader.read(apks.first { runCatching { !ApkReader.read(it).isSplit }.getOrDefault(false) }) }.getOrNull()
            if (info == null) { results.appendText("{\"app\":\"$id\",\"mix\":\"read\",\"ok\":false,\"error\":\"no base manifest\"}\n"); continue }
            val pkg = info.packageName
            val cands = CompatPackageName.candidates(pkg)
            val iconPngs = icon(adaptive = false)
            val iconAdaptive = icon(adaptive = true)
            val ident = catalog?.let { c -> runCatching { IdentityGenerator.generateUnique(c, c.brands.first(), null, "15", "AP3A.240905.015", emptyList()).toJson() }.getOrNull() }
            val spec = stub?.let { DataStubSpec(it, "com.milad.micloner", "12d350eaabfcfce05781e2bda09ee5d9950d2cdf785f2388db6c321fb47baa8b") }
            val dangerous = info.usesPermissions.filter { it in DANGEROUS }.toSet()
            val mixes = linkedMapOf<String, List<CloneRequest>>()
            fun base(newPkg: String, c: List<String> = emptyList()) = CloneRequest(apks, newPkg, packageCandidates = c, signingKeyFor = { n -> FixedKeys.forPackage(n) })
            val first = cands.firstOrNull()
            mixes["default"] = listOf(
                (if (first != null) base(first, cands) else base(PackageNames.cloneName(pkg, 1)))
                    .copy(label = "${info.label ?: pkg} Clone", dataStub = spec, deepRewrite = true, markerId = "corpus0001",
                        markerJson = { n -> "{\"cloneId\":\"corpus0001\",\"clonePackage\":\"$n\",\"sourcePackage\":\"$pkg\"}" }),
            )
            mixes["max"] = listOf(
                base(PackageNames.cloneName(pkg, 2)).copy(
                    label = "مای ${info.label ?: "app"} ★ 2", icon = iconAdaptive, dataStub = spec, deepRewrite = true, patchNativeLibs = true,
                    identityJson = ident, stubProps = mapOf("ui.secure" to "true", "ui.keepScreenOn" to "true", "locale" to "fa", "lock.type" to "pin"),
                    removePermissions = dangerous, sharedUserMode = SharedUserIds.RENAME, dropAbis = setOf("x86", "x86_64", "mips"),
                    tweaks = ManifestTweaks(
                        disableBackup = true, excludeFromRecents = true, forceOrientation = 1, resizeable = true, hideLauncher = false,
                        linkMode = ManifestTweaks.LINKS_STRIP_ALL, shareTargets = false, processText = false, staticShortcuts = false,
                        widgets = false, qsTiles = false, autoRemoveFromRecents = true, privateComponents = true, blockCleartext = true,
                        analyticsOff = true, keepDataOnUninstall = true, noLegacyStorage = true, versionName = "9.9.9-mc", versionCode = 999_999,
                        targetSdk = maxOf(info.targetSdk, 30).coerceAtMost(35).takeIf { it != info.targetSdk }, largeHeap = true, supportsRtl = true,
                        extractNativeLibs = true,
                    ),
                ),
            )
            mixes["icon"] = listOf(base(PackageNames.cloneName(pkg, 3)).copy(label = "Icon ${info.label ?: ""}", icon = iconPngs, dataStub = spec, stubProvider = false))
            mixes["perms"] = listOf(base(PackageNames.cloneName(pkg, 4)).copy(label = "Perms", removePermissions = dangerous + setOf("android.permission.INTERNET"), dataStub = spec))
            mixes["manifest"] = listOf(base(PackageNames.cloneName(pkg, 5)).copy(label = "Manifest only", manifestOnly = true, icon = iconPngs))
            if (cands.size >= 4) mixes["batch3"] = (1..3).map { n ->
                base(cands[n], cands.drop(n)).copy(label = "${info.label ?: pkg} $n", dataStub = spec, deepRewrite = true, icon = iconPngs)
            }
            // v1.7.0 Repackage – loader: manifest renamed, code untouched, runtime name mapping
            if (loaderDex != null && spec != null) mixes["loader"] = listOf(
                base(PackageNames.cloneName(pkg, 6)).copy(label = "Loader ${info.label ?: ""}", dataStub = spec, loaderMode = true, loaderDex = loaderDex, icon = iconPngs),
            )
            // v1.7.7 "Remove ads" + "Allow screenshots" (dex-level code patches + helper fallback)
            if (rtDex != null) mixes["ads"] = listOf(
                (if (first != null) base(first, cands) else base(PackageNames.cloneName(pkg, 7))).copy(
                    label = "Ads ${info.label ?: ""}", dataStub = spec, deepRewrite = true, stubProps = mapOf("ui.allowShots" to "1"),
                    tweaks = ManifestTweaks(removeAdComponents = true),
                    codePatch = CodePatchSpec(removeAds = true, allowShots = true, rtDex = rtDex)),
            )
            for ((mix, reqs) in mixes) {
                if (mixesWanted != null && mix !in mixesWanted) continue
                for ((k, req) in reqs.withIndex()) {
                    val tag = if (reqs.size > 1) "$mix-${k + 1}" else mix
                    val dir = File(appDir, tag).apply { deleteRecursively(); mkdirs() }
                    val t0 = System.currentTimeMillis()
                    var line2: String
                    try {
                        val ev = withTimeout(15 * 60_000L) { CloneEngine(FixedKeys.shared()).clone(req, File(dir, "_work")).toList() }
                        val fail = ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()
                        if (fail != null) {
                            line2 = "{\"app\":\"$id\",\"mix\":\"$tag\",\"ok\":false,\"kind\":\"${fail.error.kind}\",\"error\":\"${esc(fail.error.message)}\",\"cause\":\"${esc(fail.error.cause?.stackTraceToString()?.take(1500))}\""
                        } else {
                            val r = ev.filterIsInstance<CloneEvent.Finished>().single().result
                            val names = r.apks.mapIndexed { i, f -> val n = if (i == 0) "base.apk" else "split_$i.apk"; f.copyTo(File(dir, n), true); n }
                            File(dir, "report.txt").writeText(r.report.summary() + "\n" + r.report.log.joinToString("\n"))
                            val orig = apks.map { it.absolutePath }
                            line2 = "{\"app\":\"$id\",\"mix\":\"$tag\",\"ok\":true,\"old\":\"${r.originalPackage}\",\"new\":\"${r.newPackage}\",\"label\":\"${esc(req.label)}\"," +
                                "\"outputs\":[${names.joinToString { "\"$it\"" }}],\"inputs\":[${orig.joinToString { "\"$it\"" }}],\"deep\":\"${esc(r.report.deepRewrite)}\"," +
                                "\"stub\":\"${r.report.dataStubDex ?: ""}\",\"icon\":${r.report.iconResId},\"manifestOnly\":${req.manifestOnly}," +
                                "\"removed\":[${req.removePermissions.joinToString { "\"$it\"" }}],\"keySha\":\"${FixedKeys.sha256Hex(FixedKeys.forPackage(r.newPackage).certificate.encoded)}\"" +
                                (if (req.codePatch != null) ",\"code\":\"${esc(r.report.codePatch)}\",\"adNets\":\"${r.report.adNetworksFound.keys.joinToString()}\",\"adPatched\":${r.report.adPatched.values.sum()},\"adComp\":${r.report.adComponentsDisabled},\"shot\":${r.report.shotSites},\"shotLeft\":${r.report.shotLeft},\"adLeft\":${r.report.adLeft},\"host\":${r.report.adHostCalls},\"adWaitTexts\":${r.report.adWaitTexts},\"adWaitSites\":${r.report.adWaitSites},\"adWaitLeft\":${r.report.adWaitLeft},\"rt\":\"${r.report.rtDexName ?: ""}\"" else "")
                        }
                    } catch (t: Throwable) {
                        line2 = "{\"app\":\"$id\",\"mix\":\"$tag\",\"ok\":false,\"kind\":\"CRASH\",\"error\":\"${esc(t.javaClass.name + ": " + t.message)}\",\"cause\":\"${esc(t.stackTraceToString().take(1500))}\""
                    }
                    File(dir, "_work").deleteRecursively()
                    line2 += ",\"ms\":${System.currentTimeMillis() - t0}}\n"
                    results.appendText(line2)
                    println("[$idx] $tag ${line2.take(300)}")
                }
            }
            File(appDir, "_in").deleteRecursively()
        }
    }

    private fun png(size: Int, argb: Int, ring: Boolean): ByteArray {
        val img = java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = java.awt.Color(argb, true)
        if (ring) g.fillOval(size / 6, size / 6, size * 2 / 3, size * 2 / 3) else g.fillRect(0, 0, size, size)
        g.dispose()
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun icon(adaptive: Boolean): IconPngs {
        val flat = ICON_DENSITIES.mapValues { png(it.value, 0xFF2E5AAC.toInt(), true) }
        if (!adaptive) return IconPngs(flat)
        val fg = ADAPTIVE_LAYER_PX.mapValues { png(it.value, 0xFFFFFFFF.toInt(), true) }
        val bg = ADAPTIVE_LAYER_PX.mapValues { png(it.value, 0xFF2E5AAC.toInt(), false) }
        val mono = ADAPTIVE_LAYER_PX.mapValues { png(it.value, 0xFF000000.toInt(), true) }
        return IconPngs(flat, AdaptiveIconPngs(fg, bg, mono))
    }

    companion object {
        val DANGEROUS = setOf(
            "android.permission.CAMERA", "android.permission.RECORD_AUDIO", "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS",
            "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_PHONE_STATE", "android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS",
            "android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR", "android.permission.POST_NOTIFICATIONS",
            "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO", "android.permission.BLUETOOTH_CONNECT", "android.permission.GET_ACCOUNTS",
        )
    }
}
