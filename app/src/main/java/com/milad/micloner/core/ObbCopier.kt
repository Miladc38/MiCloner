package com.milad.micloner.core

import android.content.Context
import android.net.Uri
import com.milad.micloner.engine.ObbPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * v1.4.1 #31 — copies a game's OBB files to a clone through Shizuku (shell identity), renaming
 * `main|patch.<vc>.<original>.obb` to the clone's package. Since Android 11 only the shell can write another app's
 * `Android/obb` folder. Every shell call is one fixed verb (ls, stat, mkdir, cat, dd, sha256sum, mv, rm) whose path
 * arguments are checked by [ObbPlan] to be an obb folder or a plain file directly inside one; no shell line is built.
 *
 * Each file is streamed `cat` → Mi Cloner (SHA-256 on the fly) → `dd of=<file>.part`, then checked (size + sha256sum
 * of the written file) and only then renamed to its final name. A failed or cancelled copy leaves no partial file.
 */
object ObbCopier {
    data class Found(val items: List<ObbPlan.Item>) { val totalBytes: Long get() = items.sumOf { it.size } }

    sealed interface State {
        data class Copying(val clonePackage: String, val index: Int, val count: Int, val name: String, val bytes: Long, val total: Long) : State
        data class Done(val clonePackage: String, val files: Int, val bytes: Long) : State
        data class Failed(val clonePackage: String, val code: String, val detail: String?) : State
    }

    class ObbException(val code: String, msg: String?) : Exception(msg)

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()
    private var job: Job? = null
    val busy: Boolean get() = _state.value is State.Copying

    fun dismiss() { if (!busy) _state.value = null }
    fun cancel() { job?.cancel() }

    private fun userId() = android.os.Process.myUid() / 100_000

    private val VERBS = setOf("ls", "stat", "mkdir", "cat", "dd", "sha256sum", "mv", "rm")
    private val FLAGS = setOf("-1", "-p", "-f", "-c", "%s", "bs=1048576")

    /** One fixed verb, every other argument a known flag or a checked obb path (also `of=<path>` for dd). */
    private fun process(args: List<String>): java.lang.Process {
        require(args.isNotEmpty() && args[0] in VERBS) { "verb not allowed" }
        for (a in args.drop(1)) {
            val path = a.removePrefix("of=")
            require(a in FLAGS || ObbPlan.isObbFile(path) || ObbPlan.isObbDir(path)) { "argument not allowed: $a" }
        }
        val m = rikka.shizuku.Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        return m.invoke(null, args.toTypedArray(), null, null) as java.lang.Process
    }

    private fun run(args: List<String>): Pair<Int, String> {
        val p = process(args)
        val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        return p.waitFor() to out.trim()
    }

    /** OBB files of the installed original (empty when it has none). Needs Shizuku. */
    suspend fun scan(sourcePkg: String, clonePkg: String): Found = withContext(Dispatchers.IO) {
        val u = userId()
        val (code, out) = run(listOf("ls", "-1", ObbPlan.dir(u, sourcePkg)))
        if (code != 0) return@withContext Found(emptyList())
        val files = ObbPlan.parseNames(out).mapNotNull { n ->
            val (c, s) = run(listOf("stat", "-c", "%s", ObbPlan.file(u, sourcePkg, n)))
            if (c == 0) ObbPlan.parseSize(s)?.let { n to it } else null
        }
        Found(ObbPlan.plan(files, sourcePkg, clonePkg))
    }

    /** Copy from the original's own Android/obb folder. */
    fun startFromOriginal(graph: AppGraph, sourcePkg: String, clonePkg: String, found: Found) = start(graph, clonePkg) {
        val u = userId()
        val total = found.totalBytes
        var done = 0L
        found.items.forEachIndexed { i, item ->
            val cat = process(listOf("cat", ObbPlan.file(u, sourcePkg, item.sourceName)))
            try {
                copyOne(cat.inputStream, u, clonePkg, item.targetName, item.size) { b ->
                    _state.value = State.Copying(clonePkg, i, found.items.size, item.targetName, done + b, total)
                }
                if (cat.waitFor() != 0) throw ObbException("read", cat.errorStream.bufferedReader().readText())
            } finally { runCatching { cat.destroy() } }
            done += item.size
        }
        State.Done(clonePkg, found.items.size, total)
    }

    /** Copy the `Android/obb/<pkg>/…` entries of an .xapk the user picked (APKPure layout). */
    fun startFromXapk(graph: AppGraph, context: Context, uri: Uri, sourcePkg: String, clonePkg: String) = start(graph, clonePkg) {
        val u = userId()
        // pass 1: names + sizes (sizes are not always in the local headers, so count while skipping)
        val sizes = LinkedHashMap<String, Long>()
        context.contentResolver.openInputStream(uri)!!.use { raw ->
            ZipInputStream(raw.buffered(256 * 1024)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val hit = ObbPlan.xapkEntries(listOf(e.name), sourcePkg).firstOrNull()
                    if (hit != null) { var n = 0L; val buf = ByteArray(1 shl 16); while (true) { val r = z.read(buf); if (r < 0) break; n += r }; sizes[hit.first] = n }
                }
            }
        }
        if (sizes.isEmpty()) throw ObbException("no_obb_in_file", null)
        val plan = ObbPlan.plan(sizes.map { (k, v) -> k.substringAfterLast('/') to v }, sourcePkg, clonePkg)
        val byName = plan.associateBy { it.sourceName }
        val total = plan.sumOf { it.size }
        var done = 0L; var i = 0
        context.contentResolver.openInputStream(uri)!!.use { raw ->
            ZipInputStream(raw.buffered(256 * 1024)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val hit = ObbPlan.xapkEntries(listOf(e.name), sourcePkg).firstOrNull() ?: continue
                    val item = byName[hit.second] ?: continue
                    val idx = i++
                    copyOne(z, u, clonePkg, item.targetName, item.size, closeInput = false) { b ->
                        _state.value = State.Copying(clonePkg, idx, plan.size, item.targetName, done + b, total)
                    }
                    done += item.size
                }
            }
        }
        State.Done(clonePkg, plan.size, total)
    }

    private fun start(graph: AppGraph, clonePkg: String, block: suspend () -> State) {
        if (busy) return
        _state.value = State.Copying(clonePkg, 0, 1, "", 0, 0)
        job = graph.scope.launch(Dispatchers.IO) {
            _state.value = try {
                run(listOf("mkdir", "-p", ObbPlan.dir(userId(), clonePkg))).let { (c, o) -> if (c != 0) throw ObbException("mkdir", o) }
                block().also { DiagnosticsLog.event(graph.context, "obb", "$clonePkg: copied ${(it as? State.Done)?.files} file(s), ${(it as? State.Done)?.bytes} bytes, verified") }
            } catch (c: CancellationException) {
                State.Failed(clonePkg, "cancelled", null)
            } catch (t: Throwable) {
                val code = (t as? ObbException)?.code ?: if (t.message?.contains("No space", true) == true) "no_space" else "io"
                DiagnosticsLog.event(graph.context, "obb", "$clonePkg: copy failed [$code]: ${t.message}", t)
                State.Failed(clonePkg, code, t.message)
            }
        }
    }

    private suspend fun copyOne(input: InputStream, u: Int, clonePkg: String, name: String, expected: Long, closeInput: Boolean = true, onBytes: (Long) -> Unit) {
        val dst = ObbPlan.file(u, clonePkg, name)
        val tmp = ObbPlan.file(u, clonePkg, "$name.part")
        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L
        val dd = process(listOf("dd", "of=$tmp", "bs=1048576"))
        try {
            try {
                dd.outputStream.buffered(1 shl 20).use { out ->
                    val buf = ByteArray(1 shl 18)
                    var last = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val r = input.read(buf); if (r < 0) break
                        md.update(buf, 0, r); out.write(buf, 0, r); n += r
                        if (n - last >= (4 shl 20)) { onBytes(n); last = n }
                    }
                }
            } finally { if (closeInput) runCatching { input.close() } }
            val code = dd.waitFor()
            val err = runCatching { dd.errorStream.bufferedReader().readText() }.getOrDefault("")
            if (code != 0) throw ObbException(if (err.contains("No space", true)) "no_space" else "write", err.trim())
            onBytes(n)
            if (expected >= 0 && n != expected) throw ObbException("size", "read $n of $expected bytes")
            val size = run(listOf("stat", "-c", "%s", tmp)).second.let(ObbPlan::parseSize)
            if (size != n) throw ObbException("verify", "written size $size, expected $n")
            val want = md.digest().joinToString("") { "%02x".format(it) }
            val got = ObbPlan.parseSha(run(listOf("sha256sum", tmp)).second)
            if (got != want) throw ObbException("verify", "checksum mismatch")
            run(listOf("mv", "-f", tmp, dst)).let { (c, o) -> if (c != 0) throw ObbException("write", o) }
        } catch (t: Throwable) {
            runCatching { dd.destroy() }
            withContext(NonCancellable) { runCatching { run(listOf("rm", "-f", tmp)) } }
            throw t
        }
    }
}
