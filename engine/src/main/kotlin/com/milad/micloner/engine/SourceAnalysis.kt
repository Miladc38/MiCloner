package com.milad.micloner.engine

import java.io.File

/**
 * v1.5.0 #78 "patch once, sign many": the read-only analysis of a source app (manifest authorities, <queries>,
 * compatibility risks, the dex string scan) depends only on the source APKs, not on the clone's package name.
 * A batch of N clones of one app runs it once; every clone still gets its own rename, rewrite and signature.
 *
 * One entry (the latest source), dropped after [TTL_MS] or when any source file changes (path, size, mtime).
 */
object SourceAnalysis {
    const val TTL_MS = 10 * 60_000L

    class Result(
        val oldPkg: String,
        val authorities: Set<String>,
        val queries: Set<String>,
        /** Names of CompatScanner risks that stop the deep rewrite (empty = allowed). */
        val blocking: List<String>,
        val scans: List<DeepRewrite.DexScan>,
        val classNames: Set<String>,
        val bare: Int,
        val modernFp: Boolean,
        val scanLog: List<String>,
    )

    private var entry: Triple<String, Long, Result>? = null

    @Volatile var enabled = true

    fun key(sources: List<File>, deep: Boolean, dexAuth: Boolean): String =
        sources.joinToString("|") { "${it.absolutePath}:${it.length()}:${it.lastModified()}" } + "|deep=$deep|auth=$dexAuth"

    @Synchronized fun get(key: String): Result? {
        if (!enabled) return null
        val e = entry ?: return null
        if (e.first != key || System.currentTimeMillis() - e.second > TTL_MS) { entry = null; return null }
        return e.third
    }

    @Synchronized fun put(key: String, r: Result) { if (enabled) entry = Triple(key, System.currentTimeMillis(), r) }

    @Synchronized fun clear() { entry = null }
}
