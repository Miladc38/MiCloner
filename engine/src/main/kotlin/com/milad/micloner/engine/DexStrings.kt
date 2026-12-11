package com.milad.micloner.engine

import java.security.MessageDigest
import java.util.zip.Adler32

/**
 * Same-length, order-preserving string rewriting inside a dex file (research/06 §4).
 *
 * Apps hard-code their provider authorities in code ("org.telegram.plus.provider", "content://…/theme"), so a
 * clone whose manifest authority was renamed keeps asking the ORIGINAL app's provider (FileProvider URIs,
 * notification images, own content providers). Rewriting a dex string normally means re-sorting the string table
 * and renumbering every reference, which needs a full dex rewriter and hundreds of MB of heap on a phone.
 * Instead we pick, for each authority, a replacement of the SAME length that still sorts between the string's
 * neighbours in every dex that uses it, and overwrite the bytes in place. string_ids order, every index and every
 * offset stay valid; only the header checksum (Adler-32) and signature (SHA-1) are recomputed.
 */
object DexStrings {
    class DexFormatException(msg: String) : Exception(msg)

    private fun u32(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
        ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

    fun isDex(b: ByteArray) = b.size > 0x70 && b[0] == 'd'.code.toByte() && b[1] == 'e'.code.toByte() && b[2] == 'x'.code.toByte() && b[3] == '\n'.code.toByte()

    /** Dex version ("035" … "041"). Container dex (041) is not patched. */
    fun version(b: ByteArray) = String(b, 4, 3, Charsets.US_ASCII)

    class StringRef(val index: Int, val dataOff: Int, val byteLen: Int, val value: String)

    /** Decodes MUTF-8 (dex string data) to a Java string; returns null if malformed. */
    fun mutf8(b: ByteArray, start: Int, end: Int): String? {
        val sb = StringBuilder(end - start)
        var i = start
        while (i < end) {
            val c = b[i].toInt() and 0xff
            when {
                c < 0x80 -> { sb.append(c.toChar()); i++ }
                c and 0xe0 == 0xc0 -> { if (i + 1 >= end) return null; sb.append((((c and 0x1f) shl 6) or (b[i + 1].toInt() and 0x3f)).toChar()); i += 2 }
                c and 0xf0 == 0xe0 -> { if (i + 2 >= end) return null; sb.append((((c and 0x0f) shl 12) or ((b[i + 1].toInt() and 0x3f) shl 6) or (b[i + 2].toInt() and 0x3f)).toChar()); i += 3 }
                else -> return null
            }
        }
        return sb.toString()
    }

    /** Reads every string of a (non-container) dex. */
    fun strings(b: ByteArray): List<StringRef> {
        if (!isDex(b)) throw DexFormatException("not a dex")
        val n = u32(b, 0x38); val off = u32(b, 0x3c)
        val out = ArrayList<StringRef>(n)
        for (i in 0 until n) {
            var p = u32(b, off + 4 * i)
            while (b[p].toInt() and 0x80 != 0) p++
            p++
            var e = p
            while (b[e].toInt() != 0) e++
            out += StringRef(i, p, e - p, mutf8(b, p, e) ?: "\uFFFF<bad>")
        }
        return out
    }

    /** Recomputes the dex signature (SHA-1 of [32, end)) and checksum (Adler-32 of [12, end)). */
    fun fixHeader(b: ByteArray) {
        val sha = MessageDigest.getInstance("SHA-1"); sha.update(b, 32, b.size - 32)
        System.arraycopy(sha.digest(), 0, b, 12, 20)
        val a = Adler32(); a.update(b, 12, b.size - 12)
        val v = a.value.toInt()
        b[8] = v.toByte(); b[9] = (v shr 8).toByte(); b[10] = (v shr 16).toByte(); b[11] = (v shr 24).toByte()
    }

    /** Strings that reference [authority] as a whole value or as the authority part of a content:// URI. */
    fun refersTo(s: String, authority: String): Boolean =
        s == authority || s == "content://$authority" || s.startsWith("content://$authority/")

    fun substitute(s: String, authority: String, replacement: String): String =
        if (s == authority) replacement else "content://$replacement" + s.substring("content://$authority".length)

    /** Per dex: the affected strings with their neighbours, enough to validate a replacement. */
    class Usage(val dexName: String, val value: String, val pred: String?, val succ: String?, val all: Set<String>?)

    /**
     * Scans one dex for [authorities]; keeps only small facts (affected strings + neighbours) so dex files can be
     * scanned one at a time on a phone. Also counts bare uses of [oldPackage] (diagnostics).
     */
    class ScanResult(val usages: Map<String, List<Usage>>, val barePackageRefs: Int, val skipped: String?, val modernFileProvider: Boolean = false)

    /** Message only present in androidx FileProvider versions that split authorities on ';'. */
    const val MODERN_FILE_PROVIDER_MARK = "mAuthority is null. Did you override attachInfo and did not call super.attachInfo()?"

    fun scan(dexName: String, b: ByteArray, authorities: Collection<String>, oldPackage: String): ScanResult {
        if (!isDex(b)) return ScanResult(emptyMap(), 0, "$dexName: not a dex")
        val v = version(b)
        if (v >= "041") return ScanResult(emptyMap(), 0, "$dexName: dex container format $v not patched")
        val ss = strings(b)
        val values = ss.map { it.value }
        val usages = HashMap<String, MutableList<Usage>>()
        var bare = 0
        var modern = false
        // The string table is sorted, so every affected string sits in a narrow range; a linear pass is fine.
        val set: Set<String> by lazy { HashSet(values) }
        for ((i, s) in values.withIndex()) {
            if (s == oldPackage) bare++
            if (s == MODERN_FILE_PROVIDER_MARK) modern = true
            if (!s.contains('.')) continue
            for (a in authorities) {
                if (refersTo(s, a)) {
                    usages.getOrPut(a) { ArrayList() } += Usage(dexName, s, values.getOrNull(i - 1), values.getOrNull(i + 1), null)
                }
            }
        }
        // Collision check needs the full set only for affected dex files.
        val withSets = if (usages.isEmpty()) usages else usages.mapValues { (_, l) -> l.map { Usage(it.dexName, it.value, it.pred, it.succ, set) } }
        return ScanResult(withSets, bare, null, modern)
    }

    private val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

    /**
     * Picks a same-length replacement for [authority] that keeps every affected string between its neighbours
     * and collides with nothing. Deterministic for a given [seed] (the clone package), so a rebuild keeps it.
     */
    fun chooseReplacement(authority: String, usages: List<Usage>, seed: String, taken: (String) -> Boolean): String? {
        if (authority.any { it.code >= 0x80 } || authority.length < 4) return null
        val h = (seed + "|" + authority).hashCode().toLong() and 0x7fffffff
        for (k in 2..4) {
            if (k >= authority.length - 1) break
            val space = Math.pow(ALPHABET.length.toDouble(), k.toDouble()).toLong()
            for (step in 0 until space) {
                var x = (h + step * 7919) % space
                val tail = CharArray(k)
                for (j in k - 1 downTo 0) { tail[j] = ALPHABET[(x % ALPHABET.length).toInt()]; x /= ALPHABET.length }
                val cand = authority.substring(0, authority.length - k) + String(tail)
                if (cand == authority) continue
                if (usages.all { ok(it, authority, cand) } && !taken(cand)) return cand
            }
        }
        return null
    }

    /**
     * Same-length replacement when the dex is rewritten in full anyway (the string table is sorted again), so the
     * neighbours' order does not limit the choice. Strings already in the dex and taken authorities stay excluded.
     */
    fun chooseReplacementAnyOrder(authority: String, usages: List<Usage>, seed: String, taken: (String) -> Boolean): String? =
        chooseReplacement(authority, usages.map { Usage(it.dexName, it.value, null, null, it.all) }, seed, taken)

    private fun ok(u: Usage, authority: String, cand: String): Boolean {
        val s2 = substitute(u.value, authority, cand)
        // Neighbours that use the same authority are rewritten too ("content://a/name", "content://a/newname").
        val pred = u.pred?.let { if (refersTo(it, authority)) substitute(it, authority, cand) else it }
        val succ = u.succ?.let { if (refersTo(it, authority)) substitute(it, authority, cand) else it }
        if (pred != null && pred >= s2) return false
        if (succ != null && s2 >= succ) return false
        if (u.all != null && s2 in u.all) return false
        return true
    }

    /**
     * Applies [replacements] (authority → same-length replacement) in place. Returns how many strings changed.
     * Verifies the result: the string table must still be strictly sorted.
     */
    fun patch(b: ByteArray, replacements: Map<String, String>): Int {
        if (replacements.isEmpty()) return 0
        val ss = strings(b)
        val changedIdx = ArrayList<Int>()
        for (r in ss) {
            for ((a, c) in replacements) {
                if (!refersTo(r.value, a)) continue
                if (c.length != a.length || c.any { it.code >= 0x80 }) throw DexFormatException("replacement must be same-length ASCII: $a")
                // The authority sits at char 0 (exact) or after "content://" (ASCII), so char offset == byte offset.
                val at = if (r.value == a) 0 else "content://".length
                val bytes = c.toByteArray(Charsets.US_ASCII)
                System.arraycopy(bytes, 0, b, r.dataOff + at, bytes.size)
                changedIdx += r.index
                break
            }
        }
        if (changedIdx.isNotEmpty()) {
            val after = strings(b)
            for (i in changedIdx) {
                val v = after[i].value
                if (i > 0 && after[i - 1].value >= v) throw DexFormatException("string order broken before #$i")
                if (i + 1 < after.size && v >= after[i + 1].value) throw DexFormatException("string order broken after #$i")
            }
            fixHeader(b)
        }
        val changed = changedIdx.size
        return changed
    }
}
