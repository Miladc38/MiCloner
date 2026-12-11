package com.milad.micloner.engine

/**
 * v1.7.5: the pure rules behind the launcher folders of the Clones tab (unit-tested on the JVM; the app's
 * FolderStore delegates here).
 *
 *  - Every clone starts in its source app's folder `src:<package>`; an explicit assignment (clone → folder id, or
 *    [NONE] for "no folder") wins.
 *  - A source-app folder that only exists because two clones share an app shows from two clones. As soon as the
 *    user put a clone there on purpose (Move to folder, Edit folder, a selection), it shows from one clone too,
 *    so moving a single clone into a folder always gives a visible folder.
 *  - A folder of the user's own (`u:<id>`) shows from one clone.
 *  - Folder colours: a user-chosen colour wins; otherwise a colour taken from the app icon (vivid, never white or
 *    grey), or a stable colour from a fixed palette picked by the folder id.
 */
object FolderRules {
    const val NONE = "-"

    fun autoId(sourcePackage: String) = "src:$sourcePackage"
    fun isAuto(id: String) = id.startsWith("src:")
    fun sourceOf(id: String) = if (isAuto(id)) id.removePrefix("src:") else null

    /** The folder a clone sits in, or null for a plain tile. */
    fun folderOf(clonePackage: String, sourcePackage: String, assign: Map<String, String>, ungroupedAuto: (String) -> Boolean): String? {
        assign[clonePackage]?.let { return if (it == NONE) null else it }
        val auto = autoId(sourcePackage)
        return if (ungroupedAuto(auto)) null else auto
    }

    /** True when at least one of [members] was put into [id] on purpose. */
    fun hasExplicit(id: String, members: Collection<String>, assign: Map<String, String>): Boolean = members.any { assign[it] == id }

    /** How many clones a folder needs before it shows as a folder (see the class comment). */
    fun minMembers(id: String, members: Collection<String>, assign: Map<String, String>): Int =
        if (!isAuto(id) || hasExplicit(id, members, assign)) 1 else 2

    fun shows(id: String, members: Collection<String>, assign: Map<String, String>): Boolean =
        members.isNotEmpty() && members.size >= minMembers(id, members, assign)

    /** Assignment after "Move to folder" for one or many clones ([id] null = no folder). */
    fun moveTo(assign: Map<String, String>, clones: Collection<String>, id: String?): Map<String, String> {
        val a = assign.toMutableMap()
        clones.forEach { a[it] = id ?: NONE }
        return a
    }

    // ---- colours --------------------------------------------------------------------------------------------------

    /** Vivid, readable folder colours (no white, no grey); used when the icon gives nothing usable. */
    val PALETTE: List<Int> = listOf(
        0xFF3F5BD8.toInt(), 0xFF1FA89B.toInt(), 0xFFE39B12.toInt(), 0xFFE0566F.toInt(), 0xFF8E5BD8.toInt(),
        0xFF2F8F5B.toInt(), 0xFF3B8EDB.toInt(), 0xFFD9653B.toInt(), 0xFFC2459A.toInt(), 0xFF5B8C1E.toInt(),
    )

    /** A stable palette colour for [key] (same key → same colour on every phone and every start). */
    fun hashed(key: String): Int {
        var h = 0x811C9DC5.toInt()
        for (ch in key) { h = h xor ch.code; h *= 0x01000193 }
        return PALETTE[(h ushr 1) % PALETTE.size]
    }

    /**
     * Turns an icon colour into a folder colour: null when it is too grey (saturation below 0.22) or nearly white /
     * black, else the same hue with saturation at least 0.5 and lightness clamped to 0.38…0.58, so it reads well
     * as a tint in light and dark themes.
     */
    fun normalize(argb: Int): Int? {
        val r = (argb shr 16 and 0xFF) / 255f; val g = (argb shr 8 and 0xFF) / 255f; val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val l = (max + min) / 2f
        val d = max - min
        if (d < 0.0001f) return null
        val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        if (s < 0.22f || l > 0.94f || l < 0.06f) return null
        var h = when (max) { r -> ((g - b) / d) % 6f; g -> (b - r) / d + 2f; else -> (r - g) / d + 4f } * 60f
        if (h < 0) h += 360f
        return hsl(h, s.coerceIn(0.5f, 0.85f), l.coerceIn(0.38f, 0.58f))
    }

    /** First usable colour of [candidates] (icon swatches, most vivid first), else [hashed] of [key]. */
    fun pick(candidates: List<Int>, key: String): Int = candidates.firstNotNullOfOrNull { normalize(it) } ?: hashed(key)

    fun hsl(h: Float, s: Float, l: Float): Int {
        val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
        val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0f); h < 120 -> Triple(x, c, 0f); h < 180 -> Triple(0f, c, x)
            h < 240 -> Triple(0f, x, c); h < 300 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = ((v + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
