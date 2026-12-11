package com.milad.micloner.installer

import android.content.Context
import android.content.pm.PackageInstaller
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * v1.5.0 #89 — one "privileged channel" for Mi Cloner's fixed shell verbs: Shizuku when it is connected, otherwise
 * root through libsu (topjohnwu, Apache-2.0) when the user switched it on. Callers keep building argument lists from
 * fixed verbs (see [ShizukuShell]); a free-form command line is never accepted on either path.
 * Hail and App Manager offer the same root/Shizuku choice; their code is GPL, so only the idea is shared.
 */
object Privileged {
    private val _rootEnabled = MutableStateFlow(false)
    private val _rootGranted = MutableStateFlow(false)
    val rootEnabled: StateFlow<Boolean> = _rootEnabled.asStateFlow()
    val rootGranted: StateFlow<Boolean> = _rootGranted.asStateFlow()

    init {
        // libsu: one shared root shell, 10 s timeout for the grant dialog, no redirect of stderr into stdout
        runCatching { Shell.enableVerboseLogging = false; Shell.setDefaultBuilder(Shell.Builder.create().setFlags(Shell.FLAG_MOUNT_MASTER).setTimeout(10)) }
    }

    /** Settings switch; when on, asks su once (the root manager shows its prompt) on a background thread. */
    fun setRootEnabled(on: Boolean) {
        _rootEnabled.value = on
        if (!on) { _rootGranted.value = false; return }
        Thread {
            val ok = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
            _rootGranted.value = ok
        }.start()
    }

    /**
     * v1.7.5 #12: asks su once and returns whether root was granted, without turning the channel on. The settings
     * switch turns root on only after this returned true.
     */
    fun requestRootBlocking(): Boolean = runCatching { Shell.getShell().isRoot }.getOrDefault(false)

    /** Re-checks a granted root shell (cheap once the shell exists). */
    fun refreshRoot() {
        if (!_rootEnabled.value) return
        Thread { _rootGranted.value = runCatching { Shell.getShell().isRoot }.getOrDefault(false) }.start()
    }

    val rootReady: Boolean get() = _rootEnabled.value && _rootGranted.value
    val ready: Boolean get() = ShizukuBridge.isReady || rootReady
    /** "shizuku" / "root" / null. */
    val channel: String? get() = when { ShizukuBridge.isReady -> "shizuku"; rootReady -> "root"; else -> null }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Shizuku status, reported as READY also when only the root channel is up (for option gating in the UI). */
    val status: StateFlow<ShizukuBridge.Status> = combine(ShizukuBridge.status, _rootEnabled, _rootGranted) { s, en, gr ->
        if (s != ShizukuBridge.Status.READY && en && gr) ShizukuBridge.Status.READY else s
    }.stateIn(scope, SharingStarted.Eagerly, ShizukuBridge.Status.NOT_RUNNING)
}

/** Root execution of one already-validated argument list (tokens never contain spaces or shell characters). */
internal object RootShell {
    fun exec(args: List<String>): ShizukuShell.Result {
        val line = args.joinToString(" ") { q(it) }
        val r = Shell.cmd(line).exec()
        val out = (r.out + r.err).joinToString("\n")
        return ShizukuShell.Result(r.code, out.trim())
    }

    /** Single-quote a token for sh (tokens are pre-validated; this is defence in depth). */
    fun q(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}

/**
 * Root install / uninstall with `pm install-create / install-write / install-commit` (the same session API the
 * Shizuku path uses, driven by the pm shell command). Files must live inside Mi Cloner's own storage.
 */
class RootInstaller(private val context: Context) {
    private val sid = Regex("\\[(\\d+)]")

    private fun inOwnStorage(f: File): Boolean {
        val p = f.canonicalPath
        return listOf(context.cacheDir, context.filesDir, context.noBackupFilesDir).any { p.startsWith(it.canonicalPath + File.separator) }
    }

    fun install(apks: List<File>, packageName: String): Flow<InstallState> = flow {
        require(apks.isNotEmpty() && apks.all { it.isFile && inOwnStorage(it) }) { "bad files" }
        require(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(packageName))
        val total = apks.sumOf { it.length() }
        val user = ShizukuBridge.userId.toString()
        val create = RootShell.exec(listOf("pm", "install-create", "-r", "-t", "-i", context.packageName, "--user", user, "-S", total.toString()))
        val id = sid.find(create.output)?.groupValues?.get(1)
        if (create.code != 0 || id == null) { emit(InstallState.Failure(-1, "root|create: ${create.output.take(200)}")); return@flow }
        var done = 0L
        for ((i, apk) in apks.withIndex()) {
            val w = RootShell.exec(listOf("pm", "install-write", "-S", apk.length().toString(), id, "part_$i.apk", apk.canonicalPath))
            if (w.code != 0) {
                RootShell.exec(listOf("pm", "install-abandon", id))
                emit(InstallState.Failure(-1, "root|write: ${w.output.take(200)}")); return@flow
            }
            done += apk.length()
            emit(InstallState.Writing(done.toFloat() / total.coerceAtLeast(1)))
        }
        val c = RootShell.exec(listOf("pm", "install-commit", id))
        if (c.code == 0 && c.output.contains("Success")) emit(InstallState.Success(packageName))
        else emit(InstallState.Failure(PackageInstaller.STATUS_FAILURE, SessionInstaller.describe(PackageInstaller.STATUS_FAILURE, c.output.take(300))))
    }.flowOn(Dispatchers.IO)

    fun uninstall(packageName: String): Boolean {
        require(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(packageName) && packageName != context.packageName)
        val r = RootShell.exec(listOf("pm", "uninstall", "--user", ShizukuBridge.userId.toString(), packageName))
        return r.code == 0 && r.output.contains("Success")
    }
}
