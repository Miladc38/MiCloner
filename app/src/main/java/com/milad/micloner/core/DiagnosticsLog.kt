package com.milad.micloner.core

import android.content.Context
import android.os.Build
import android.os.Process
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.core.data.HelperException
import kotlinx.coroutines.flow.first
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local diagnostics (1.2.1): the last clone build log, recent errors with full stack traces (including the
 * helper's own trace from inside a clone) and, on demand, this process's logcat. Nothing leaves the phone
 * unless the user taps "Share report".
 */
object DiagnosticsLog {
    private const val MAX_EVENTS_BYTES = 256 * 1024
    private fun dir(c: Context) = File(c.filesDir, "diagnostics").apply { mkdirs() }
    private fun events(c: Context) = File(dir(c), "events.log")
    private fun lastBuild(c: Context) = File(dir(c), "last_build.txt")
    private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    fun stackTrace(t: Throwable): String {
        val sb = StringBuilder()
        var cur: Throwable? = t
        val seen = HashSet<Throwable>()
        while (cur != null && seen.add(cur)) {
            if (sb.isNotEmpty()) sb.append("Caused by: ")
            sb.append(cur.javaClass.name).append(": ").append(cur.message).append('\n')
            cur.stackTrace.take(25).forEach { sb.append("    at ").append(it).append('\n') }
            (cur as? HelperException)?.helperTrace?.let { sb.append("  -- helper (inside the clone) --\n").append(it.prependIndent("  ")).append('\n') }
            cur = cur.cause
        }
        return sb.toString()
    }

    @Synchronized
    fun event(c: Context, tag: String, message: String, t: Throwable? = null) {
        runCatching {
            val f = events(c)
            if (f.length() > MAX_EVENTS_BYTES) {
                val keep = f.readText().takeLast(MAX_EVENTS_BYTES / 2)
                f.writeText(keep)
            }
            f.appendText("[${now()}] [$tag] $message\n" + (t?.let { stackTrace(it) } ?: ""))
        }
        android.util.Log.w("MiClonerDiag", "[$tag] $message", t)
    }

    /** Called after every clone build (success or failure). */
    @Synchronized
    fun build(c: Context, clonePkg: String, sourcePkg: String, log: List<String>, error: Throwable?, millis: Long, summary: String? = null) {
        if (summary != null) runCatching {
            // v1.3: per-clone diagnostics categories (research/07 A.7 #1), kept for every clone, not only the last build.
            val d = File(dir(c), "builds").apply { mkdirs() }
            File(d, "$clonePkg.txt").writeText("$sourcePkg → $clonePkg — ${now()} — ${millis} ms\n$summary")
        }
        runCatching {
            val sb = StringBuilder()
            sb.append("Clone build ").append(now()).append(" — ").append(sourcePkg).append(" → ").append(clonePkg)
                .append(" — ").append(if (error == null) "OK" else "FAILED").append(" in ").append(millis).append(" ms\n")
            log.forEach { sb.append("  ").append(it).append('\n') }
            if (error != null) sb.append(stackTrace(error))
            lastBuild(c).writeText(sb.toString())
        }
        if (error != null) event(c, "clone", "$sourcePkg → $clonePkg failed: ${error.message}", error)
        else event(c, "clone", "$sourcePkg → $clonePkg built (${log.size} log lines)")
    }

    /** Per-clone build summaries (v1.3), newest first. */
    fun cloneSummaries(c: Context): List<Pair<String, String>> = runCatching {
        File(dir(c), "builds").listFiles()?.sortedByDescending { it.lastModified() }?.map { it.name.removeSuffix(".txt") to it.readText() }
    }.getOrNull() ?: emptyList()

    fun cloneSummary(c: Context, clonePkg: String): String? = runCatching { File(File(dir(c), "builds"), "$clonePkg.txt").readText() }.getOrNull()

    fun lastBuildText(c: Context): String = runCatching { lastBuild(c).readText() }.getOrNull() ?: ""
    fun eventsText(c: Context): String = runCatching { events(c).readText() }.getOrNull() ?: ""

    fun clear(c: Context) { events(c).delete(); lastBuild(c).delete(); File(dir(c), "builds").deleteRecursively() }

    /** This process's own log lines (no permission needed for our own pid). */
    fun logcat(lines: Int = 1500): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${Process.myPid()}", "-t", lines.toString())
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out
    }.getOrElse { "logcat unavailable: ${it.javaClass.simpleName}: ${it.message}" }

    private fun sysProp(name: String): String = runCatching {
        val c = Class.forName("android.os.SystemProperties")
        c.getMethod("get", String::class.java).invoke(null, name) as String
    }.getOrDefault("")

    fun deviceSummary(c: Context): String = buildString {
        append("Mi Cloner ").append(BuildConfigShim.versionName(c)).append(" (engine v").append(com.milad.micloner.engine.ENGINE_VERSION).append(")\n")
        append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.DEVICE).append(")\n")
        append("Android ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT).append('\n')
        val hyper = sysProp("ro.mi.os.version.name").ifEmpty { sysProp("ro.miui.ui.version.name") }
        if (hyper.isNotEmpty()) append("HyperOS/MIUI ").append(hyper).append(' ').append(sysProp("ro.mi.os.version.incremental")).append('\n')
        append("ABIs ").append(Build.SUPPORTED_ABIS.joinToString()).append('\n')
        append("Locale ").append(Locale.getDefault().toLanguageTag()).append('\n')
    }

    /** Plain-text report for "Share report". */
    suspend fun report(c: Context, graph: AppGraph, withLogcat: Boolean): String {
        val clones = runCatching { graph.clones.clones.first() }.getOrDefault(emptyList())
        val pm = c.packageManager
        val events = eventsText(c).takeLast(60_000)
        val triage = if (withLogcat) com.milad.micloner.engine.LogTriage.filter(logcat()) else null
        // v2.2.1: the user cancelling the system install dialog (v2.2.0 logged it as "install failed: aborted") is not an error
        val eventErrors = events.lineSequence().count {
            (it.contains(" failed") || it.contains("Exception") && !it.startsWith("\t") && !it.startsWith(" ")) && !it.contains("install failed: aborted|")
        }
        return buildString {
            append("=== Mi Cloner diagnostics ").append(now()).append(" ===\n")
            // v1.3.1: one line that says whether anything of ours went wrong
            append("Mi Cloner errors: ").append((triage?.errors ?: 0) + eventErrors)
                .append(" (logcat ").append(triage?.errors ?: 0).append(", events ").append(eventErrors).append(")\n")
            append(deviceSummary(c)).append('\n')
            append("=== Build timings (last 10) ===\n").append(BuildTimings.reportText(c).ifEmpty { "none" }).append('\n')
            append("=== Clones (").append(clones.size).append(") ===\n")
            for (r in clones) {
                val installed = runCatching { pm.getPackageInfo(r.clonePackage, 0) }.getOrNull()
                val meta = runCatching { pm.getApplicationInfo(r.clonePackage, android.content.pm.PackageManager.GET_META_DATA).metaData }.getOrNull()
                append("- ").append(r.label).append(" | ").append(r.clonePackage).append(" ← ").append(r.sourcePackage)
                    .append(" v").append(r.sourceVersionName ?: r.sourceVersionCode.toString())
                    .append(" | engine ").append(r.engineVersion)
                    .append(" | ").append(r.packageMode ?: "-").append(if (r.deepRewrite) "+deep" else "")
                    .append(" | key ").append(if (r.keyId != null) "own" else "shared")
                    .append(" | links ").append(r.linkMode)
                    .append(" | profile ").append(r.identityJson?.let { com.milad.micloner.engine.DeviceIdentity.fromJson(it)?.marketingName } ?: "real")
                    .append(" | helper ").append(meta?.get(com.milad.micloner.engine.StubInjector.META_STUB_VERSION) ?: "-")
                    .append(" | marker ").append(if (meta?.containsKey(com.milad.micloner.engine.CloneMarker.META_ID) == true) "yes" else "no")
                    .append(r.keyKind?.let { " | keykind $it" } ?: "")
                    .append(if (r.keyMissing) " | KEY MISSING" else "")
                    .append(r.recovered?.let { " | recovered $it" } ?: "")
                    .append(if (r.isDeleted) " | DELETED" else "")
                    .append(if (installed == null) " | NOT INSTALLED" else "").append('\n')
            }
            val st = graph.recovery.status.value
            append("\n=== Recovery ===\n")
            append("keys: fixed (no stored state); old keys on this phone ").append(runCatching { graph.cloneKeys.legacy().size }.getOrDefault(-1)).append('\n')
            append("fixed key self-test: ").append(if (com.milad.micloner.engine.FixedKeys.selfTest()) "OK" else "FAILED").append('\n')
            append("last scan: found ").append(st.found).append(", added ").append(st.added).append(", key missing ").append(st.keysMissing).append(", old key ").append(st.oldKeys).append('\n')
            append("\n=== Clone builds (v1.3 categories) ===\n")
            val sums = cloneSummaries(c)
            if (sums.isEmpty()) append("(none yet)\n") else sums.forEach { (_, t) -> append(t).append('\n') }
            append("\n=== Last clone build ===\n").append(lastBuildText(c).ifEmpty { "(none yet)\n" })
            append("\n=== Recent events ===\n").append(events.ifEmpty { "(none)\n" })
            if (triage != null) {
                append("\n=== logcat (Mi Cloner process; ‼ = error) ===\n")
                append("(").append(triage.noiseHidden).append(" system-noise lines hidden: zram, SELinux denials, vendor props, FramePredict, perf hooks)\n")
                // v2.2.1: the error lines first, so a long log can't push them out of the (tail-cut) section
                if (triage.errorLines.isNotEmpty()) {
                    append("-- errors (").append(triage.errors).append(") --\n")
                    triage.errorLines.forEach { append("‼ ").append(it).append('\n') }
                    append("-- log tail --\n")
                }
                append(triage.text.takeLast(120_000))
            }
        }
    }

    /** v1.3.2 (#43): a short report about ONE clone (its record, build summary, recent events mentioning it). */
    fun cloneReport(c: Context, r: com.milad.micloner.data.CloneRecord): File {
        val pm = c.packageManager
        val pi = runCatching { pm.getPackageInfo(r.clonePackage, 0) }.getOrNull()
        val text = buildString {
            append("=== Mi Cloner clone report ").append(now()).append(" ===\n")
            append(deviceSummary(c)).append('\n')
            append("clone: ").append(r.label).append(" | ").append(r.clonePackage).append(" ← ").append(r.sourcePackage).append('\n')
            append("installed: ").append(pi?.versionName ?: "no").append('\n')
            append("record: ").append(r.toCloneJson().toString(2)).append('\n')
            append("\n=== build summary ===\n").append(cloneSummary(c, r.clonePackage) ?: "(none)").append('\n')
            append("\n=== events ===\n")
            eventsText(c).lineSequence().filter { it.contains(r.clonePackage) }.toList().takeLast(80).forEach { append(it).append('\n') }
        }
        val d = File(c.cacheDir, "diagnostics").apply { mkdirs() }
        return File(d, "micloner-clone-${r.clonePackage}.txt").also { it.writeText(text) }
    }

    /** Writes the report to cache and returns the file (shared through Mi Cloner's FileProvider). */
    fun writeReportFile(c: Context, text: String): File {
        val d = File(c.cacheDir, "diagnostics").apply { mkdirs() }
        val f = File(d, "micloner-report-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt")
        d.listFiles()?.forEach { if (it != f) it.delete() }
        f.writeText(text)
        return f
    }
}
