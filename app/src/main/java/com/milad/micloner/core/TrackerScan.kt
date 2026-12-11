package com.milad.micloner.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.milad.micloner.R
import com.milad.micloner.engine.LibraryScan
import java.io.File
import java.util.zip.ZipFile

/** v1.4.0 #8 + #26: components of the original and the libraries/trackers in its dex (read-only). */
object TrackerScan {
    data class Comp(val name: String, val kindLabel: Int, val launcher: Boolean)
    data class Result(val components: List<Comp>, val libraries: List<LibraryScan.Found>)

    private val cache = HashMap<String, Result>()

    fun scan(ctx: Context, pkg: String?, apkPath: String?): Result? {
        val pm = ctx.packageManager
        val key = (pkg ?: "") + "|" + (apkPath ?: "")
        synchronized(cache) { cache[key]?.let { return it } }
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS
        val info = (pkg?.let { runCatching { pm.getPackageInfo(it, flags) }.getOrNull() })
            ?: apkPath?.let { pm.getPackageArchiveInfo(it, flags) } ?: return null
        val launchers = pkg?.let { p ->
            runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(p), 0) }
                .getOrDefault(emptyList()).map { it.activityInfo.name }.toSet()
        }.orEmpty()
        val comps = buildList {
            info.activities?.forEach { add(Comp(it.name, R.string.comp_activity, it.name in launchers)) }
            info.services?.forEach { add(Comp(it.name, R.string.comp_service, false)) }
            info.receivers?.forEach { add(Comp(it.name, R.string.comp_receiver, false)) }
            info.providers?.forEach { add(Comp(it.name, R.string.comp_provider, false)) }
        }
        val apks = buildList {
            val ai = info.applicationInfo
            (ai?.sourceDir ?: apkPath)?.let { add(it) }
            ai?.splitSourceDirs?.let { addAll(it) }
        }.distinct()
        val dexes = ArrayList<ByteArray>()
        for (a in apks) runCatching {
            ZipFile(File(a)).use { z ->
                z.entries().asSequence().filter { Regex("classes\\d*\\.dex").matches(it.name) && it.size < 64L * 1024 * 1024 }
                    .forEach { e -> dexes += z.getInputStream(e).use { it.readBytes() } }
            }
        }
        val libs = LibraryScan.scan(dexes, comps.map { it.name })
        return Result(comps.sortedWith(compareByDescending<Comp> { it.launcher }.thenBy { it.name }), libs).also { synchronized(cache) { cache[key] = it } }
    }
}
