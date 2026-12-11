package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.engine.AdRules
import java.io.File
import java.util.zip.ZipFile

/** v1.7.7 ad networks in the source app (for the editor's "Remove ads" card). Read-only, cached per source. */
object AdScan {
    data class Found(val id: String, val name: String, val iran: Boolean)

    private val cache = HashMap<String, List<Found>>()

    fun scan(ctx: Context, pkg: String?, apkPath: String?): List<Found> {
        val key = (pkg ?: "") + "|" + (apkPath ?: "")
        synchronized(cache) { cache[key]?.let { return it } }
        val apks = buildList {
            val ai = pkg?.let { runCatching { ctx.packageManager.getApplicationInfo(it, 0) }.getOrNull() }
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
        val out = AdRules.scan(dexes).keys.mapNotNull { id -> AdRules.BY_ID[id]?.let { Found(id, it.name, it.iran) } }
            .sortedWith(compareByDescending<Found> { it.iran }.thenBy { it.name })
        synchronized(cache) { cache[key] = out }
        return out
    }
}
