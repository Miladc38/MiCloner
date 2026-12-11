package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.ValueType

/**
 * v1.3 (research/07 A.5): package-derived values in compiled `res/xml` files — account authenticator /
 * sync-adapter `accountType`, preference/shortcut `<intent targetPackage action>`, searchable
 * `searchSuggestAuthority`, `authorities`, contacts MIME types.
 *
 * Coupling rule: `accountType`, P-prefixed actions and MIME types are rewritten only when the dex rewrite of the
 * same strings succeeded ([coupled]); otherwise code and XML would disagree.
 */
class ResXmlRewriter(
    private val names: DerivedStrings,
    /** Manifest authority renames (old → new), used for authority-valued attributes. */
    private val authorities: Map<String, String>,
    private val coupled: Boolean,
    /** v1.7.2 "Local activities": only `targetPackage` (the app's own package → the clone's); everything else kept. */
    private val targetPackageOnly: Boolean = false,
) {
    class Hit(val file: String, val attr: String, val old: String, val new: String?)

    private val utf8 = names.oldPkg.toByteArray(Charsets.UTF_8)
    private val utf16 = names.oldPkg.toByteArray(Charsets.UTF_16LE)

    private fun contains(hay: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || hay.size < needle.size) return false
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }

    private fun newValue(attr: String, v: String): String? = if (targetPackageOnly) {
        if (attr == "targetPackage" && v == names.oldPkg) names.newPkg else null
    } else when (attr) {
        "accountType" -> if (coupled) names.rewrite(v) else null
        "contentAuthority" -> authorities[v]
        "searchSuggestAuthority", "authorities" -> v.split(';').joinToString(";") { a -> authorities[a.trim()] ?: names.rewrite(a.trim()) ?: a }.takeIf { it != v }
        "targetPackage" -> if (v == names.oldPkg) names.newPkg else null
        "action", "mimeType", "category" -> if (coupled) names.rewrite(v) else null
        else -> null
    }

    /** Rewrites every affected compiled XML under res/ of [module]. Returns what was found (and changed). */
    fun rewrite(module: ApkModule): List<Hit> {
        val hits = ArrayList<Hit>()
        val files = module.zipEntryMap.listInputSources().map { it.alias }
            .filter { it.startsWith("res/") && it.endsWith(".xml") }
        for (path in files) {
            val src = module.getInputSource(path) ?: continue
            val bytes = runCatching { src.openStream().use { it.readBytes() } }.getOrNull() ?: continue
            if (bytes.size < 8 || bytes[0].toInt() != 0x03 || bytes[1].toInt() != 0x00) continue // not binary XML
            if (!contains(bytes, utf8) && !contains(bytes, utf16)) continue
            val doc = ResXmlDocument()
            try { doc.readBytes(bytes.inputStream()) } catch (t: Throwable) { continue }
            var changed = false
            val it = doc.recursiveAttributes()
            val attrs = ArrayList<ResXmlAttribute>()
            while (it.hasNext()) attrs += it.next() as ResXmlAttribute
            for (a in attrs) {
                if (a.valueType != ValueType.STRING) continue
                val v = a.valueAsString ?: continue
                if (!v.contains(names.oldPkg)) continue
                val attr = (a.name ?: "").substringAfter(':')
                val n = newValue(attr, v)
                hits += Hit(path, attr, v, n)
                if (n != null && n != v) { a.setValueAsString(n); changed = true }
            }
            if (changed) {
                doc.refreshFull()
                val out = doc.bytes
                // verification: re-parse
                ResXmlDocument().readBytes(out.inputStream())
                val method = src.method
                module.removeInputSource(path)
                module.add(ByteInputSource(out, path).apply { this.method = method })
            }
        }
        return hits
    }
}

/** v1.3 (research/07 A.6): package strings inside native libraries — scan + report; optional same-length patch. */
object NativeLibs {
    class Hit(val lib: String, val kind: String, val offset: Int)

    /** Occurrences of the package as a C string, a data path or `P:proc`. JNI paths (`a/b/c`) never match. */
    fun scan(name: String, b: ByteArray, pkg: String): List<Hit> {
        val needle = pkg.toByteArray(Charsets.US_ASCII)
        val out = ArrayList<Hit>()
        var i = 0
        while (i <= b.size - needle.size) {
            var ok = true
            for (j in needle.indices) if (b[i + j] != needle[j]) { ok = false; break }
            if (!ok) { i++; continue }
            val before = if (i == 0) 0 else b[i - 1].toInt()
            val after = if (i + needle.size >= b.size) 0 else b[i + needle.size].toInt()
            val kind = when {
                before == 0 && after == 0 -> "exact"
                before == '/'.code && after == '/'.code && i >= 11 && String(b, i - 11, 11, Charsets.ISO_8859_1).endsWith("/data/data/") -> "data-path"
                before == 0 && after == ':'.code -> "process"
                else -> null
            }
            if (kind != null) out += Hit(name, kind, i)
            i += needle.size
        }
        return out
    }

    /** Same-length in-place patch of the hits from [scan]. Returns the number of patched occurrences. */
    fun patch(b: ByteArray, hits: List<Hit>, newPkg: String): Int {
        val n = newPkg.toByteArray(Charsets.US_ASCII)
        var c = 0
        for (h in hits) { System.arraycopy(n, 0, b, h.offset, n.size); c++ }
        return c
    }
}
