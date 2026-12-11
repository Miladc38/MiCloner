package com.milad.micloner.engine

import com.reandroid.arsc.chunk.TableBlock
import java.io.File

/**
 * v1.5.0 #73 pre-build preview: a dry run of the plan step's read-only analysis (manifests, compatibility scan,
 * dex string scan). Nothing is written; the result also warms [SourceAnalysis], so the real build that follows
 * skips the same work.
 */
object BuildPreview {
    class Result(
        val oldPackage: String,
        val newPackage: String,
        /** Provider authorities: original → clone. */
        val authorities: List<Pair<String, String>>,
        /** `<queries>` packages that stay as they are. */
        val queries: Int,
        /** Deep dex rewrite will run. */
        val deep: Boolean,
        /** Protection kinds that switch the deep rewrite off (lower case), empty when none. */
        val deepBlockedBy: List<String>,
        /** Dex files that contain at least one string the clone renames. */
        val dexFiles: Int,
        /** Strings renamed, by category name (lower case). */
        val renamed: Map<String, Int>,
        /** Strings that look related but stay as they are (class names, store links, sibling apps). */
        val kept: Int,
        val elapsedMs: Long,
    )

    fun run(sources: List<File>, newPackage: String, deep: Boolean, dexAuth: Boolean = true): Result {
        val t0 = System.currentTimeMillis()
        val ordered = sources.sortedBy { f -> runCatching { if (ApkReader.read(f).isSplit) 1 else 0 }.getOrDefault(1) }
        val baseArsc = runCatching {
            java.util.zip.ZipFile(ordered[0]).use { z -> z.getEntry(TableBlock.FILE_NAME)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
        }.getOrNull()
        val key = SourceAnalysis.key(ordered, deep, dexAuth)
        val an = SourceAnalysis.get(key) ?: CloneEngine.analyse(ordered, baseArsc, newPackage, deep, dexAuth) {}.also { SourceAnalysis.put(key, it) }
        val names = DerivedStrings(an.oldPkg, newPackage, an.classNames, an.queries, an.authorities)
        val renamed = LinkedHashMap<String, Int>()
        var kept = 0
        var dexFiles = 0
        val willDeep = deep && an.blocking.isEmpty()
        for (s in an.scans) {
            var touched = false
            for (e in s.entries) {
                val c = names.classify(e.value) ?: continue
                if (c.rewritten) { renamed.merge(c.name.lowercase(), 1, Int::plus); touched = true } else kept++
            }
            if (touched) dexFiles++
        }
        val auth = an.authorities.map { a -> a to (names.rewrite(a) ?: a) }
        return Result(an.oldPkg, newPackage, auth, an.queries.size, willDeep, an.blocking.map { it.lowercase() },
            if (willDeep) dexFiles else 0, if (willDeep) renamed else emptyMap(), kept, System.currentTimeMillis() - t0)
    }
}
