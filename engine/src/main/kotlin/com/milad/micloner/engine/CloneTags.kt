package com.milad.micloner.engine

/**
 * v1.4.1 (research/12 #1) — light-weight tags on clones (several per clone, unlike the one colour group).
 * Pure helpers so the rules are unit-tested: trimming, length, duplicates (case-insensitive), count.
 */
object CloneTags {
    const val MAX_TAGS = 8
    const val MAX_LEN = 24

    fun normalize(tag: String): String? {
        val t = tag.replace(Regex("\\s+"), " ").trim().trimStart('#').trim()
        if (t.isEmpty()) return null
        return t.take(MAX_LEN).trim()
    }

    /** Clean, de-duplicated (first spelling wins), at most [MAX_TAGS]. */
    fun clean(tags: Collection<String>): List<String> {
        val seen = HashSet<String>(); val out = ArrayList<String>()
        for (t in tags) {
            val n = normalize(t) ?: continue
            if (seen.add(n.lowercase())) out += n
            if (out.size == MAX_TAGS) break
        }
        return out
    }

    /** Parses free text ("work, games  #2fa") into tags: comma, Persian comma or newline separated. */
    fun parse(text: String): List<String> = clean(text.split(',', '،', '\n', ';'))

    /** All tags in use, sorted case-insensitively (for the filter chips). */
    fun all(perClone: Collection<List<String>>): List<String> =
        perClone.flatten().mapNotNull(::normalize).distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    /** true when the clone carries every selected tag (AND filter; empty selection matches everything). */
    fun matches(cloneTags: Collection<String>, selected: Collection<String>): Boolean {
        if (selected.isEmpty()) return true
        val have = cloneTags.mapTo(HashSet()) { it.lowercase() }
        return selected.all { it.lowercase() in have }
    }
}
