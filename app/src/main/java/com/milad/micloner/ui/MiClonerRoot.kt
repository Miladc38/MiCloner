package com.milad.micloner.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.Manifest
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.graphicsLayer
import com.milad.micloner.core.BatchKind
import com.milad.micloner.core.LockShortcuts
import com.milad.micloner.core.Notifications
import com.milad.micloner.core.QuickClone
import com.milad.micloner.ui.clones.UpdateClonesScreen
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.flow.first
import com.milad.micloner.R
import com.milad.micloner.core.AppGraph
import com.milad.micloner.data.AppSettings
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.ApkInfo
import com.milad.micloner.engine.ApkReader
import com.milad.micloner.ui.clones.ClonesScreen
import com.milad.micloner.ui.editor.CloneEditorScreen
import com.milad.micloner.ui.home.AppsScreen
import com.milad.micloner.ui.progress.CloneProgressScreen
import com.milad.micloner.ui.settings.SettingsScreen
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("AppGraph not provided") }

enum class MainTab(val label: Int, val icon: Int) {
    /** v1.5.0 #68 dashboard. */
    HOME(R.string.nav_home, R.drawable.ms_dashboard),
    APPS(R.string.nav_apps, R.drawable.ms_apps),
    CLONES(R.string.nav_clones, R.drawable.ms_content_copy),
    SETTINGS(R.string.nav_settings, R.drawable.ms_settings),
}

sealed interface EditorSource {
    data class Installed(val packageName: String) : EditorSource
    /** [bundle] = the picked .apks / .apkm / .xapk itself (v2.0.0 #5: its icon.png is a fallback icon source). */
    data class ApkFile(val file: File, val info: ApkInfo, val splits: List<File> = emptyList(), val bundle: File? = null) : EditorSource
    data class Rebuild(val record: CloneRecord) : EditorSource
}

sealed interface Route {
    data class Editor(val source: EditorSource) : Route
    data object Progress : Route
    data object UpdateClones : Route
    data class CloneData(val clonePackage: String) : Route
    data class DataEditor(val clonePackage: String) : Route
    data object DataJob : Route
    /** v1.4.1 #24: create a clone from a .mcdata file. */
    data object CreateFromData : Route
    data object Diagnostics : Route
}

/**
 * Copies a picked/opened .apk into cache and parses it.
 * v2.2.0: streamed in 256 KB chunks with [onProgress] (copied, total or -1) so a 1 GB bundle shows progress instead of
 * a frozen screen; checks free space first when the size is known; removes the partial copy on failure / cancel.
 */
suspend fun importApk(context: Context, uri: Uri, onProgress: (Long, Long) -> Unit = { _, _ -> }): Result<EditorSource.ApkFile> = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, "picked").apply { mkdirs() }
    val stamp = System.currentTimeMillis()
    val f = File(dir, "picked_$stamp.apk")
    val bundleDir = File(dir, "bundle_$stamp")
    runCatching {
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000) it.deleteRecursively() }
        val total = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            }
        }.getOrNull() ?: -1L
        if (total > 0) {
            // the copy + (for a bundle) its extracted APKs
            val free = runCatching { android.os.StatFs(dir.path).availableBytes }.getOrDefault(0L)
            val need = total * 2 + 32L * 1024 * 1024
            if (free in 1 until need) throw IllegalArgumentException("space:$need")
        }
        onProgress(0L, total)
        context.contentResolver.openInputStream(uri)!!.use { input ->
            f.outputStream().buffered(256 * 1024).use { out ->
                val buf = ByteArray(256 * 1024)
                var copied = 0L
                var lastReport = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    copied += n
                    val now = System.nanoTime()
                    if (now - lastReport > 80_000_000L) { lastReport = now; onProgress(copied, total) }
                }
                onProgress(copied, total)
            }
        }
        // v1.3.1 S5: .apk or a split bundle (.apks / .xapk / .apkm); ABI splits this phone can't run are left out
        val opened = try {
            com.milad.micloner.engine.BundleReader.open(f, bundleDir, android.os.Build.SUPPORTED_ABIS.toList(), android.os.Build.VERSION.SDK_INT)
        } catch (e: com.milad.micloner.engine.BundleReader.BundleException) {
            throw IllegalArgumentException(if (e.reason == "not_zip") "not_zip" else "bundle")
        }
        val info = ApkReader.read(opened.base)
        require(!info.isSplit) { "split" }
        EditorSource.ApkFile(opened.base, info, opened.splits, f.takeIf { opened.base != f })
    }.onFailure {
        runCatching { f.delete(); bundleDir.deleteRecursively() }
        if (com.milad.micloner.engine.CloneErrors.isNoSpace(it)) return@withContext Result.failure<EditorSource.ApkFile>(IllegalArgumentException("space:0"))
    }
}

@Composable
fun MiClonerRoot(
    settings: AppSettings,
    incomingApk: Uri?,
    onIncomingConsumed: () -> Unit,
    openRequest: String? = null,
    onOpenConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    // v1.5.0 #68: the opening page is a setting (Apps by default, as in 1.4)
    val startTab = remember { if (graph.v150.startTab.value == "home") MainTab.HOME else MainTab.APPS }
    var tab by rememberSaveable { mutableStateOf(startTab) }
    var activityOpen by remember { mutableStateOf(false) }
    if (activityOpen) com.milad.micloner.ui.clones.ActivitySheet { activityOpen = false }
    val stack = remember { mutableStateListOf<Route>() }
    val hazeState = rememberHazeState()
    // Keeps each screen's saveable state (scroll positions, pager page, search) while it is off screen.
    val rootHolder = rememberSaveableStateHolder()
    val tabHolder = rememberSaveableStateHolder()
    // v1.7.2 #14: leaving the Apps tab forgets its search, filter page and scroll, so coming back shows every app from
    // the top (the editor and other routes sit above the tabs and keep it as it was)
    var lastTab by remember { mutableStateOf(tab) }
    LaunchedEffect(tab) {
        if (lastTab == MainTab.APPS && tab != MainTab.APPS) tabHolder.removeState(MainTab.APPS.name)
        lastTab = tab
    }
    var selectionMode by remember { mutableStateOf(false) }
    var batchExport by remember { mutableStateOf<List<CloneRecord>?>(null) }
    var applyManyFor by remember { mutableStateOf<List<CloneRecord>?>(null) }
    var pendingBatch by remember { mutableStateOf<List<CloneRecord>?>(null) }
    var pendingBatchPw by remember { mutableStateOf<CharArray?>(null) }
    val records by graph.clones.clones.collectAsState(emptyList())
    val outdated by graph.updates.outdated.collectAsState()

    // v2.2.0: copying a big picked file shows its progress (bytes copied / total) in a small dialog
    var importing by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var importJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun openApk(uri: Uri) {
        importJob?.cancel()
        importJob = scope.launch {
            importing = 0L to -1L
            try {
                importApk(context, uri) { done, total -> importing = done to total }
                    .onSuccess { stack.add(Route.Editor(it)) }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) return@onFailure
                        val m = it.message.orEmpty()
                        if (m.startsWith("space:")) {
                            val need = m.substringAfter("space:").toLongOrNull() ?: 0L
                            Toast.makeText(context,
                                if (need > 0) context.getString(R.string.import_space, android.text.format.Formatter.formatShortFileSize(context, need))
                                else context.getString(R.string.err_storage_generic), Toast.LENGTH_LONG).show()
                        } else {
                            val msg = when (m) { "split" -> R.string.apk_split_only; "not_zip" -> R.string.apk_not_zip; "bundle" -> R.string.apk_bundle_bad; else -> R.string.apk_read_failed }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
            } finally { importing = null }
        }
    }
    importing?.let { (done, total) -> ImportDialog(done, total, onCancel = { importJob?.cancel(); importing = null }) }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { openApk(it) } }
    LaunchedEffect(incomingApk) { incomingApk?.let { openApk(it); onIncomingConsumed() } }
    // v1.9.4: reclaim leftover build scratch (merge dirs, orphaned out dirs from a killed build) on launch when idle.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { if (!graph.coordinator.isBusy) runCatching { com.milad.micloner.core.StorageCleanup.freeUp(context) } }
    }
    LaunchedEffect(openRequest) {
        when (openRequest) {
            "pick_apk" -> apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "application/vnd.apkm", "application/xapk-package-archive", "application/vnd.android.apks", "application/zip"))
            "diagnostics" -> if (stack.lastOrNull() != Route.Diagnostics) stack.add(Route.Diagnostics)
            Notifications.OPEN_UPDATES -> { tab = MainTab.CLONES; if (stack.lastOrNull() != Route.UpdateClones) stack.add(Route.UpdateClones) }
            Notifications.OPEN_PROGRESS -> if (graph.coordinator.batch.value != null && stack.lastOrNull() != Route.Progress) stack.add(Route.Progress)
            Notifications.OPEN_DATA -> graph.data.job.value?.let { j ->
                val r = when (j.kind) {
                    com.milad.micloner.core.data.DataKind.BATCH_EXPORT -> Route.DataJob
                    com.milad.micloner.core.data.DataKind.CREATE_FROM -> Route.CreateFromData
                    else -> Route.CloneData(j.clonePackage)
                }
                if (stack.lastOrNull() != r) stack.add(r)
            }
        }
        if (openRequest != null) onOpenConsumed()
    }

    // Android 13+: ask for notifications once the user has clones (update alerts, queue progress).
    // v1.4.0: only for users who updated from <=1.3.2 and never answered the new onboarding card.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(records.isNotEmpty()) {
        val asked = withContext(Dispatchers.IO) { graph.settings.settings.first().notifAsked }
        if (records.isNotEmpty() && Build.VERSION.SDK_INT >= 33 && !asked) {
            graph.settings.setNotifAsked(true)
            val prefs = context.getSharedPreferences("boot", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("asked_notif", false)) {
                prefs.edit().putBoolean("asked_notif", true).apply()
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun needInstallPermission(): Boolean {
        if (graph.installer.canRequestInstalls) return false
        Toast.makeText(context, R.string.allow_install_body, Toast.LENGTH_LONG).show()
        runCatching { context.startActivity(graph.installer.unknownSourcesSettingsIntent()) }
        return true
    }

    // v2.2.0: a new build would stop the running one (startBatch cancels it) — ask first
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var busyThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun whenIdle(action: () -> Unit) {
        val running = graph.coordinator.runningLabel()
        if (running == null) action() else { busyLabel = running; busyThen = action }
    }
    busyThen?.let { then ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { busyThen = null },
            icon = { Icon(painterResource(R.drawable.ms_warning), null) },
            title = { Text(stringResource(R.string.busy_title)) },
            text = { Text(stringResource(R.string.busy_body, busyLabel.orEmpty())) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { busyThen = null; then() }) { Text(stringResource(R.string.busy_replace)) } },
            dismissButton = { androidx.compose.material3.Button(onClick = { busyThen = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    val cloneUi = remember {
        CloneUi(
            newClone = { stack.add(Route.Editor(EditorSource.Installed(it))) },
            cloneMany = { pkgs ->
                if (pkgs.size == 1) stack.add(Route.Editor(EditorSource.Installed(pkgs.first())))
                else if (!needInstallPermission()) whenIdle { scope.launch {
                    val recs = graph.clones.clones.first()
                    val params = withContext(Dispatchers.Default) { QuickClone.params(graph, pkgs, recs) }
                    graph.coordinator.startBatch(params, BatchKind.CREATE)
                    stack.add(Route.Progress)
                } }
            },
            edit = { r ->
                if (graph.apps.isInstalled(r.sourcePackage)) stack.add(Route.Editor(EditorSource.Rebuild(r)))
                else Toast.makeText(context, R.string.clone_original_missing, Toast.LENGTH_SHORT).show()
            },
            update = { rs ->
                if (!needInstallPermission()) whenIdle {
                    val n = graph.coordinator.recloneAll(rs)
                    if (n == 0) Toast.makeText(context, R.string.clone_original_missing, Toast.LENGTH_SHORT).show()
                    else stack.add(Route.Progress)
                }
            },
            delete = { rs ->
                // One system confirmation per clone, strictly one after another.
                graph.scope.launch {
                    var removed = 0
                    for (r in rs) {
                        val gone = if (graph.apps.isInstalled(r.clonePackage)) graph.uninstallClone(r.clonePackage) else true
                        if (gone) {
                            // v2.0.0 #1: permanent — the clone and everything Mi Cloner kept for it is wiped (no "Recently deleted")
                            com.milad.micloner.core.ClonePurge.purge(graph, listOf(r)); removed++
                        }
                    }
                    graph.apps.refresh()
                    graph.updates.refresh(notify = false)
                    withContext(Dispatchers.Main) {
                        if (removed > 0) Toast.makeText(context, context.resources.getQuantityString(R.plurals.removed_count, removed, removed), Toast.LENGTH_SHORT).show()
                    }
                }
            },
            open = { r ->
                if (!LockShortcuts.open(context, r, r.clonePackage)) Toast.makeText(context, R.string.clone_not_installed, Toast.LENGTH_SHORT).show()
            },
            openUpdates = { stack.add(Route.UpdateClones) },
            openProgress = { if (stack.lastOrNull() != Route.Progress) stack.add(Route.Progress) },
            openData = { r -> stack.add(Route.CloneData(r.clonePackage)) },
            openDataEditor = { r -> stack.add(Route.DataEditor(r.clonePackage)) },
            createFromData = { if (!needInstallPermission()) stack.add(Route.CreateFromData) },
            exportData = { rs -> batchExport = rs },
            applyMany = { rs -> applyManyFor = rs },
            rekey = { r ->
                if (!needInstallPermission()) scope.launch {
                    val ok = graph.coordinator.rekey(r)
                    if (ok) stack.add(Route.Progress) else Toast.makeText(context, R.string.key_rekey_failed, Toast.LENGTH_LONG).show()
                }
            },
            rollback = { r ->
                if (!needInstallPermission()) scope.launch {
                    Toast.makeText(context, R.string.rollback_working, Toast.LENGTH_SHORT).show()
                    val err = runCatching {
                        val apks = com.milad.micloner.core.Rollback.prepare(graph, r)
                        graph.coordinator.installApks(apks, r.clonePackage)
                    }.getOrElse { it.message ?: it.javaClass.simpleName }
                    if (err == null) {
                        com.milad.micloner.core.ActivityLog.add(context, "rollback", r.clonePackage, r.label)
                        com.milad.micloner.core.Rollback.delete(context, r.clonePackage)
                        graph.updates.refresh(notify = false)
                    }
                    Toast.makeText(context, if (err == null) context.getString(R.string.rollback_done) else context.getString(R.string.rollback_failed, err), Toast.LENGTH_LONG).show()
                }
            },
        )
    }

    // ---- batch data export: password, then a folder --------------------------------------------------
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val rs = pendingBatch; val pw = pendingBatchPw
        pendingBatch = null; pendingBatchPw = null
        if (tree != null && rs != null && pw != null) {
            graph.data.startBatchExport(rs, tree, pw, com.milad.micloner.core.data.AppDataManager.ExportOptions())
            stack.add(Route.DataJob)
        }
    }
    // v1.3.2: "Found your clones and settings from before — restore?"
    com.milad.micloner.ui.clones.RecoveryOfferDialog()

    applyManyFor?.let { rs ->
        com.milad.micloner.ui.clones.ApplyManySheet(rs, onDismiss = { applyManyFor = null }, onStarted = { applyManyFor = null; stack.add(Route.Progress) })
    }
    batchExport?.let { rs ->
        val ready = remember(rs) { rs.filter { com.milad.micloner.core.data.HelperClient.state(context, it.clonePackage) == com.milad.micloner.core.data.HelperState.READY } }
        if (ready.isEmpty()) {
            LaunchedEffect(rs) { Toast.makeText(context, R.string.data_block_needs_rebuild, Toast.LENGTH_LONG).show(); batchExport = null }
        } else com.milad.micloner.ui.data.PasswordDialog(confirm = true, onDismiss = { batchExport = null }) { pw ->
            batchExport = null
            if (ready.size < rs.size) Toast.makeText(context, context.getString(R.string.data_some_need_rebuild, rs.size - ready.size), Toast.LENGTH_LONG).show()
            pendingBatch = ready; pendingBatchPw = pw
            Toast.makeText(context, R.string.data_batch_pick_folder, Toast.LENGTH_SHORT).show()
            folderPicker.launch(null)
        }
    }

    // ---- unfinished clone queue from a previous run ----------------------------------------------------
    val resumable by graph.coordinator.resumable.collectAsState()
    val batchNow by graph.coordinator.batch.collectAsState()
    // v1.3.1 S4: what's new (once after an update; Settings → About opens it again)
    val whatsNewOpen by WhatsNew.open.collectAsState()
    LaunchedEffect(Unit) { if (withContext(Dispatchers.IO) { WhatsNew.shouldShow(context) }) WhatsNew.open.value = true }
    if (whatsNewOpen) WhatsNew.Sheet { WhatsNew.open.value = false; WhatsNew.markSeen(context) }
    // v1.4.0: GitHub self-update (12 h throttle, off-switch in Settings → Updates)
    SelfUpdatePrompt(graph)
    var resumeAsked by rememberSaveable { mutableStateOf(false) }
    if (resumable > 0 && batchNow == null && !resumeAsked) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { resumeAsked = true },
            icon = { Icon(painterResource(R.drawable.ms_refresh), null) },
            title = { Text(stringResource(R.string.queue_resume_title)) },
            text = { Text(stringResource(R.string.queue_resume_body, resumable)) },
            confirmButton = {
                androidx.compose.material3.Button(onClick = {
                    resumeAsked = true
                    if (!needInstallPermission() && graph.coordinator.resume()) stack.add(Route.Progress)
                }) { Text(stringResource(R.string.queue_resume)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { resumeAsked = true; graph.coordinator.discardResume() }) { Text(stringResource(R.string.queue_discard)) } },
        )
    }

    BackHandler(enabled = stack.isNotEmpty() || tab != startTab) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else tab = startTab
    }

    CompositionLocalProvider(LocalCloneUi provides cloneUi) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val top = stack.lastOrNull()
        AnimatedContent(
            targetState = top,
            transitionSpec = {
                val forward = targetState != null && (initialState == null || targetState is Route.Progress)
                if (forward) {
                    (fadeIn(spring(stiffness = 380f)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 8 })
                        .togetherWith(fadeOut(spring(stiffness = 1600f)))
                } else {
                    fadeIn(spring(stiffness = 800f)).togetherWith(
                        fadeOut(spring(stiffness = 800f)) + slideOutVertically(spring(stiffness = 600f)) { it / 10 }
                    )
                }
            },
            label = "routes",
        ) { route ->
            when (route) {
                null -> rootHolder.SaveableStateProvider("main") {
                  Box(Modifier.fillMaxSize()) {
                   // v2.3.0 soft bubbles behind every main screen; inside the haze source so the floating nav blurs them too
                   Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
                    com.milad.micloner.ui.components.AmbientBubbles()
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = { fadeIn(spring(stiffness = 800f)).togetherWith(fadeOut(spring(stiffness = 1600f))) },
                        modifier = Modifier.fillMaxSize(),
                        label = "tabs",
                    ) { t ->
                        tabHolder.SaveableStateProvider(t.name) {
                            when (t) {
                                MainTab.HOME -> com.milad.micloner.ui.home.HomeDashboard(com.milad.micloner.ui.home.HomeActions(
                                    openApps = { tab = MainTab.APPS },
                                    openClones = { tab = MainTab.CLONES },
                                    openSettings = { tab = MainTab.SETTINGS },
                                    pickApk = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "application/vnd.apkm", "application/xapk-package-archive", "application/vnd.android.apks", "application/zip")) },
                                    openUpdates = { stack.add(Route.UpdateClones) },
                                    createFromData = { if (!needInstallPermission()) stack.add(Route.CreateFromData) },
                                    openDiagnostics = { stack.add(Route.Diagnostics) },
                                    openActivity = { activityOpen = true },
                                    openBackup = { com.milad.micloner.ui.settings.SettingsNav.request.value = "recovery"; tab = MainTab.SETTINGS },
                                ))
                                MainTab.APPS -> AppsScreen(
                                    settings = settings,
                                    onPickApk = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "application/vnd.apkm", "application/xapk-package-archive", "application/vnd.android.apks", "application/zip")) },
                                    onSelectionMode = { selectionMode = it },
                                )
                                MainTab.CLONES -> ClonesScreen(onPickApp = { tab = MainTab.APPS }, onSelectionMode = { selectionMode = it })
                                MainTab.SETTINGS -> SettingsScreen(settings, onProgress = { stack.add(Route.Progress) }, onDiagnostics = { stack.add(Route.Diagnostics) })
                            }
                        }
                    }
                   }
                    AnimatedVisibility(
                        visible = !(selectionMode && (tab == MainTab.APPS || tab == MainTab.CLONES)),
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = 500f)) { it } + fadeIn(),
                        exit = slideOutVertically(spring(stiffness = 700f)) { it } + fadeOut(),
                    ) {
                        FloatingNav(
                            selected = tab,
                            onSelect = { tab = it },
                            badges = mapOf(MainTab.CLONES to outdated.size),
                            modifier = Modifier.navigationBarsPadding().padding(bottom = 14.dp),
                            blur = Modifier.hazeBlur(HazeInput.Sources(hazeState), style = rememberToolbarStyle()),
                        )
                    }
                  }
                }
                is Route.Editor -> CloneEditorScreen(
                    source = route.source,
                    onBack = {
                        (route.source as? EditorSource.Rebuild)?.let { com.milad.micloner.core.FollowUpPending.editorClosed(context, it.record.clonePackage) }
                        stack.remove(route)
                    },
                    onStarted = {
                        (route.source as? EditorSource.Rebuild)?.let { com.milad.micloner.core.FollowUpPending.building(it.record.clonePackage) }
                        stack.remove(route); stack.add(Route.Progress)
                    },
                )
                Route.Progress -> CloneProgressScreen(
                    onClose = { stack.remove(Route.Progress); tab = MainTab.CLONES },
                )
                Route.UpdateClones -> UpdateClonesScreen(
                    onBack = { stack.remove(Route.UpdateClones) },
                    onStarted = { stack.remove(Route.UpdateClones); stack.add(Route.Progress) },
                )
                is Route.CloneData -> com.milad.micloner.ui.data.CloneDataScreen(
                    clonePackage = route.clonePackage,
                    onBack = { stack.remove(route) },
                    onRebuild = { r ->
                        if (!needInstallPermission()) whenIdle {
                            if (graph.coordinator.reclone(r)) stack.add(Route.Progress)
                            else Toast.makeText(context, R.string.clone_original_missing, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenEditor = { stack.add(Route.DataEditor(route.clonePackage)) },
                )
                is Route.DataEditor -> com.milad.micloner.ui.data.DataEditorScreen(
                    clonePackage = route.clonePackage,
                    onBack = { stack.remove(route) },
                    onRebuild = { r ->
                        if (!needInstallPermission()) whenIdle {
                            if (graph.coordinator.reclone(r)) stack.add(Route.Progress)
                            else Toast.makeText(context, R.string.clone_original_missing, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenBackup = { stack.remove(route) },
                )
                Route.DataJob -> com.milad.micloner.ui.data.DataJobScreen(onClose = { stack.remove(Route.DataJob) })
                Route.CreateFromData -> com.milad.micloner.ui.data.CreateFromDataScreen(
                    onBack = { stack.remove(Route.CreateFromData) },
                    onOpenClones = { stack.remove(Route.CreateFromData); tab = MainTab.CLONES },
                )
                Route.Diagnostics -> com.milad.micloner.ui.settings.DiagnosticsScreen(
                    onBack = { stack.remove(Route.Diagnostics) },
                    onCloneProbe = { stack.add(Route.Editor(it)) },
                )
            }
        }
    }
    }
}

@Composable
private fun rememberToolbarStyle(): HazeBlurStyle {
    val c = MaterialTheme.colorScheme
    return remember(c.surfaceContainer) {
        HazeBlurStyle {
            blurRadius(22.dp)
            noiseFactor(0.06f)
            backgroundColor(c.surface)
            colorEffects(listOf(HazeColorEffect.tint(c.surfaceContainer.copy(alpha = 0.72f))))
            fallbackColorEffect(HazeColorEffect.tint(c.surfaceContainer.copy(alpha = 0.96f)))
        }
    }
}

/** Pill toolbar floating over the content; the selected item grows to show its label. */
@Composable
private fun FloatingNav(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    badges: Map<MainTab, Int> = emptyMap(),
    modifier: Modifier = Modifier,
    blur: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(CircleShape)
            .then(blur)
            .border(1.dp, c.outlineVariant.copy(alpha = 0.45f), CircleShape)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MainTab.entries.forEach { t ->
            val sel = t == selected
            val bg by animateColorAsState(if (sel) c.primary else Color.Transparent, spring(stiffness = 1600f), label = "bg")
            val fg by animateColorAsState(if (sel) c.onPrimary else c.onSurfaceVariant, spring(stiffness = 1600f), label = "fg")
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(bg)
                    .clickable(remember { MutableInteractionSource() }, indication = androidx.compose.material3.ripple()) { onSelect(t) }
                    .animateContentSize(spring(dampingRatio = 0.6f, stiffness = 800f))
                    .padding(horizontal = if (sel) 18.dp else 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    Icon(painterResource(t.icon), contentDescription = stringResource(t.label), tint = fg, modifier = Modifier.size(22.dp))
                    val badge = badges[t] ?: 0
                    val badgeScale by animateFloatAsState(if (badge > 0) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 700f), label = "b")
                    if (badgeScale > 0.01f) {
                        Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp)
                                .graphicsLayer { scaleX = badgeScale; scaleY = badgeScale }
                                .clip(CircleShape).background(LocalMiExtras.current.saffron)
                                .padding(horizontal = 4.dp).height(15.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                String.format(java.util.Locale.getDefault(), "%d", badge.coerceAtMost(99)),
                                style = MaterialTheme.typography.labelSmall, color = Brand.Midnight,
                            )
                        }
                    }
                }
                AnimatedVisibility(sel, enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                    Row {
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(t.label), color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(0.dp))
}

/** v2.2.0 progress while a picked APK / bundle is copied in and opened (big games are hundreds of MB). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportDialog(done: Long, total: Long, onCancel: () -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    // brief imports never flash a dialog
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(350); visible = true }
    if (!visible) return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        icon = {
            if (total > 0) {
                val p by androidx.compose.animation.core.animateFloatAsState((done.toFloat() / total).coerceIn(0f, 1f), label = "imp")
                androidx.compose.material3.CircularWavyProgressIndicator(progress = { p }, modifier = Modifier.size(56.dp))
            } else androidx.compose.material3.CircularWavyProgressIndicator(modifier = Modifier.size(56.dp))
        },
        title = { Text(stringResource(R.string.import_reading)) },
        text = {
            Text(
                if (total > 0) stringResource(R.string.import_progress,
                    android.text.format.Formatter.formatShortFileSize(context, done), android.text.format.Formatter.formatShortFileSize(context, total))
                else android.text.format.Formatter.formatShortFileSize(context, done),
                color = c.onSurfaceVariant,
            )
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
