package com.milad.micloner.engine

/**
 * v1.7.0: minimal reader for bundletool's `toc.pb` (BuildApksResult, bundletool commands.proto). Only the fields needed to
 * choose a split set are read: Variant(1) → VariantTargeting(1) → SdkVersionTargeting(1) → SdkVersion(1).min(1).value(1),
 * Variant(1) → ApkSet(2) → ApkDescription(2) → path(2) + split_apk_metadata(3), Variant.variant_number(3).
 * Any malformed input throws [IllegalArgumentException]; callers fall back to file-name rules.
 */
class BundleToc(val variants: List<Variant>) {
    data class Variant(val number: Int, val minSdk: Int, val paths: List<String>, val splitPaths: List<String>)

    /** The split variant for [sdkInt]: highest minimum SDK not above the device; otherwise the lowest one. */
    fun pick(sdkInt: Int): Variant? {
        val split = variants.filter { it.splitPaths.isNotEmpty() }
        if (split.isEmpty()) return null
        return split.filter { it.minSdk <= sdkInt }.maxByOrNull { it.minSdk } ?: split.minByOrNull { it.minSdk }
    }

    companion object {
        fun parse(b: ByteArray): BundleToc {
            val out = ArrayList<Variant>()
            for ((f, v) in fields(b, 0, b.size)) if (f == 1 && v is IntRange) out += variant(b, v)
            return BundleToc(out)
        }

        private fun variant(b: ByteArray, r: IntRange): Variant {
            var number = 0; var minSdk = 0
            val paths = ArrayList<String>(); val splitPaths = ArrayList<String>()
            for ((f, v) in fields(b, r.first, r.last + 1)) when {
                f == 1 && v is IntRange -> minSdk = sdkMin(b, v) ?: minSdk
                f == 3 && v is Long -> number = v.toInt()
                f == 2 && v is IntRange -> for ((f2, v2) in fields(b, v.first, v.last + 1)) {
                    if (f2 != 2 || v2 !is IntRange) continue
                    var path: String? = null; var isSplit = false
                    for ((f3, v3) in fields(b, v2.first, v2.last + 1)) {
                        if (f3 == 2 && v3 is IntRange) path = String(b, v3.first, v3.last + 1 - v3.first, Charsets.UTF_8)
                        if (f3 == 3) isSplit = true
                    }
                    if (path != null) { paths += path; if (isSplit) splitPaths += path }
                }
            }
            return Variant(number, minSdk, paths, splitPaths)
        }

        /** VariantTargeting → sdk_version_targeting(1) → value(1) → min(1) → value(1). */
        private fun sdkMin(b: ByteArray, r: IntRange): Int? {
            val sdkT = sub(b, r, 1) ?: return null
            val value = sub(b, sdkT, 1) ?: return null
            val min = sub(b, value, 1) ?: return 0
            for ((f, v) in fields(b, min.first, min.last + 1)) if (f == 1 && v is Long) return v.toInt()
            return 0
        }

        private fun sub(b: ByteArray, r: IntRange, field: Int): IntRange? {
            for ((f, v) in fields(b, r.first, r.last + 1)) if (f == field && v is IntRange) return v
            return null
        }

        /** Field number → Long (varint / fixed) or IntRange (length-delimited, inclusive byte range). */
        private fun fields(b: ByteArray, from: Int, to: Int): List<Pair<Int, Any>> {
            require(from in 0..b.size && to in from..b.size) { "range" }
            val res = ArrayList<Pair<Int, Any>>()
            var i = from
            fun varint(): Long {
                var r = 0L; var s = 0
                while (true) {
                    require(i < to && s < 64) { "varint" }
                    val c = b[i++].toInt() and 0xff
                    r = r or ((c and 0x7f).toLong() shl s); s += 7
                    if (c < 0x80) return r
                }
            }
            while (i < to) {
                val key = varint(); val f = (key ushr 3).toInt(); val t = (key and 7).toInt()
                require(f > 0) { "field 0" }
                when (t) {
                    0 -> res += f to varint()
                    1 -> { require(i + 8 <= to) { "fixed64" }; i += 8; res += f to 0L }
                    5 -> { require(i + 4 <= to) { "fixed32" }; i += 4; res += f to 0L }
                    2 -> { val l = varint(); require(l >= 0 && i + l <= to) { "length" }; res += f to (i until (i + l.toInt())); i += l.toInt() }
                    else -> throw IllegalArgumentException("wire type $t")
                }
            }
            return res
        }
    }
}
