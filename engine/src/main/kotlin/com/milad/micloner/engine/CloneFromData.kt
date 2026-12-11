package com.milad.micloner.engine

import com.milad.micloner.stub.Json
import java.util.Base64

/**
 * v1.4.1 #24 — "Create a clone from a `.mcdata` file" (pure JVM, unit-tested).
 *
 * The encrypted archive's first entry (`MICLONER/manifest.json`) says which app the data belongs to. Files written by
 * Mi Cloner 1.4.1+ also carry the clone's own record (name, options, device profile, icon style …) under `clone` and
 * the launcher icon under `cloneIcon`, so the new clone comes back as it was. Older files only have the basics; the
 * clone is then built with the default options of a new clone.
 *
 * The planner decides the package of the new clone:
 *  1. the backup's own clone package when it is free on this phone (same package → same fixed signing key → the same
 *     ANDROID_ID as before, and data paths inside files still match);
 *  2. otherwise the first free name from [plan]'s `fallbacks` (compatible same-length name or `.cloneN`).
 */
object CloneFromData {

    data class Source(
        val clonePackage: String,
        val originalPackage: String,
        val label: String,
        val cloneIndex: Int,
        val versionCode: Long,
        val versionName: String?,
        val createdAt: String,
        /** The clone's record (app module's CloneRecord JSON) or null for files from Mi Cloner ≤ 1.4.0. */
        val record: String?,
        /** 192 px launcher icon (PNG) or null. */
        val iconPng: ByteArray?,
        /** {id,name,color} of the clone's colour group, or null. */
        val group: String?,
        val creatorVersion: String?,
    ) {
        val hasRecord: Boolean get() = record != null
    }

    data class Plan(
        val source: Source,
        val targetPackage: String,
        val samePackage: Boolean,
        /** Blocking problems: `original_missing`, `older_version`, `no_name`. */
        val blocks: List<String>,
        /** Notes: `new_package`, `no_options`. */
        val warnings: List<String>,
    )

    private val PKG = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /** @throws IllegalArgumentException("bad_manifest") when this is not a Mi Cloner app-data manifest. */
    fun parse(manifestJson: String): Source {
        val m = runCatching { Json.obj(Json.parse(manifestJson)) }.getOrNull() ?: throw IllegalArgumentException("bad_manifest")
        if (Json.str(m, "format") != "micloner-appdata") throw IllegalArgumentException("bad_manifest")
        val src = runCatching { Json.obj(m["source"]) }.getOrNull() ?: throw IllegalArgumentException("bad_manifest")
        val clonePkg = Json.str(src, "packageName").orEmpty()
        val original = Json.str(src, "originalPackage").orEmpty()
        if (!PKG.matches(clonePkg) || !PKG.matches(original)) throw IllegalArgumentException("bad_manifest")
        val record = m["clone"]?.let { r -> runCatching { Json.obj(r) }.getOrNull() }
            // only accept a record that belongs to the same app (a hand-edited file must not smuggle another package in)
            ?.takeIf { Json.str(it, "sourcePackage") == original }
        val icon = Json.str(m, "cloneIcon")?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
            ?.takeIf { it.size in 8..(2 shl 20) && it[0] == 0x89.toByte() && it[1] == 'P'.code.toByte() }
        val creator = runCatching { Json.str(Json.obj(m["creator"]), "versionName") }.getOrNull()
        return Source(
            clonePackage = clonePkg,
            originalPackage = original,
            label = Json.str(src, "label")?.takeIf { it.isNotBlank() } ?: clonePkg,
            cloneIndex = Json.num(src, "cloneIndex", 1).toInt().coerceAtLeast(1),
            versionCode = Json.num(src, "versionCode", 0),
            versionName = Json.str(src, "versionName"),
            createdAt = Json.str(m, "createdAt").orEmpty(),
            record = record?.let { Json.write(it) },
            iconPng = icon,
            group = m["groupInfo"]?.let { g -> runCatching { Json.write(Json.obj(g)) }.getOrNull() },
            creatorVersion = creator,
        )
    }

    /**
     * @param installedOriginalVc versionCode of the original app installed on this phone, or null when it is missing
     * @param taken true when a package name is installed or recorded on this phone
     * @param fallbacks names to try (in order) when the backup's own package is taken
     */
    fun plan(src: Source, installedOriginalVc: Long?, taken: (String) -> Boolean, fallbacks: List<String>): Plan {
        val blocks = ArrayList<String>(); val warns = ArrayList<String>()
        if (installedOriginalVc == null) blocks += "original_missing"
        // The clone is built from the installed original: data from a newer version may not open in an older app.
        else if (installedOriginalVc < src.versionCode) blocks += "older_version"
        if (!src.hasRecord) warns += "no_options"
        val same = !taken(src.clonePackage) && src.clonePackage != src.originalPackage
        val target = if (same) src.clonePackage else fallbacks.firstOrNull { PKG.matches(it) && it != src.originalPackage && !taken(it) }
        if (target == null) blocks += "no_name"
        if (target != null && !same) warns += "new_package"
        return Plan(src, target ?: src.clonePackage, same, blocks, warns)
    }

    /** What 1.4.1+ adds to the export manifest (keys `clone`, `cloneIcon`, `groupInfo`). */
    fun manifestExtras(recordJson: String?, iconPng: ByteArray?, groupJson: String?): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        recordJson?.let { r -> runCatching { Json.parse(r) }.getOrNull()?.let { out["clone"] = it } }
        iconPng?.takeIf { it.size <= (1 shl 20) }?.let { out["cloneIcon"] = Base64.getEncoder().encodeToString(it) }
        groupJson?.let { g -> runCatching { Json.parse(g) }.getOrNull()?.let { out["groupInfo"] = it } }
        return out
    }
}
