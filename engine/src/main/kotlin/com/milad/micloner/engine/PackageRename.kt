package com.milad.micloner.engine

/**
 * v1.3 (research/07 A.4): "compatible" clone package names of the SAME length as the original, so every
 * package-derived string (dex, res/xml, .so) can be rewritten byte-for-byte in place.
 *
 * Only the last 1–2 characters of the last segment change. Candidates are generated in a fixed order that
 * prefers characters close to the original one (a small move in sort order keeps dex string tables sorted
 * more often), so clone 1, 2, 3 … of the same app get distinct, stable names.
 */
object CompatPackageName {
    private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"

    /** Short or non-ASCII names fall back to `.cloneN` (A.4 rule 5). */
    fun eligible(original: String): Boolean {
        if (!PackageNames.isValid(original) || original.any { it.code >= 0x80 }) return false
        val last = original.substringAfterLast('.')
        return original.length >= 5 && last.length >= 2
    }

    /** Ordered candidates (deterministic). The caller filters out installed / recorded / queried names. */
    fun candidates(original: String, max: Int = 200): List<String> {
        if (!eligible(original)) return emptyList()
        val out = LinkedHashSet<String>()
        val head1 = original.dropLast(1)
        val orig1 = original.last()
        // 1-char tails ordered by distance from the original character (ties: the larger one first).
        val one = ALPHABET.toList().filter { it != orig1.lowercaseChar() && it != orig1 }
            .sortedWith(compareBy<Char> { kotlin.math.abs(it.code - orig1.code) }.thenByDescending { it.code })
        for (ch in one) {
            val c = head1 + ch
            if (validTail(c)) out += c
        }
        // 2-char tails (second to last char also changes)
        val last = original.substringAfterLast('.')
        if (last.length >= 3 || (last.length == 2 && last[0].isLetter())) {
            val head2 = original.dropLast(2)
            val o2 = original[original.length - 2]
            val firsts = ALPHABET.toList().sortedWith(compareBy<Char> { kotlin.math.abs(it.code - o2.code) }.thenByDescending { it.code })
            loop@ for (a in firsts) for (b in one) {
                val c = head2 + a + b
                if (c != original && validTail(c)) out += c
                if (out.size >= max) break@loop
            }
        }
        return out.take(max)
    }

    private fun validTail(name: String): Boolean = PackageNames.isValid(name)
}

/**
 * Classified rename of package-derived strings (research/07 A.5). A string is rewritten everywhere or nowhere:
 * the same classifier is used for dex strings, manifest values and res/xml attributes.
 */
class DerivedStrings(
    val oldPkg: String,
    val newPkg: String,
    /** Dotted names of classes that start with "$oldPkg." (never rewritten). */
    classNames: Set<String> = emptySet(),
    /** Installed / `<queries>` packages that look like "$oldPkg.x" (sibling apps: never rewritten). */
    private val protectedNames: Set<String> = emptySet(),
    /**
     * v1.7.0 (research/15): provider authorities the manifest declares. An authority that is also a Java package
     * prefix of the app ("P.provider" next to class "P.provider.KeychainProvider") is the authority constant in code;
     * the manifest renames it, so the dex follows. Exact class names stay protected.
     */
    authorities: Set<String> = emptySet(),
) {
    private val authorities: Set<String> = authorities.flatMap { it.split(';') }.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    enum class Category(val rewritten: Boolean) {
        BARE(true), PREFIX_DOT(true), DERIVED_NAME(true), PROCESS(true), UNDERSCORE(true), PATH(true),
        CONTENT_URI(true), MIME(true),
        PLAY_LINK(false), CLASS_NAME(false), SIBLING(false), OTHER(false),
    }

    private val classes: Set<String> = classNames
    /** Java package prefixes of the app's classes ("P.ui" when "P.ui.Foo" exists). */
    private val packagePrefixes: Set<String> = HashSet<String>().also { set ->
        for (c in classNames) {
            var i = c.lastIndexOf('.')
            while (i > oldPkg.length) { val p = c.substring(0, i); if (!set.add(p)) break; i = p.lastIndexOf('.') }
        }
    }

    private fun boundaryAfter(s: String, end: Int): Boolean = end == s.length || s[end] in ".:_/;"
    private val NAME_CHARS = Regex("[A-Za-z0-9_.:$\\-]*")

    fun classify(s: String): Category? {
        val p = oldPkg
        val at = s.indexOf(p)
        if (at < 0) return null
        if (s == p) return Category.BARE
        if (s == "$p.") return Category.PREFIX_DOT
        if (s.contains("details?id=$p") || s.startsWith("market://")) return Category.PLAY_LINK
        if (s.startsWith("$p.")) {
            if (!NAME_CHARS.matches(s)) return Category.OTHER
            val base = s.substringBefore('$')
            if (base in classes || s in classes) return Category.CLASS_NAME
            if ((s in packagePrefixes || base in packagePrefixes) && s !in authorities) return Category.CLASS_NAME
            // sibling apps ("com.whatsapp.w4b"): the string itself or one of its dotted prefixes
            var cut = s.length
            var cand = s
            while (true) {
                if (cand in protectedNames) return Category.SIBLING
                cut = cand.lastIndexOf('.')
                if (cut <= p.length) break
                cand = cand.substring(0, cut)
            }
            return Category.DERIVED_NAME
        }
        if (s.startsWith("$p:")) return if (NAME_CHARS.matches(s)) Category.PROCESS else Category.OTHER
        if (s.startsWith("${p}_")) return if (NAME_CHARS.matches(s)) Category.UNDERSCORE else Category.OTHER
        if (s.startsWith("content://$p") && boundaryAfter(s, "content://$p".length)) {
            val auth = s.removePrefix("content://").substringBefore('/')
            return if (auth in protectedNames) Category.SIBLING else Category.CONTENT_URI
        }
        if (s == "package:$p") return Category.PATH
        for (pre in PATH_PREFIXES) {
            val k = s.indexOf(pre + p)
            if (k >= 0 && boundaryAfter(s, k + pre.length + p.length)) return Category.PATH
        }
        if (s.startsWith("vnd.android.cursor.") && s.contains("/vnd.$p.")) return Category.MIME
        return Category.OTHER
    }

    /** New value for [s], or null when it must stay as it is. */
    fun rewrite(s: String): String? {
        val c = classify(s) ?: return null
        if (!c.rewritten) return null
        return replaceBounded(s)
    }

    /** Replaces every occurrence of the old package that is a whole token (not part of a longer name). */
    private fun replaceBounded(s: String): String {
        val p = oldPkg
        val sb = StringBuilder(s.length + 16)
        var i = 0
        while (true) {
            val k = s.indexOf(p, i)
            if (k < 0) { sb.append(s, i, s.length); break }
            val beforeOk = k == 0 || s[k - 1] in "/.:;=" || s[k - 1] == ' '
            val afterOk = boundaryAfter(s, k + p.length)
            // "vnd.P.x" inside a MIME type: preceded by '.'
            if (beforeOk && afterOk) { sb.append(s, i, k).append(newPkg) } else sb.append(s, i, k + p.length)
            i = k + p.length
        }
        return sb.toString()
    }

    val sameLength: Boolean get() = oldPkg.length == newPkg.length && newPkg.all { it.code < 0x80 }

    companion object {
        val PATH_PREFIXES = listOf("/data/data/", "/data/user/0/", "/data/user_de/0/", "Android/data/", "Android/obb/", "Android/media/")

        /** Dotted class names starting with "$pkg." from a dex's type descriptors. */
        fun classNamesFrom(strings: Iterable<String>, pkg: String): Set<String> {
            val slash = "L" + pkg.replace('.', '/') + "/"
            val out = HashSet<String>()
            for (s in strings) if (s.startsWith(slash) && s.endsWith(";")) out += s.substring(1, s.length - 1).replace('/', '.')
            return out
        }
    }
}
