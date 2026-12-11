package com.milad.micloner.engine

import com.reandroid.dex.id.StringId
import com.reandroid.dex.model.DexFile
import com.reandroid.dex.sections.SectionType
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * v1.3 (research/07 A.4–A.5): classified rewrite of package-derived strings in dex.
 *
 *  - in place (same length, string table order preserved) whenever possible — fast, low memory;
 *  - otherwise a full string-pool rewrite with ARSCLib's dex model for THAT dex only (the app runs it in a
 *    separate process with largeHeap), verified by re-parsing; any failure aborts the whole deep rewrite so the
 *    clone falls back to the v1.2.1 behaviour (authorities only).
 *
 * Class names, type descriptors, JNI paths, Play-store links and sibling packages are never touched.
 */
object DeepRewrite {
    /** A string that may change, with its neighbours in the sorted string table (enough to validate in place). */
    class Entry(val index: Int, val value: String, val pred: String?, val succ: String?)

    /** Facts about one dex, kept small so big apps can be planned on a phone. */
    class DexScan(
        val apk: File,
        val name: String,
        val entries: List<Entry>,
        val version: String,
        val barePackageRefs: Int,
        val modernFileProvider: Boolean,
        val classNames: Set<String>,
    )

    fun scan(apk: File, name: String, b: ByteArray, oldPkg: String, authorities: Collection<String>): DexScan? {
        if (!DexStrings.isDex(b)) return null
        val ver = DexStrings.version(b)
        if (ver >= "041") return DexScan(apk, name, emptyList(), ver, 0, false, emptySet())
        val ss = DexStrings.strings(b)
        val values = ss.map { it.value }
        val entries = ArrayList<Entry>()
        var bare = 0
        var modern = false
        for ((i, s) in values.withIndex()) {
            if (s == oldPkg) bare++
            if (s == DexStrings.MODERN_FILE_PROVIDER_MARK) modern = true
            val interesting = s.contains(oldPkg) || (s.contains('.') && authorities.any { DexStrings.refersTo(s, it) })
            if (interesting) entries += Entry(i, s, values.getOrNull(i - 1), values.getOrNull(i + 1))
        }
        return DexScan(apk, name, entries, ver, bare, modern, DerivedStrings.classNamesFrom(values, oldPkg))
    }

    /** Can [f] be applied to this dex in place (same byte length, strictly sorted afterwards)? */
    fun fitsInPlace(scan: DexScan, f: (String) -> String?): Boolean {
        if (scan.version >= "041") return false
        for (e in scan.entries) {
            val n = f(e.value) ?: continue
            if (n.length != e.value.length || mutf8Len(n) != mutf8Len(e.value)) return false
            val p = e.pred?.let { f(it) ?: it }
            val s = e.succ?.let { f(it) ?: it }
            if (p != null && p >= n) return false
            if (s != null && n >= s) return false
        }
        return true
    }

    fun changes(scan: DexScan, f: (String) -> String?): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        for (e in scan.entries) { val n = f(e.value) ?: continue; if (n != e.value) m[e.value] = n }
        return m
    }

    fun mutf8Len(s: String): Int {
        var n = 0
        for (ch in s) n += when { ch.code in 1..0x7f -> 1; ch.code < 0x800 -> 2; else -> 3 }
        return n
    }

    private fun mutf8(s: String): ByteArray {
        val out = ByteArrayOutputStream()
        for (ch in s) {
            val c = ch.code
            when {
                c in 1..0x7f -> out.write(c)
                c < 0x800 -> { out.write(0xc0 or (c shr 6)); out.write(0x80 or (c and 0x3f)) }
                else -> { out.write(0xe0 or (c shr 12)); out.write(0x80 or ((c shr 6) and 0x3f)); out.write(0x80 or (c and 0x3f)) }
            }
        }
        return out.toByteArray()
    }

    /** In-place exact replacement; verifies sort order afterwards. Returns the number of strings changed. */
    fun patchInPlace(b: ByteArray, map: Map<String, String>): Int {
        if (map.isEmpty()) return 0
        val ss = DexStrings.strings(b)
        val changed = ArrayList<Int>()
        for (r in ss) {
            val n = map[r.value] ?: continue
            val bytes = mutf8(n)
            if (bytes.size != r.byteLen || n.length != r.value.length) throw DexStrings.DexFormatException("not same length: ${r.value}")
            System.arraycopy(bytes, 0, b, r.dataOff, bytes.size)
            changed += r.index
        }
        if (changed.isEmpty()) return 0
        val after = DexStrings.strings(b)
        for (i in changed) {
            val v = after[i].value
            if (i > 0 && after[i - 1].value >= v) throw DexStrings.DexFormatException("string order broken before #$i")
            if (i + 1 < after.size && v >= after[i + 1].value) throw DexStrings.DexFormatException("string order broken after #$i")
        }
        DexStrings.fixHeader(b)
        return changed.size
    }

    /** Full string-pool rewrite (any length / order) with ARSCLib's dex model. Heavy: ~400–500 MB for a 10–13 MB dex. */
    fun fullRewrite(input: ByteArray, map: Map<String, String>): ByteArray {
        val dex = DexFile.read(input)
        try {
            val targets = ArrayList<StringId>()
            for (layout in dex) {
                val sec = layout.getSection(SectionType.STRING_ID) ?: continue
                for (s in sec) if (map.containsKey(s.string)) targets += s
            }
            for (s in targets) s.setString(map.getValue(s.string))
            dex.refreshFull()
            val out = ByteArrayOutputStream(input.size + 4096)
            dex.write(out)
            return out.toByteArray()
        } finally { runCatching { dex.close() } }
    }

    /** File-based entry point (used by the app's separate rewrite process and by tests). */
    fun fullRewriteFile(input: File, output: File, map: Map<String, String>) {
        val out = fullRewrite(input.readBytes(), map)
        verifyFull(input.readBytes(), out, map)
        output.writeBytes(out)
    }

    private fun u32(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
        ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

    /**
     * Verification of a full rewrite: valid dex header + checksum, string table strictly sorted, exactly the
     * expected strings changed (nothing else), same number of types/protos/fields/methods/classes, re-parses.
     */
    fun verifyFull(orig: ByteArray, out: ByteArray, map: Map<String, String>) {
        fun fail(m: String): Nothing = throw DexStrings.DexFormatException("verify: $m")
        if (!DexStrings.isDex(out)) fail("not a dex")
        if (DexStrings.version(out) != DexStrings.version(orig)) fail("version changed")
        if (u32(out, 0x20) != out.size) fail("file_size mismatch")
        val a = java.util.zip.Adler32(); a.update(out, 12, out.size - 12)
        if (a.value.toInt() != u32(out, 8)) fail("checksum mismatch")
        for (off in intArrayOf(0x40, 0x48, 0x50, 0x58, 0x60)) if (u32(out, off) != u32(orig, off)) fail("id count at 0x${off.toString(16)} changed")
        val before = DexStrings.strings(orig).map { it.value }
        val after = DexStrings.strings(out).map { it.value }
        for (i in 1 until after.size) if (after[i - 1] >= after[i]) fail("string table not sorted at #$i")
        val expected = HashSet<String>(before.size)
        for (s in before) expected += (map[s] ?: s)
        if (expected.size != after.size || !after.all { it in expected }) fail("unexpected string changes")
        // v1.7.0 (research/15, Limbo): the dex model can drop a whole section (annotation_set_ref_list = parameter
        // annotations) and the result no longer parses in D8/ART. Every section of the input must still be there.
        val mo = mapSections(orig); val mn = mapSections(out)
        for ((type, count) in mo) if (count > 0 && (mn[type] ?: 0) == 0) fail("section 0x${type.toString(16)} missing ($count item(s) in the input)")
        for (type in intArrayOf(0x0006, 0x1002, 0x2000, 0x2006)) if ((mo[type] ?: 0) != (mn[type] ?: 0)) fail("section 0x${type.toString(16)}: ${mo[type] ?: 0} → ${mn[type] ?: 0} item(s)")
        DexFile.read(out).close()
    }

    /** map_list of a dex: section type → item count. */
    fun mapSections(b: ByteArray): Map<Int, Int> {
        val mo = u32(b, 0x34)
        if (mo <= 0 || mo + 4 > b.size) throw DexStrings.DexFormatException("map_list offset out of range")
        val n = u32(b, mo)
        if (n < 0 || n > 64 || mo + 4 + 12 * n > b.size) throw DexStrings.DexFormatException("map_list size out of range")
        val r = LinkedHashMap<Int, Int>()
        for (i in 0 until n) {
            val e = mo + 4 + 12 * i
            val type = (b[e].toInt() and 0xff) or ((b[e + 1].toInt() and 0xff) shl 8)
            r[type] = u32(b, e + 4)
        }
        return r
    }
}
