package com.milad.micloner.core.update

import android.content.Context
import android.os.Build
import com.milad.micloner.core.AppGraph
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.core.DiagnosticsLog
import com.milad.micloner.engine.SelfUpdate
import com.milad.micloner.installer.InstallState
import com.milad.micloner.installer.ShizukuBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * v1.4.0 self-update. The INTERNET permission (added in 1.4.0, approved by Milad) is used ONLY here: one GET to the
 * GitHub releases API and, when the user taps Download, the APK asset from github.com. Nothing else in Mi Cloner
 * talks to the network. The download is installed only if its signer is Mi Cloner's release certificate.
 */
object SelfUpdater {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: SelfUpdate.Release) : State
        data class Downloading(val release: SelfUpdate.Release, val fraction: Float) : State
        data class Installing(val release: SelfUpdate.Release) : State
        data class Failed(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    /** The release the "update available" dialog should show (null = no dialog). */
    val prompt = MutableStateFlow<SelfUpdate.Release?>(null)

    const val THROTTLE_MS = 12L * 60 * 60 * 1000

    private fun get(url: String, ctx: Context): HttpURLConnection {
        require(SelfUpdate.allowedUrl(url)) { "blocked host" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "MiCloner/" + BuildConfigShim.versionName(ctx))
        }
    }

    /** Launch check: at most once per [THROTTLE_MS], only when the setting is on. */
    suspend fun maybeCheckOnLaunch(graph: AppGraph) {
        val s = graph.settings.settings.first()
        if (!s.updateChecks) return
        if (System.currentTimeMillis() - s.lastUpdateCheck < THROTTLE_MS) return
        check(graph, manual = false)
    }

    /** Asks GitHub for the latest release. [manual] = the user tapped "Check for updates" (ignores skip/later). */
    suspend fun check(graph: AppGraph, manual: Boolean): State = withContext(Dispatchers.IO) {
        val ctx = graph.context
        _state.value = State.Checking
        val result: State = runCatching {
            val c = get(SelfUpdate.API_LATEST, ctx)
            try {
                when (c.responseCode) {
                    200 -> {
                        val body = c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
                        val rel = SelfUpdate.parseRelease(body) ?: return@runCatching State.Failed("no release")
                        val mine = BuildConfigShim.versionName(ctx)
                        if (SelfUpdate.isNewer(rel.tag, mine)) State.Available(rel) else State.UpToDate
                    }
                    403, 429 -> State.Failed("GitHub rate limit — try again later")
                    404 -> State.UpToDate
                    else -> State.Failed("HTTP ${c.responseCode}")
                }
            } finally { c.disconnect() }
        }.getOrElse { State.Failed(it.message ?: it.javaClass.simpleName) }
        graph.settings.setLastUpdateCheck(System.currentTimeMillis())
        DiagnosticsLog.event(ctx, "update", "self-update check (${if (manual) "manual" else "launch"}): $result")
        _state.value = result
        if (result is State.Available) {
            val s = graph.settings.settings.first()
            val muted = !manual && (s.skippedUpdate == result.release.tag || System.currentTimeMillis() < s.remindUpdateAfter)
            if (!muted) prompt.value = result.release
        }
        result
    }

    suspend fun later(graph: AppGraph) { graph.settings.setRemindUpdateAfter(System.currentTimeMillis() + 24L * 60 * 60 * 1000); prompt.value = null }
    suspend fun skip(graph: AppGraph, tag: String) { graph.settings.setSkippedUpdate(tag); prompt.value = null }

    /** Downloads the APK asset with progress, verifies package, version and signer, then installs it. */
    suspend fun downloadAndInstall(graph: AppGraph, rel: SelfUpdate.Release): State = withContext(Dispatchers.IO) {
        val ctx = graph.context
        val url = rel.apkUrl ?: return@withContext State.Failed("no APK in this release").also { _state.value = it }
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "MiCloner-${rel.tag}.apk")
        val dl = runCatching {
            _state.value = State.Downloading(rel, 0f)
            val c = get(url, ctx)
            try {
                c.setRequestProperty("Accept", "application/octet-stream")
                if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                val total = c.contentLengthLong.takeIf { it > 0 } ?: rel.apkSize
                c.inputStream.use { inp ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var last = 0L
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            o.write(buf, 0, n); done += n
                            if (total > 0 && done - last > 128 * 1024) { last = done; _state.value = State.Downloading(rel, (done.toFloat() / total).coerceIn(0f, 1f)) }
                        }
                    }
                }
            } finally { c.disconnect() }
        }
        if (dl.isFailure) return@withContext State.Failed("download failed: ${dl.exceptionOrNull()?.message}").also { _state.value = it; out.delete() }
        // checks before anything is installed
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(out.path, 0)
        val code = info?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } ?: -1
        val mine = BuildConfigShim.versionCode(ctx)
        val problem = when {
            info == null -> "the file is not a valid APK"
            info.packageName != ctx.packageName -> "wrong package ${info.packageName}"
            code <= mine -> "not newer (versionCode $code)"
            !SelfUpdate.isOfficial(out) -> "signature does not match Mi Cloner's release certificate"
            else -> null
        }
        if (problem != null) {
            DiagnosticsLog.event(ctx, "update", "self-update rejected: $problem")
            out.delete()
            return@withContext State.Failed(problem).also { _state.value = it }
        }
        DiagnosticsLog.event(ctx, "update", "self-update ${rel.tag} verified (cert ${SelfUpdate.RELEASE_CERT_SHA256.take(8)}…), installing")
        _state.value = State.Installing(rel)
        val s = graph.settings.settings.first()
        val flow = if (s.useShizuku && ShizukuBridge.isReady) graph.shizukuInstaller.installShell(listOf(out), ctx.packageName)
                   else graph.installer.install(listOf(out), ctx.packageName)
        var final: State = State.Installing(rel)
        runCatching {
            flow.collect { st ->
                when (st) {
                    is InstallState.Failure -> final = State.Failed(st.message)
                    else -> Unit
                }
            }
        }.onFailure { final = State.Failed(it.message ?: "install failed") }
        _state.value = final
        final
    }
}
