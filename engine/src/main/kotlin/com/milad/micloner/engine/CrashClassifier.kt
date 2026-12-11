package com.milad.micloner.engine

/**
 * v1.3.2 S10/S11 "Why won't it start?": turns a crash trace / filtered logcat of ONE clone into a plain next step.
 * Order matters: the most specific cause first. Pure, unit-tested.
 */
object CrashClassifier {
    enum class Hint { SIGNATURE, MISSING_SPLIT, NATIVE_LIBS, AUTHORITY, PERMISSION_REMOVED, OUT_OF_MEMORY, NONE }

    data class Result(val hint: Hint, val evidence: String?)

    private val rules: List<Pair<Hint, Regex>> = listOf(
        Hint.AUTHORITY to Regex("""(IllegalArgumentException: (Unknown authority|Couldn't find meta-data for provider with authority)|Failed to find (configured root|provider info) )"""),
        Hint.NATIVE_LIBS to Regex("""UnsatisfiedLinkError|couldn't find "lib[^"]+\.so"|dlopen failed"""),
        Hint.MISSING_SPLIT to Regex("""ClassNotFoundException|NoClassDefFoundError|Resources\${'$'}NotFoundException|split .* (missing|not found)"""),
        Hint.PERMISSION_REMOVED to Regex("""SecurityException: .*(Permission Denial|requires android\.permission|neither user \d+ nor current process has)"""),
        Hint.SIGNATURE to Regex("""(?i)(signature|tamper|integrity|pairip|license check|licen[cs]e verification|invalid installation)"""),
        Hint.OUT_OF_MEMORY to Regex("""OutOfMemoryError"""),
    )

    fun classify(text: String?): Result {
        if (text.isNullOrBlank()) return Result(Hint.NONE, null)
        for ((h, re) in rules) {
            val line = text.lineSequence().firstOrNull { re.containsMatchIn(it) }
            if (line != null) return Result(h, line.trim().take(300))
        }
        return Result(Hint.NONE, text.lineSequence().firstOrNull { it.contains("Exception") || it.contains("Error") }?.trim()?.take(300))
    }

    /** Keeps only lines of the given pids or that mention the package (logcat -v threadtime). */
    fun filterLog(logcat: String, pkg: String, pids: Collection<Int>): String {
        val pidSet = pids.map { it.toString() }.toSet()
        val head = Regex("""^\d\d-\d\d \d\d:\d\d:\d\d\.\d+\s+(\d+)\s+\d+\s""")
        return logcat.lineSequence().filter { l ->
            val pid = head.find(l)?.groupValues?.get(1)
            (pid != null && pid in pidSet) || l.contains(pkg)
        }.toList().takeLast(400).joinToString("\n")
    }
}
