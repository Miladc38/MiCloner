package com.milad.micloner.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import java.io.File
import java.util.zip.ZipFile

/**
 * v2.0.0 #5: icon and label of an app that is a FILE, not installed — a plain .apk or the base of a split bundle
 * (.apks / .apkm / .xapk, already unpacked by BundleReader).
 *
 * App bundles usually keep the launcher icon only in the density split (config.xxhdpi.apk …), so parsing base.apk
 * alone gave no icon and the editor / "Building the twin…" screen showed an empty tile. The base is parsed with
 * [PackageManager.getPackageArchiveInfo] and its [ApplicationInfo] gets the source dir AND every split as
 * splitSourceDirs, so the framework loads the resources of the whole set. If that still yields nothing, the
 * bundle's own icon.png (XAPK) or the largest ic_launcher image inside the APKs is used.
 */
object ArchiveIcons {
    data class Loaded(val info: PackageInfo?, val icon: Drawable?, val label: String?)

    private val cache = object : android.util.LruCache<String, Loaded>(8) {}

    private fun key(apks: List<File>) = apks.joinToString("|") { it.path + ":" + it.length() }

    /** [apks]: base first, then its splits. [bundle]: the picked file itself (for an XAPK's icon.png), if known. */
    fun load(context: Context, apks: List<File>, bundle: File? = null, flags: Int = 0): Loaded {
        val k = key(apks) + "#" + flags
        cache.get(k)?.let { return it }
        val r = runCatching { loadUncached(context, apks.filter { it.isFile }, bundle, flags) }.getOrElse { Loaded(null, null, null) }
        cache.put(k, r)
        return r
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, path: String, flags: Int): PackageInfo? =
        if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else pm.getPackageArchiveInfo(path, flags)

    private fun loadUncached(context: Context, apks: List<File>, bundle: File?, flags: Int): Loaded {
        val pm = context.packageManager
        if (apks.isEmpty()) return Loaded(null, null, null)
        // The base is the APK the framework parses as a whole app (splits alone carry no <application> icon/label).
        val base = apks.firstOrNull { f -> archiveInfo(pm, f.path, 0)?.applicationInfo?.let { it.icon != 0 || it.labelRes != 0 || it.nonLocalizedLabel != null } == true }
            ?: apks.first()
        val pi = archiveInfo(pm, base.path, flags)
        val ai = pi?.applicationInfo
        val splits = apks.filter { it != base }.map { it.path }.toTypedArray()
        var icon: Drawable? = null
        var label: String? = null
        if (ai != null) {
            ai.sourceDir = base.path; ai.publicSourceDir = base.path
            if (splits.isNotEmpty()) { ai.splitSourceDirs = splits; ai.splitPublicSourceDirs = splits }
            val res = runCatching { pm.getResourcesForApplication(ai) }.getOrNull()
            val id = if (ai.icon != 0) ai.icon else ai.logo
            if (res != null && id != 0) icon = runCatching { res.getDrawable(id, null) }.getOrNull()
            label = runCatching { ai.loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() && it != ai.packageName }
        }
        if (icon == null) icon = bundleIcon(context, bundle) ?: zipIcon(context, apks)
        return Loaded(pi, icon, label)
    }

    /** XAPK keeps a ready launcher icon at the root (icon.png); APKM sometimes too. */
    private fun bundleIcon(context: Context, bundle: File?): Drawable? = runCatching {
        if (bundle == null || !bundle.isFile) return null
        ZipFile(bundle).use { z ->
            val e = z.getEntry("icon.png") ?: z.getEntry("icon.webp") ?: return null
            z.getInputStream(e).use { BitmapFactory.decodeStream(it) }?.let { BitmapDrawable(context.resources, it) }
        }
    }.getOrNull()

    private val DENSITY = listOf("xxxhdpi", "xxhdpi", "xhdpi", "hdpi", "mdpi")

    /** Last resort: the sharpest raster ic_launcher* found in any APK of the set. */
    private fun zipIcon(context: Context, apks: List<File>): Drawable? {
        var best: Pair<Int, Pair<File, String>>? = null
        for (f in apks) runCatching {
            ZipFile(f).use { z ->
                for (e in z.entries()) {
                    val n = e.name
                    if (!n.startsWith("res/") || !(n.endsWith(".png") || n.endsWith(".webp"))) continue
                    val file = n.substringAfterLast('/')
                    if (!file.startsWith("ic_launcher") || file.contains("foreground") || file.contains("background")) continue
                    val dir = n.substringBeforeLast('/')
                    val rank = DENSITY.indexOfFirst { dir.contains(it) }.let { if (it < 0) DENSITY.size else it }
                    val score = rank * 2 + if (file.startsWith("ic_launcher_round")) 1 else 0
                    if (best == null || score < best!!.first) best = score to (f to n)
                }
            }
        }
        val (f, n) = best?.second ?: return null
        return runCatching {
            ZipFile(f).use { z -> z.getInputStream(z.getEntry(n)).use { BitmapFactory.decodeStream(it) } }?.let { BitmapDrawable(context.resources, it) }
        }.getOrNull()
    }
}
