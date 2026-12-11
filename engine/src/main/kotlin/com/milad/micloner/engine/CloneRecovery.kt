package com.milad.micloner.engine

/**
 * v1.3.2 (research/10 §2): merges what is installed on the phone with Mi Cloner's database. Pure logic, unit-tested;
 * the app module turns the actions into CloneRecord writes.
 *
 * Rules
 *  1. marked clone, no record              → CREATE from clone.json (full settings)
 *  2. marked clone, record without cloneId → ADOPT (record keeps its settings, gets the id) unless clone.json is newer → REFRESH
 *  3. marked clone, record, clone.json newer (updatedAt) → REFRESH (record rebuilt from clone.json, device-local fields kept)
 *     record newer or equal → KEEP (e.g. a rename not rebuilt yet); different cloneIds are resolved the same way
 *  4. legacy clone (strong evidence), no record → CREATE_LEGACY (label/icon from the package, options "unknown")
 *  5. legacy clone with a record           → KEEP
 *  6. record whose package is not installed → NOT_INSTALLED (never deleted automatically)
 */
object CloneRecovery {
    data class Known(val pkg: String, val cloneId: String?, val updatedAt: Long)

    sealed interface Found { val pkg: String }
    data class Marked(override val pkg: String, val manifest: CloneManifest) : Found
    data class Legacy(override val pkg: String, val verdict: LegacyClones.Verdict, val sourceGuess: String?, val index: Int, val label: String) : Found

    enum class Kind { CREATE, ADOPT, REFRESH, KEEP, CREATE_LEGACY, NOT_INSTALLED }
    data class Action(val kind: Kind, val pkg: String, val found: Found? = null, val note: String = "")

    fun plan(records: List<Known>, found: List<Found>, installed: Set<String>): List<Action> {
        val byPkg = records.associateBy { it.pkg }
        val out = ArrayList<Action>()
        val seen = HashSet<String>()
        // A package can only be found once; marked evidence wins over legacy for the same package.
        val unique = found.groupBy { it.pkg }.mapValues { (_, l) -> l.firstOrNull { it is Marked } ?: l.first() }.values
        for (f in unique) {
            seen += f.pkg
            val r = byPkg[f.pkg]
            when (f) {
                is Marked -> {
                    val m = f.manifest
                    out += when {
                        r == null -> Action(Kind.CREATE, f.pkg, f)
                        m.updatedAt > r.updatedAt -> Action(Kind.REFRESH, f.pkg, f, if (r.cloneId != null && r.cloneId != m.cloneId) "id ${r.cloneId}→${m.cloneId}" else "")
                        r.cloneId == null -> Action(Kind.ADOPT, f.pkg, f)
                        else -> Action(Kind.KEEP, f.pkg, f, if (r.cloneId != m.cloneId) "record is newer than the installed clone (id ${m.cloneId})" else "")
                    }
                }
                is Legacy -> {
                    if (f.verdict.strength != LegacyClones.Strength.STRONG) continue
                    out += if (r == null) Action(Kind.CREATE_LEGACY, f.pkg, f, f.verdict.reasons.joinToString()) else Action(Kind.KEEP, f.pkg, f)
                }
            }
        }
        for (r in records) if (r.pkg !in seen && r.pkg !in installed) out += Action(Kind.NOT_INSTALLED, r.pkg)
        return out
    }
}
