package com.milad.micloner.engine

/**
 * v1.7.0 "Repackage – loader" (research/16): the stub.properties keys read by the clone's helper and the loader runtime
 * (cloneloader/Redirect.java). Maps are written as `old=new;old=new` (names never contain '=' or ';').
 */
object LoaderProps {
    const val ASSET = "assets/micloner/loader.dex"

    fun build(origPkg: String, authorities: Map<String, String>, permissions: Map<String, String>): Map<String, String> = linkedMapOf(
        "loader" to "1",
        "loader.orig" to origPkg,
        "loader.auth" to encode(authorities),
        "loader.perm" to encode(permissions),
    )

    fun encode(m: Map<String, String>): String =
        m.entries.filter { (k, v) -> k.isNotEmpty() && v.isNotEmpty() && k.none { it == '=' || it == ';' } && v.none { it == '=' || it == ';' } }
            .sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value}" }

    fun decode(s: String?): Map<String, String> {
        if (s.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in s.split(';')) {
            val i = pair.indexOf('=')
            if (i <= 0 || i == pair.length - 1) continue
            out[pair.substring(0, i)] = pair.substring(i + 1)
        }
        return out
    }
}
