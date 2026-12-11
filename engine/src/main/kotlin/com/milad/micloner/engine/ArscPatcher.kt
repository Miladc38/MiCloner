package com.milad.micloner.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal, byte-exact editor for `resources.arsc` (research/06).
 *
 * Why not ARSCLib: re-serialising a table through ARSCLib 1.4.0 truncates the `ResTable_typeSpec` of sparse
 * types to the number of *present* entries (Plus Messenger: string spec 65535 → 13352, drawable 2600 → 556), so
 * tens of thousands of resources lose their configuration flags, and it reorders type chunks. Everything here
 * keeps the original bytes and only:
 *  - overwrites the 128-char package name field in place ([renamePackage]);
 *  - appends one file-based entry (the clone icon) — new strings at the end of the pools, one spec extended,
 *    one new dense type chunk per density placed right after the type's last chunk ([addFileEntry]).
 */
object ArscPatcher {
    private const val RES_STRING_POOL = 0x0001
    private const val RES_TABLE = 0x0002
    private const val RES_TABLE_PACKAGE = 0x0200
    private const val RES_TABLE_TYPE = 0x0201
    private const val RES_TABLE_TYPE_SPEC = 0x0202
    private const val UTF8_FLAG = 0x100
    private const val SORTED_FLAG = 0x1
    const val CONFIG_DENSITY = 0x0100

    class ArscException(msg: String) : Exception(msg)

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
    private fun u32(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
        ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)
    private fun put16(b: ByteArray, o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte() }
    private fun put32(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte(); b[o + 2] = (v shr 16).toByte(); b[o + 3] = (v shr 24).toByte()
    }

    private class Chunk(val off: Int, val type: Int, val headerSize: Int, val size: Int)

    private fun children(b: ByteArray, start: Int, end: Int): List<Chunk> {
        val out = ArrayList<Chunk>()
        var o = start
        while (o + 8 <= end) {
            val t = u16(b, o); val hs = u16(b, o + 2); val sz = u32(b, o + 4)
            if (sz < 8 || o + sz > end) throw ArscException("bad chunk at $o (type ${t.toString(16)}, size $sz)")
            out += Chunk(o, t, hs, sz)
            o += sz
        }
        return out
    }

    private fun table(b: ByteArray): Chunk {
        if (b.size < 12 || u16(b, 0) != RES_TABLE) throw ArscException("not a resource table")
        return Chunk(0, RES_TABLE, u16(b, 2), u32(b, 4))
    }

    /** Package chunks of the table: (id, name, offset). */
    fun packages(b: ByteArray): List<Triple<Int, String, Int>> {
        val t = table(b)
        return children(b, t.headerSize, minOf(t.size, b.size)).filter { it.type == RES_TABLE_PACKAGE }.map { c ->
            val id = u32(b, c.off + 8)
            val sb = StringBuilder()
            var i = 0
            while (i < 128) { val ch = u16(b, c.off + 12 + i * 2); if (ch == 0) break; sb.append(ch.toChar()); i++ }
            Triple(id, sb.toString(), c.off)
        }
    }

    /**
     * Writes [newName] into the name field of every package whose name is [oldName] (or of package 0x7f when
     * [oldName] is null). The table stays byte-identical otherwise. Returns the number of packages renamed.
     */
    fun renamePackage(b: ByteArray, oldName: String?, newName: String): Int {
        if (newName.length >= 128) throw ArscException("package name too long")
        var n = 0
        for ((id, name, off) in packages(b)) {
            if (if (oldName != null) name == oldName else id == 0x7f) {
                for (i in 0 until 128) put16(b, off + 12 + i * 2, if (i < newName.length) newName[i].code else 0)
                n++
            }
        }
        if (oldName != null) renameLibraryEntries(b, oldName, newName)
        return n
    }

    private const val RES_TABLE_LIBRARY = 0x0203

    /**
     * v1.6.0: `RES_TABLE_LIBRARY_TYPE` chunks map package names to ids for dynamic references (shared libraries,
     * feature splits). An entry naming the app's own package must follow the rename, otherwise AssetManager2 can no
     * longer match it to the loaded package. In place, same 128-char field. Returns the number of entries renamed.
     */
    fun renameLibraryEntries(b: ByteArray, oldName: String, newName: String): Int {
        var n = 0
        val t = table(b)
        for (pkg in children(b, t.headerSize, minOf(t.size, b.size)).filter { it.type == RES_TABLE_PACKAGE }) {
            val kids = runCatching { children(b, pkg.off + pkg.headerSize, pkg.off + pkg.size) }.getOrNull() ?: continue
            for (lib in kids.filter { it.type == RES_TABLE_LIBRARY }) {
                val count = u32(b, lib.off + 8)
                var e = lib.off + lib.headerSize
                for (k in 0 until count) {
                    if (e + 4 + 256 > lib.off + lib.size) break
                    val sb = StringBuilder()
                    var i = 0
                    while (i < 128) { val ch = u16(b, e + 4 + i * 2); if (ch == 0) break; sb.append(ch.toChar()); i++ }
                    if (sb.toString() == oldName) {
                        for (j in 0 until 128) put16(b, e + 4 + j * 2, if (j < newName.length) newName[j].code else 0)
                        n++
                    }
                    e += 4 + 256
                }
            }
        }
        return n
    }

    /** Library entries (id, name) of every package, for tests and reports. */
    fun libraryEntries(b: ByteArray): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        val t = table(b)
        for (pkg in children(b, t.headerSize, minOf(t.size, b.size)).filter { it.type == RES_TABLE_PACKAGE }) {
            val kids = runCatching { children(b, pkg.off + pkg.headerSize, pkg.off + pkg.size) }.getOrNull() ?: continue
            for (lib in kids.filter { it.type == RES_TABLE_LIBRARY }) {
                var e = lib.off + lib.headerSize
                repeat(u32(b, lib.off + 8)) {
                    val sb = StringBuilder(); var i = 0
                    while (i < 128) { val ch = u16(b, e + 4 + i * 2); if (ch == 0) break; sb.append(ch.toChar()); i++ }
                    out += u32(b, e) to sb.toString(); e += 4 + 256
                }
            }
        }
        return out
    }

    /**
     * v1.6.0: same-length, in-place rewrite of strings in the table's global value pool (the first string pool of
     * the table). Offsets, lengths and every other byte stay as they are, so the table is still byte-exact apart from
     * the changed characters. [f] returns the new value or null; values whose replacement differs in length (in UTF-16
     * units and, for UTF-8 pools, in bytes) are skipped. Returns (old, new) for every string changed.
     */
    fun rewriteGlobalStrings(b: ByteArray, f: (String) -> String?): List<Pair<String, String>> {
        val t = table(b)
        val poolChunk = children(b, t.headerSize, minOf(t.size, b.size)).firstOrNull { it.type == RES_STRING_POOL } ?: return emptyList()
        val pool = Pool(b, poolChunk)
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until pool.count) {
            val old = runCatching { pool.get(i) }.getOrNull() ?: continue
            val new = f(old) ?: continue
            if (new == old || new.length != old.length) continue
            val base = poolChunk.off + pool.stringsStart
            var p = base + u32(b, poolChunk.off + poolChunk.headerSize + i * 4)
            if (pool.utf8) {
                val ob = old.toByteArray(Charsets.UTF_8); val nb = new.toByteArray(Charsets.UTF_8)
                if (ob.size != nb.size) continue
                p += if (b[p].toInt() and 0x80 != 0) 2 else 1
                p += if (b[p].toInt() and 0x80 != 0) 2 else 1
                System.arraycopy(nb, 0, b, p, nb.size)
            } else {
                val len = u16(b, p)
                p += if (len and 0x8000 != 0) 4 else 2
                for (k in new.indices) put16(b, p + k * 2, new[k].code)
            }
            out += old to new
        }
        return out
    }

    // ------------------------------------------------------------------------------------------- string pools

    private class Pool(val b: ByteArray, val c: Chunk) {
        val count = u32(b, c.off + 8)
        val styleCount = u32(b, c.off + 12)
        val flags = u32(b, c.off + 16)
        val stringsStart = u32(b, c.off + 20)
        val stylesStart = u32(b, c.off + 24)
        val utf8 = flags and UTF8_FLAG != 0

        fun get(i: Int): String {
            val base = c.off + stringsStart
            var p = base + u32(b, c.off + c.headerSize + i * 4)
            return if (utf8) {
                p += if (b[p].toInt() and 0x80 != 0) 2 else 1              // utf16 length
                var len = b[p].toInt() and 0xff
                if (len and 0x80 != 0) { len = ((len and 0x7f) shl 8) or (b[p + 1].toInt() and 0xff); p += 2 } else p += 1
                String(b, p, len, Charsets.UTF_8)
            } else {
                var len = u16(b, p)
                if (len and 0x8000 != 0) { len = ((len and 0x7fff) shl 16) or u16(b, p + 2); p += 4 } else p += 2
                val sb = StringBuilder(len)
                for (k in 0 until len) sb.append(u16(b, p + k * 2).toChar())
                sb.toString()
            }
        }

        fun indexOf(s: String): Int { for (i in 0 until count) if (get(i) == s) return i; return -1 }

        /** New pool chunk bytes with [extra] appended (existing offsets and data untouched). */
        fun withAppended(extra: List<String>): ByteArray {
            val enc = ByteArrayOutputStream()
            val newOffsets = ArrayList<Int>()
            val stringsEnd = if (styleCount > 0) stylesStart else c.size
            val oldDataLen = stringsEnd - stringsStart
            for (s in extra) {
                newOffsets += oldDataLen + enc.size()
                if (utf8) {
                    val bytes = s.toByteArray(Charsets.UTF_8)
                    writeLen8(enc, s.length); writeLen8(enc, bytes.size); enc.write(bytes); enc.write(0)
                } else {
                    writeLen16(enc, s.length)
                    for (ch in s) { enc.write(ch.code and 0xff); enc.write(ch.code shr 8) }
                    enc.write(0); enc.write(0)
                }
            }
            while (enc.size() % 4 != 0) enc.write(0)
            val add = enc.toByteArray()
            val hs = c.headerSize
            val out = ByteArrayOutputStream()
            val header = b.copyOfRange(c.off, c.off + hs)
            val newStringsStart = stringsStart + extra.size * 4
            val newStylesStart = if (styleCount > 0) stylesStart + extra.size * 4 + add.size else 0
            val newSize = c.size + extra.size * 4 + add.size
            put32(header, 4, newSize)
            put32(header, 8, count + extra.size)
            put32(header, 16, flags and SORTED_FLAG.inv())
            put32(header, 20, newStringsStart)
            put32(header, 24, newStylesStart)
            out.write(header)
            out.write(b, c.off + hs, count * 4)                          // old string offsets
            val nb = ByteArray(extra.size * 4); newOffsets.forEachIndexed { i, v -> put32(nb, i * 4, v) }
            out.write(nb)                                                 // new string offsets
            out.write(b, c.off + hs + count * 4, styleCount * 4)        // style offsets
            // anything between the offset arrays and stringsStart (normally nothing)
            val gapStart = c.off + hs + (count + styleCount) * 4
            out.write(b, gapStart, c.off + stringsStart - gapStart)
            out.write(b, c.off + stringsStart, oldDataLen)              // old string data
            out.write(add)                                                // new string data
            if (styleCount > 0) out.write(b, c.off + stylesStart, c.size - stylesStart)
            val r = out.toByteArray()
            if (r.size != newSize) throw ArscException("pool size mismatch ${r.size} != $newSize")
            return r
        }

        private fun writeLen8(o: ByteArrayOutputStream, n: Int) {
            if (n > 0x7f) { o.write(((n shr 8) and 0x7f) or 0x80); o.write(n and 0xff) } else o.write(n)
        }
        private fun writeLen16(o: ByteArrayOutputStream, n: Int) {
            if (n > 0x7fff) { val hi = ((n shr 16) and 0x7fff) or 0x8000; o.write(hi and 0xff); o.write(hi shr 8); o.write(n and 0xff); o.write((n shr 8) and 0xff) }
            else { o.write(n and 0xff); o.write(n shr 8) }
        }
    }

    // ---------------------------------------------------------------------------------------- package parsing

    private class Pkg(val b: ByteArray, val c: Chunk) {
        val id = u32(b, c.off + 8)
        val typeStringsOff = u32(b, c.off + 268)
        val keyStringsOff = u32(b, c.off + 276)
        val kids = children(b, c.off + c.headerSize, c.off + c.size)
        val typePool = kids.first { it.off == c.off + typeStringsOff && it.type == RES_STRING_POOL }.let { Pool(b, it) }
        val keyPool = kids.first { it.off == c.off + keyStringsOff && it.type == RES_STRING_POOL }.let { Pool(b, it) }

        fun typeId(name: String): Int { val i = typePool.indexOf(name); return if (i < 0) -1 else i + 1 }
        fun spec(typeId: Int): Chunk? = kids.firstOrNull { it.type == RES_TABLE_TYPE_SPEC && (b[it.off + 8].toInt() and 0xff) == typeId }
        fun types(typeId: Int): List<Chunk> = kids.filter { it.type == RES_TABLE_TYPE && (b[it.off + 8].toInt() and 0xff) == typeId }
    }

    private fun mainPackage(b: ByteArray): Pkg {
        val t = table(b)
        val pkgs = children(b, t.headerSize, minOf(t.size, b.size)).filter { it.type == RES_TABLE_PACKAGE }
        val c = pkgs.firstOrNull { u32(b, it.off + 8) == 0x7f } ?: pkgs.firstOrNull() ?: throw ArscException("no package")
        return Pkg(b, c)
    }

    /** v1.3: UI languages the app ships (BCP-47, from ResTable_config language/country of package 0x7f). */
    fun locales(b: ByteArray): Set<String> {
        val pkg = mainPackage(b)
        val out = java.util.TreeSet<String>()
        for (c in pkg.kids) {
            if (c.type != RES_TABLE_TYPE) continue
            val cfg = c.off + 20
            if (u32(b, cfg) < 12) continue
            val l0 = b[cfg + 8].toInt() and 0xff; val l1 = b[cfg + 9].toInt() and 0xff
            if (l0 == 0 || (l0 and 0x80) != 0) continue
            val lang = "" + l0.toChar() + l1.toChar()
            if (!lang.all { it in 'a'..'z' }) continue
            val c0 = b[cfg + 10].toInt() and 0xff; val c1 = b[cfg + 11].toInt() and 0xff
            val country = if (c0 != 0 && (c0 and 0x80) == 0) "" + c0.toChar() + c1.toChar() else ""
            out += if (country.length == 2 && country.all { it in 'A'..'Z' }) "$lang-$country" else lang
        }
        return out
    }

    /** Entry count of the type spec named [typeName] in package 0x7f (0 if absent). */
    fun specEntryCount(b: ByteArray, typeName: String): Int {
        val p = mainPackage(b)
        val tid = p.typeId(typeName)
        if (tid <= 0) return 0
        val s = p.spec(tid) ?: return 0
        return u32(b, s.off + 12)
    }

    fun hasType(b: ByteArray, typeName: String): Boolean = mainPackage(b).typeId(typeName) > 0

    /** Type id (1-based) of [typeName] in package 0x7f, or -1. */
    fun typeId(b: ByteArray, typeName: String): Int = mainPackage(b).typeId(typeName)

    /** Resolves a string resource's default (or first) value; read-only. */
    fun stringValue(b: ByteArray, resId: Int): String? {
        val p = mainPackage(b)
        if ((resId ushr 24) != p.id) return null
        val tid = (resId shr 16) and 0xff; val eid = resId and 0xffff
        val t = table(b)
        val global = Pool(b, children(b, t.headerSize, t.size).first { it.type == RES_STRING_POOL })
        val types = p.types(tid)
        val ordered = types.sortedBy { if (isDefaultConfig(b, it)) 0 else 1 }
        for (c in ordered) {
            val off = entryOffset(b, c, eid) ?: continue
            val entries = c.off + u32(b, c.off + 16)
            val e = entries + off
            val esize = u16(b, e); val eflags = u16(b, e + 2)
            if (eflags and 0x0001 != 0 || eflags and 0x0008 != 0) continue // complex or compact: not a plain string
            val v = e + esize
            if ((b[v + 3].toInt() and 0xff) == 0x03) return global.get(u32(b, v + 4))
        }
        return null
    }

    /**
     * v1.7.8: every plain string value of type "string" in package 0x7f, in every configuration (language splits carry
     * their own table), as (resource id, text). Read-only; complex (styled/plural) entries are skipped.
     */
    fun stringEntries(b: ByteArray): List<Pair<Int, String>> {
        val p = mainPackage(b)
        val tid = p.typeId("string")
        if (tid <= 0) return emptyList()
        val t = table(b)
        val global = Pool(b, children(b, t.headerSize, t.size).first { it.type == RES_STRING_POOL })
        val out = ArrayList<Pair<Int, String>>()
        for (c in p.types(tid)) {
            val flags = b[c.off + 9].toInt() and 0xff
            val count = u32(b, c.off + 12)
            val idx = c.off + c.headerSize
            val entries = c.off + u32(b, c.off + 16)
            val pairs = ArrayList<Pair<Int, Int>>()
            if (flags and 0x01 != 0) for (i in 0 until count) pairs += u16(b, idx + i * 4) to u16(b, idx + i * 4 + 2) * 4
            else if (flags and 0x02 != 0) for (i in 0 until count) { val o = u16(b, idx + i * 2); if (o != 0xffff) pairs += i to o * 4 }
            else for (i in 0 until count) { val o = u32(b, idx + i * 4); if (o != -1) pairs += i to o }
            for ((eid, off) in pairs) {
                val e = entries + off
                if (e + 8 > c.off + c.size) continue
                val eflags = u16(b, e + 2)
                val strIndex = when {
                    eflags and 0x0008 != 0 -> if (((eflags shr 8) and 0xff) == 0x03) u32(b, e + 4) else -1   // compact entry
                    eflags and 0x0001 != 0 -> -1                                                           // complex
                    else -> { val v = e + u16(b, e); if ((b[v + 3].toInt() and 0xff) == 0x03) u32(b, v + 4) else -1 }
                }
                if (strIndex < 0 || strIndex >= global.count) continue
                val s = runCatching { global.get(strIndex) }.getOrNull() ?: continue
                out += ((p.id shl 24) or (tid shl 16) or eid) to s
            }
        }
        return out
    }

    private fun isDefaultConfig(b: ByteArray, c: Chunk): Boolean {
        val cfgSize = u32(b, c.off + 20)
        for (i in 4 until cfgSize) if (b[c.off + 20 + i].toInt() != 0) return false
        return true
    }

    private fun entryOffset(b: ByteArray, c: Chunk, eid: Int): Int? {
        val flags = b[c.off + 9].toInt() and 0xff
        val count = u32(b, c.off + 12)
        val idx = c.off + c.headerSize
        if (flags and 0x01 != 0) { // sparse: (u16 idx, u16 offset/4) sorted
            for (i in 0 until count) {
                val k = u16(b, idx + i * 4)
                if (k == eid) return u16(b, idx + i * 4 + 2) * 4
                if (k > eid) return null
            }
            return null
        }
        if (eid >= count) return null
        return if (flags and 0x02 != 0) {
            val o = u16(b, idx + eid * 2); if (o == 0xffff) null else o * 4
        } else {
            val o = u32(b, idx + eid * 4); if (o == -1) null else o
        }
    }

    /** One density variant of a new file resource. [density] 0 = default config; [sdk] -1 = aapt's default (v4 for densities). */
    class FileVariant(val density: Int, val path: String, val sdk: Int = -1)
    const val DENSITY_ANY = 0xfffe
    const val CONFIG_VERSION = 0x0400

    /**
     * Appends a new entry [name] of type [typeName] at [entryIndex] (caller picks an index above the spec count of
     * the base AND every split, so no split-only resource can share its id) with one file per density.
     * Returns the new table bytes and the resource id.
     */
    fun addFileEntry(b: ByteArray, typeName: String, name: String, entryIndex: Int, variants: List<FileVariant>): Pair<ByteArray, Int> {
        require(variants.isNotEmpty())
        val t = table(b)
        val top = children(b, t.headerSize, minOf(t.size, b.size))
        val globalChunk = top.first { it.type == RES_STRING_POOL }
        val global = Pool(b, globalChunk)
        val p = mainPackage(b)
        val tid = p.typeId(typeName)
        if (tid <= 0) throw ArscException("type $typeName not in table")
        val spec = p.spec(tid) ?: throw ArscException("no spec for $typeName")
        val oldCount = u32(b, spec.off + 12)
        if (entryIndex < oldCount) throw ArscException("entry index $entryIndex inside existing spec ($oldCount)")
        if (entryIndex > 0xfffe) throw ArscException("entry index too large")

        // 1) global pool: file paths
        val firstValue = global.count
        val newGlobal = global.withAppended(variants.map { it.path })
        // 2) key pool: entry name
        val keyIndex = p.keyPool.count
        val newKeys = p.keyPool.withAppended(listOf(name))
        // 3) spec: extend to entryIndex + 1, density flag on the new entry, typesCount += variants
        val specOut = ByteArray(spec.headerSize + (entryIndex + 1) * 4)
        System.arraycopy(b, spec.off, specOut, 0, spec.headerSize + oldCount * 4)
        put16(specOut, 0, RES_TABLE_TYPE_SPEC)
        put32(specOut, 4, specOut.size)
        put16(specOut, 10, u16(b, spec.off + 10) + variants.size)
        put32(specOut, 12, entryIndex + 1)
        put32(specOut, spec.headerSize + entryIndex * 4,
            (if (variants.any { it.density != 0 }) CONFIG_DENSITY else 0) or (if (variants.any { it.sdk >= 0 }) CONFIG_VERSION else 0))
        // 4) new dense type chunks, config template copied from an existing chunk of this table
        val template = p.kids.firstOrNull { it.type == RES_TABLE_TYPE }
            ?: throw ArscException("table has no type chunk")
        val cfgSize = u32(b, template.off + 20)
        val newTypes = ByteArrayOutputStream()
        for (v in variants) {
            val headerSize = 20 + cfgSize
            val count = entryIndex + 1
            val entriesStart = headerSize + count * 4
            val size = entriesStart + 16
            val c = ByteArray(size)
            put16(c, 0, RES_TABLE_TYPE); put16(c, 2, headerSize); put32(c, 4, size)
            c[8] = tid.toByte(); c[9] = 0; put32(c, 12, count); put32(c, 16, entriesStart)
            put32(c, 20, cfgSize)
            if (v.density != 0) {
                put16(c, 20 + 14, v.density)      // ResTable_config.density
                put16(c, 20 + 24, 4)              // sdkVersion 4, like aapt's drawable-xxhdpi-v4
            }
            if (v.sdk >= 0) put16(c, 20 + 24, v.sdk) // e.g. mipmap-anydpi-v26
            for (i in 0 until count) put32(c, headerSize + i * 4, -1)
            put32(c, headerSize + entryIndex * 4, 0)
            // ResTable_entry + Res_value (TYPE_STRING)
            put16(c, entriesStart, 8); put16(c, entriesStart + 2, 0); put32(c, entriesStart + 4, keyIndex)
            put16(c, entriesStart + 8, 8); c[entriesStart + 10] = 0; c[entriesStart + 11] = 0x03
            put32(c, entriesStart + 12, firstValue + variants.indexOf(v))
            newTypes.write(c)
        }
        val lastOfType = (p.types(tid).maxByOrNull { it.off } ?: spec)

        // Rebuild the package chunk.
        val pkgOut = ByteArrayOutputStream()
        pkgOut.write(b, p.c.off, p.c.headerSize)
        for (k in p.kids) {
            when {
                k.off == p.keyPool.c.off -> pkgOut.write(newKeys)
                k.off == spec.off -> pkgOut.write(specOut)
                else -> pkgOut.write(b, k.off, k.size)
            }
            if (k.off == lastOfType.off) pkgOut.write(newTypes.toByteArray())
        }
        val pkgBytes = pkgOut.toByteArray()
        put32(pkgBytes, 4, pkgBytes.size)
        // key pool offset may move only if it follows the type pool, which it does; recompute both offsets.
        // (type pool is unchanged and comes first, so typeStrings stays; keyStrings unchanged too since only its
        // content grew.)

        val out = ByteArrayOutputStream()
        out.write(b, 0, t.headerSize)
        for (k in top) {
            when {
                k.off == globalChunk.off -> out.write(newGlobal)
                k.off == p.c.off -> out.write(pkgBytes)
                else -> out.write(b, k.off, k.size)
            }
        }
        val r = out.toByteArray()
        put32(r, 4, r.size)
        // trailing bytes after the table chunk (should not exist) are dropped on purpose
        val resId = (p.id shl 24) or (tid shl 16) or entryIndex
        return r to resId
    }

    /** Debug helper: list of (typeName, specCount, typeChunkCount) for tests and diagnostics. */
    fun describe(b: ByteArray): List<Triple<String, Int, Int>> {
        val p = mainPackage(b)
        return (0 until p.typePool.count).mapNotNull { i ->
            val s = p.spec(i + 1) ?: return@mapNotNull null
            Triple(p.typePool.get(i), u32(b, s.off + 12), p.types(i + 1).size)
        }
    }

    @Suppress("unused")
    private fun le(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
}
