package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.data.CloneRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.3.2 S14: one previous version per clone (files/rollback/<pkg>/), saved right before an update replaces it.
 * Rolling back = re-sign that copy with versionCode = installed + 1 and the clone's own key → installs as an update, data kept.
 */
object Rollback {
    data class Saved(val pkg: String, val versionCode: Long, val versionName: String?, val savedAt: Long, val bytes: Long, val files: List<File>)

    private fun dir(c: Context, pkg: String) = File(c.filesDir, "rollback/$pkg")

    fun save(graph: AppGraph, pkg: String) {
        val pm = graph.context.packageManager
        val pi = pm.getPackageInfo(pkg, 0)
        val ai = pi.applicationInfo ?: return
        val srcs = listOf(ai.publicSourceDir ?: ai.sourceDir) + (ai.splitPublicSourceDirs?.toList() ?: emptyList())
        val d = dir(graph.context, pkg)
        val tmp = File(d.path + ".tmp").apply { deleteRecursively(); mkdirs() }
        srcs.forEachIndexed { i, s -> File(s).copyTo(File(tmp, if (i == 0) "base.apk" else "split_$i.apk"), overwrite = true) }
        @Suppress("DEPRECATION")
        val vc = if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        File(tmp, "meta.json").writeText(JSONObject().put("versionCode", vc).put("versionName", pi.versionName ?: JSONObject.NULL)
            .put("savedAt", System.currentTimeMillis()).toString())
        d.deleteRecursively()
        tmp.renameTo(d)
        DiagnosticsLog.event(graph.context, "rollback", "$pkg $vc kept for rollback")
    }

    fun info(c: Context, pkg: String): Saved? = runCatching {
        val d = dir(c, pkg)
        val m = JSONObject(File(d, "meta.json").readText())
        val files = (listOf(File(d, "base.apk")) + (d.listFiles()?.filter { it.name.startsWith("split_") }?.sortedBy { it.name } ?: emptyList())).filter { it.isFile }
        if (files.isEmpty()) return null
        Saved(pkg, m.optLong("versionCode"), m.optString("versionName").takeIf { !m.isNull("versionName") }, m.optLong("savedAt"), files.sumOf { it.length() }, files)
    }.getOrNull()

    fun delete(c: Context, pkg: String) { dir(c, pkg).deleteRecursively() }

    fun totalBytes(c: Context): Long = File(c.filesDir, "rollback").walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearAll(c: Context) { File(c.filesDir, "rollback").deleteRecursively() }

    /** Builds the rollback APKs (versionCode = installed + 1, clone's key). Install them with the normal update path. */
    suspend fun prepare(graph: AppGraph, r: CloneRecord): List<File> = withContext(Dispatchers.IO) {
        val saved = info(graph.context, r.clonePackage) ?: error("no saved version")
        val pi = graph.context.packageManager.getPackageInfo(r.clonePackage, 0)
        @Suppress("DEPRECATION")
        val installed = if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        val newCode = (installed + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val key = graph.cloneKeys.resolve(r.clonePackage, r.keyId != null, graph.recovery.installedCertSha(r.clonePackage))?.key
            ?: error("old key missing — rebuild the clone once")
        com.milad.micloner.engine.Repack.withVersionCode(saved.files, newCode, key, File(graph.workDir, "rollback-${r.clonePackage}"))
    }

    fun label(s: Saved): String = (s.versionName ?: s.versionCode.toString()) + " · " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(s.savedAt))
}

/** v1.3.2 S14 activity history: one line per clone event (created, rebuilt, deleted, restored, rolled back, data export/import). */
object ActivityLog {
    data class Entry(val at: Long, val kind: String, val pkg: String, val label: String)

    private fun file(c: Context) = File(c.filesDir, "diagnostics/activity.jsonl").apply { parentFile?.mkdirs() }

    @Synchronized fun add(c: Context, kind: String, pkg: String, label: String) {
        runCatching {
            val f = file(c)
            if (f.length() > 256 * 1024) f.writeText(f.readLines().takeLast(800).joinToString("\n", postfix = "\n"))
            f.appendText(JSONObject().put("t", System.currentTimeMillis()).put("k", kind).put("p", pkg).put("l", label).toString() + "\n")
        }
    }

    /** v2.0.0: drops every line of the given (permanently deleted) clones. */
    @Synchronized fun forget(c: Context, pkgs: Set<String>) {
        val f = file(c)
        if (!f.isFile) return
        val keep = f.readLines().filter { l -> l.isNotBlank() && runCatching { JSONObject(l).optString("p") !in pkgs }.getOrDefault(true) }
        f.writeText(if (keep.isEmpty()) "" else keep.joinToString("\n", postfix = "\n"))
    }

    fun read(c: Context): List<Entry> = runCatching {
        file(c).readLines().mapNotNull { l -> runCatching { JSONObject(l).let { Entry(it.optLong("t"), it.optString("k"), it.optString("p"), it.optString("l")) } }.getOrNull() }.reversed()
    }.getOrDefault(emptyList())
}
