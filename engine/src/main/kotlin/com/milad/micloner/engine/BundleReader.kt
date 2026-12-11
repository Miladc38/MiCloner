package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import java.io.File
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * v1.3.1 S5: opens what a file manager / Telegram hands us — a plain .apk or a split bundle
 * (.apks from SAI / .xapk from APKPure / .apkm from APKMirror — all plain zips of APKs). Encrypted APKM is refused.
 * The base is found by its manifest (no `split` attribute); ABI splits the phone can't run are left out.
 */
object BundleReader {
    class BundleException(val reason: String, msg: String) : Exception(msg)

    enum class Kind { APK, BUNDLE }

    data class Opened(val kind: Kind, val base: File, val splits: List<File>, val skipped: List<String>, val notes: List<String>) {
        val all: List<File> get() = listOf(base) + splits
    }

    /** Base config splits ("config.arm64_v8a") and feature-module config splits ("camera.config.arm64_v8a"). */
    internal val ABI_SPLIT = Regex("""(?:.+\.)?config\.(arm64_v8a|armeabi_v7a|armeabi|x86_64|x86|mips64|mips|riscv64)""")

    /**
     * v1.6.0: which APK entries of a bundle to use. bundletool's `build-apks` output (.apks) holds `splits/…`
     * (the split set), `standalones/standalone-<abi>_<dpi>.apk` (pre-Lollipop single APKs) and sometimes
     * `universal.apk` — taking all of them gave "two base APKs". Prefer the split set; fall back to one universal or
     * standalone APK when there is no split set. `toc.pb`, icons and metadata are not APKs and are skipped anyway.
     */
    internal fun pickEntries(names: List<String>, supportedAbis: List<String> = emptyList(), sdkInt: Int = Int.MAX_VALUE, toc: ByteArray? = null): List<String> {
        val apks = names.filter { it.endsWith(".apk", true) && !it.endsWith("/") }
        val standalones = apks.filter { it.startsWith("standalones/") }
        val universal = apks.filter { it.substringAfterLast('/').equals("universal.apk", true) }
        val rest = apks - standalones.toSet() - universal.toSet()
        if (rest.isNotEmpty()) {
            // v1.7.0: bundletool writes one split set per SDK variant (base-master.apk, base-master_2.apk, …).
            // toc.pb says which variant targets which SDK; take the one for this device.
            val fromToc = toc?.let { runCatching { BundleToc.parse(it) }.getOrNull() }?.pick(sdkInt)
            if (fromToc != null) {
                val set = fromToc.paths.toSet()
                val chosen = rest.filter { it in set }
                if (chosen.isNotEmpty()) return chosen
            }
            return pickVariantByName(rest)
        }
        if (universal.isNotEmpty()) return listOf(universal.first())
        if (standalones.isNotEmpty()) {
            val abis = supportedAbis.map { it.replace('-', '_') }
            val best = abis.firstNotNullOfOrNull { a -> standalones.firstOrNull { it.substringAfterLast('/').contains(a) } }
            return listOf(best ?: standalones.first())
        }
        return emptyList()
    }

    /** Variant number from a bundletool split file name: base-en_3.apk → 3, base-en.apk → 1, base-x86_64.apk → 1. */
    internal fun variantOf(path: String): Int {
        val stem = path.substringAfterLast('/').removeSuffix(".apk").removeSuffix(".APK")
        if (stem.endsWith("x86_64") || stem.endsWith("arm64_v8a") || stem.endsWith("mips64")) return 1
        val m = Regex("""_(\d+)$""").find(stem) ?: return 1
        return m.groupValues[1].toIntOrNull() ?: 1
    }

    /**
     * No (readable) toc.pb: when `splits/` holds several numbered variants, keep the highest one (bundletool numbers
     * variants by ascending minimum SDK, and Mi Cloner itself needs Android 8+).
     */
    internal fun pickVariantByName(entries: List<String>): List<String> {
        val inSplits = entries.filter { it.startsWith("splits/") }
        if (inSplits.isEmpty()) return entries
        val byVariant = inSplits.groupBy { variantOf(it) }
        if (byVariant.size <= 1) return entries
        val top = byVariant.keys.max()
        return entries.filter { !it.startsWith("splits/") || variantOf(it) == top }
    }

    fun sniff(file: File): Kind? = try {
        ZipFile(file).use { z ->
            val names = z.entries().asSequence().map { it.name }.toList()
            when {
                "AndroidManifest.xml" in names -> Kind.APK
                names.any { it.endsWith(".apk", ignoreCase = true) } -> Kind.BUNDLE
                else -> null
            }
        }
    } catch (_: ZipException) { null } catch (_: java.io.IOException) { null }

    /** [supportedAbis] e.g. Build.SUPPORTED_ABIS ("arm64-v8a", …). */
    fun open(file: File, outDir: File, supportedAbis: List<String>, sdkInt: Int = Int.MAX_VALUE): Opened {
        when (sniff(file)) {
            Kind.APK -> return Opened(Kind.APK, file, emptyList(), emptyList(), emptyList())
            null -> throw BundleException("not_zip", "not an APK or a plain-zip bundle (encrypted .apkm is not supported)")
            Kind.BUNDLE -> Unit
        }
        outDir.mkdirs()
        val notes = ArrayList<String>()
        val extracted = ArrayList<File>()
        ZipFile(file).use { z ->
            var n = 0
            val all = z.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
            val toc = z.getEntry("toc.pb")?.takeIf { it.size in 1..(8L shl 20) }?.let { e -> z.getInputStream(e).use { it.readBytes() } }
            val wanted = pickEntries(all, supportedAbis, sdkInt, toc).toSet()
            if (wanted.size < all.count { it.endsWith(".apk", true) }) notes += "bundletool layout: using ${wanted.size} of ${all.count { it.endsWith(".apk", true) }} APKs"
            for (e in z.entries()) {
                if (e.isDirectory) continue
                val name = e.name
                if (name.startsWith("Android/obb/") || name.endsWith(".obb", true)) { notes += "obb ignored: ${name.substringAfterLast('/')}"; continue }
                if (name !in wanted) continue
                val out = File(outDir, "part_${n++}.apk")
                z.getInputStream(e).use { i -> out.outputStream().use { i.copyTo(it) } }
                extracted += out
            }
        }
        if (extracted.isEmpty()) throw BundleException("empty", "bundle contains no APK")
        var base: File? = null
        val splits = ArrayList<File>(); val skipped = ArrayList<String>()
        val abiNames = supportedAbis.map { it.replace('-', '_') }.toSet()
        var pkg: String? = null
        val seenSplits = HashSet<String>()
        for (f in extracted) {
            val (p, split) = SafeApk.load(f).use { m -> m.setLoadDefaultFramework(false); val man = m.androidManifest; (man?.packageName) to (if (man?.isSplit == true) man.split ?: "split" else null) }
            if (pkg == null) pkg = p else if (p != null && p != pkg) throw BundleException("mixed", "bundle mixes packages $pkg and $p")
            if (split == null) {
                if (base != null) throw BundleException("two_bases", "bundle has two base APKs")
                base = f; continue
            }
            // the same split twice (e.g. copied into a bundle by hand) makes the install session fail
            if (!seenSplits.add(split)) { notes += "duplicate split ignored: $split"; f.delete(); continue }
            val abi = ABI_SPLIT.matchEntire(split)?.groupValues?.get(1)
            if (abi != null && abi !in abiNames) { skipped += split; f.delete(); continue }
            splits += f
        }
        val b = base ?: throw BundleException("no_base", "bundle has no base APK")
        return Opened(Kind.BUNDLE, b, splits, skipped, notes)
    }
}
