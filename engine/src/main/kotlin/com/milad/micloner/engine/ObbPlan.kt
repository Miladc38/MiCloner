package com.milad.micloner.engine

/**
 * v1.4.1 #31 — OBB ("APK expansion") files for a clone (pure JVM, unit-tested).
 *
 * Games keep big assets in `Android/obb/<package>/main.<versionCode>.<package>.obb` (and `patch.…`). The expansion
 * library builds that name from the app's OWN package name, so a clone looks for
 * `Android/obb/<clonePackage>/main.<versionCode>.<clonePackage>.obb`. Copying = same bytes, renamed file, new folder.
 * Other files in the folder are copied under their own name. Since Android 11 only the shell (Shizuku) can write
 * another app's `Android/obb` folder, so the copy runs through a fixed set of shell commands whose paths are built
 * and checked here.
 */
object ObbPlan {

    data class Item(val sourceName: String, val targetName: String, val size: Long) {
        val renamed: Boolean get() = sourceName != targetName
    }

    private val PKG = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val EXPANSION = Regex("^(main|patch)\\.(\\d+)\\.(.+)\\.obb$", RegexOption.IGNORE_CASE)
    /** A plain file name: no separators, no `..`, no control or shell-special characters. */
    private val SAFE_NAME = Regex("[A-Za-z0-9._+\\-]{1,200}")

    fun isPackage(p: String) = PKG.matches(p)
    fun isSafeName(n: String) = SAFE_NAME.matches(n) && n != "." && n != ".." && !n.startsWith("..")

    /** New name of one file for the clone. */
    fun targetName(name: String, sourcePkg: String, clonePkg: String): String {
        val m = EXPANSION.matchEntire(name) ?: return name
        return if (m.groupValues[3] == sourcePkg) "${m.groupValues[1]}.${m.groupValues[2]}.$clonePkg.obb" else name
    }

    /** Plan for the files found in the original's folder ((name, size) pairs from the shell). Unsafe names are skipped. */
    fun plan(files: List<Pair<String, Long>>, sourcePkg: String, clonePkg: String): List<Item> {
        require(isPackage(sourcePkg) && isPackage(clonePkg)) { "bad package" }
        return files.filter { isSafeName(it.first) && it.second >= 0 }
            .map { (n, s) -> Item(n, targetName(n, sourcePkg, clonePkg), s) }
            .distinctBy { it.targetName }
            .sortedWith(compareBy<Item> { !it.sourceName.startsWith("main.", true) }.thenBy { it.sourceName })
    }

    /**
     * OBB entries inside an `.xapk` (APKPure layout `Android/obb/<pkg>/<file>`). Returns (zip entry, file name) for
     * the given package only (or any package when [sourcePkg] is null).
     */
    fun xapkEntries(entryNames: List<String>, sourcePkg: String?): List<Pair<String, String>> =
        entryNames.mapNotNull { e ->
            val parts = e.split('/')
            if (parts.size != 4 || parts[0] != "Android" || parts[1] != "obb" || !isPackage(parts[2])) return@mapNotNull null
            if (sourcePkg != null && parts[2] != sourcePkg) return@mapNotNull null
            if (!isSafeName(parts[3])) return@mapNotNull null
            e to parts[3]
        }

    /** `/storage/emulated/<user>/Android/obb/<pkg>` — the only folders the shell commands may touch. */
    fun dir(userId: Int, pkg: String): String {
        require(userId in 0..9999 && isPackage(pkg)) { "bad obb dir" }
        return "/storage/emulated/$userId/Android/obb/$pkg"
    }

    fun file(userId: Int, pkg: String, name: String): String {
        require(isSafeName(name)) { "bad file name" }
        return dir(userId, pkg) + "/" + name
    }

    /** true when [path] is exactly a file directly inside an obb folder built by [file]. */
    fun isObbFile(path: String): Boolean {
        val m = Regex("^/storage/emulated/(\\d{1,4})/Android/obb/([^/]+)/([^/]+)$").matchEntire(path) ?: return false
        return isPackage(m.groupValues[2]) && isSafeName(m.groupValues[3])
    }

    fun isObbDir(path: String): Boolean {
        val m = Regex("^/storage/emulated/(\\d{1,4})/Android/obb/([^/]+)$").matchEntire(path) ?: return false
        return isPackage(m.groupValues[2])
    }

    /** Parses `ls -1` output of the folder. */
    fun parseNames(ls: String): List<String> = ls.lines().map { it.trim() }.filter { it.isNotEmpty() && isSafeName(it) }

    /** Parses `stat -c %s <file>` output. */
    fun parseSize(stat: String): Long? = stat.trim().lineSequence().firstOrNull()?.trim()?.toLongOrNull()

    /** First token of `sha256sum <file>` output, lower-case hex. */
    fun parseSha(out: String): String? = out.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
}
