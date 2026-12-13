package com.milad.micloner.engine

/**
 * v1.3.1 Diagnostics: separates Mi Cloner's real problems from OEM/system noise in our own process's logcat
 * (HyperOS: zram, mi_exception_log, SELinux denials on vendor props, FramePredict/FrameInsert, perf hooks …).
 * Input lines are `logcat -v threadtime`: "MM-DD HH:MM:SS.mmm  PID  TID L TAG: message".
 */
object LogTriage {
    enum class Kind { NOISE, ERROR, INFO }

    private val NOISE = listOf(
        "/sys/block/zram", "zram0", "avc:  denied", "avc: denied", "mi_exception_log", "vendor_display", "vendor_displayfeature",
        "FramePredict", "FrameInsert", "MiuiProcessManagerServiceStub", "ForceDarkHelper", "GraphicsEnvironment", "MessageMonitor",
        "libmiui", "HighMemoryManager", "AppScoutStateMachine", "Perf    :", "nativeloader", "CompatibilityChangeReporter",
        "ProfileInstaller", "SurfaceView: UPDATE", "re-initialized>", "MiInputConsumer", "BLASTBufferQueue", "libc    : Access denied finding property",
        "Access denied finding property", "MIUIInput", "MiuiFrameworkFactory", "TurboSchedMonitor", "AdrenoGLES", "QT      :", "Gralloc",
        "ScoutStateMachine", "MiuiMultiWindow", "DecorViewImmersiveImpl", "cutils-trace", "FileUtils: err write to mi_exception_log",
        // v1.3.2: more HyperOS / framework noise seen in real reports (never Mi Cloner's own errors)
        "Unable to match the desired swap behavior", "LB: fail to open node", "LB      : fail to open node", "BinderMonitor",
        "binder_delay", "mi_exception_log", "/cmdline", "Manslaughter",
        // v1.4.0: Xiaomi-only framework paths (not in AOSP ActivityThread; logged for unrelated apps on Redmi/HyperOS) and
        // the MIUI long-screenshot service; ART thin-lock inflation warnings.
        "fail in deliverResultsIfNeeded", "LongScreenshotUtils", "Monitor::Inflate",
        // v2.2.1: the framework freeing other apps' resources after the app list loads icons (hundreds of lines that
        // pushed the real lines out of a shared report), HyperOS's icon customizer and its recycled-bitmap warning.
        "ApkAssets: Deleting an ApkAssets object", "IconCustomizer", "Called getDensity() on a recycle()'d bitmap",
        "HandWritingStubImpl",
    )
    private val LINE = Regex("""^\d\d-\d\d \d\d:\d\d:\d\d\.\d+\s+\d+\s+\d+\s+([VDIWEF])\s+(.*)$""")

    fun classify(line: String): Kind {
        if (NOISE.any { line.contains(it) }) return Kind.NOISE
        val m = LINE.find(line) ?: return Kind.INFO
        val level = m.groupValues[1]
        return if (level == "E" || level == "F") Kind.ERROR else Kind.INFO
    }

    private val HEAD = Regex("""^(\d\d-\d\d \d\d:\d\d:\d\d\.\d+\s+\d+\s+\d+)\s+([VDIWEF])\s+([^:]*):""")

    data class Result(val text: String, val errors: Int, val noiseHidden: Int, val errorLines: List<String> = emptyList())

    /** Drops noise lines, marks real errors with "‼ ", and counts them. */
    fun filter(logcat: String): Result {
        var errors = 0; var noise = 0
        val sb = StringBuilder()
        val errorLines = ArrayList<String>()
        // v1.3.2: a noise line's continuation (same time + pid + tid + tag, e.g. the stack trace HyperOS prints after
        // "debug Manslaughter problem") is noise too.
        var noiseKey: String? = null
        for (l in logcat.lineSequence()) {
            val key = HEAD.find(l)?.let { it.groupValues[1] + "|" + it.groupValues[3].trim() }
            if (key != null && key == noiseKey) { noise++; continue }
            val kind = classify(l)
            noiseKey = if (kind == Kind.NOISE) key else null
            when (kind) {
                Kind.NOISE -> noise++
                Kind.ERROR -> { errors++; sb.append("‼ ").append(l).append('\n'); if (errorLines.size < 60) errorLines += l }
                Kind.INFO -> if (l.isNotEmpty()) sb.append(l).append('\n')
            }
        }
        return Result(sb.toString(), errors, noise, errorLines)
    }
}
