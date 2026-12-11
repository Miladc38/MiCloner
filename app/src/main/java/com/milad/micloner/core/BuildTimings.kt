package com.milad.micloner.core

import android.content.Context
import org.json.JSONObject
import java.io.File

/** v1.5.0 #80: step timings of the last 40 clone builds (engine steps + install), shown in Diagnostics. */
object BuildTimings {
    data class Entry(val at: Long, val pkg: String, val label: String, val steps: LinkedHashMap<String, Long>, val cached: Boolean) {
        /** Sum of the steps (the engine's own "total" is left out so nothing is counted twice). */
        val totalMs: Long get() = steps.filterKeys { it != "total" }.values.sum()
    }

    private fun file(c: Context) = File(c.filesDir, "diagnostics/timings.jsonl").apply { parentFile?.mkdirs() }

    @Synchronized fun add(c: Context, pkg: String, label: String, steps: Map<String, Long>, cached: Boolean) {
        runCatching {
            val f = file(c)
            val o = JSONObject().put("t", System.currentTimeMillis()).put("p", pkg).put("l", label).put("c", cached)
                .put("s", JSONObject().also { j -> steps.forEach { (k, v) -> j.put(k, v) } })
            val lines = (if (f.isFile) f.readLines() else emptyList()) + o.toString()
            f.writeText(lines.takeLast(40).joinToString("\n", postfix = "\n"))
        }
    }

    fun read(c: Context): List<Entry> = runCatching {
        file(c).readLines().mapNotNull { l ->
            runCatching {
                val o = JSONObject(l); val s = o.getJSONObject("s")
                val m = LinkedHashMap<String, Long>(); s.keys().forEach { k -> m[k] = s.optLong(k) }
                Entry(o.optLong("t"), o.optString("p"), o.optString("l"), m, o.optBoolean("c"))
            }.getOrNull()
        }.reversed()
    }.getOrDefault(emptyList())

    fun clear(c: Context) { runCatching { file(c).delete() } }

    /** Text for the shared diagnostics report. */
    fun reportText(c: Context): String = read(c).take(10).joinToString("\n") { e ->
        "${e.label} (${e.pkg}) ${e.totalMs} ms" + (if (e.cached) " [analysis reused]" else "") + ": " +
            e.steps.filterKeys { it != "total" }.entries.joinToString(", ") { "${it.key} ${it.value} ms" }
    }
}
