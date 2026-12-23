package com.milad.micloner.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.milad.micloner.R
import com.milad.micloner.core.DiagnosticsLog
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Diagnostics (1.2.1): last clone build log, recent errors with stack traces (helper traces from
 * inside clones included), Mi Cloner's own logcat on demand, and "Share report" as a text file.
 */
@Composable
fun DiagnosticsScreen(onBack: () -> Unit, onCloneProbe: (com.milad.micloner.ui.EditorSource.ApkFile) -> Unit = {}) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    var version by remember { mutableIntStateOf(0) }
    var device by remember { mutableStateOf("") }
    var build by remember { mutableStateOf("") }
    var events by remember { mutableStateOf("") }
    var logcat by remember { mutableStateOf<String?>(null) }
    var withLogcat by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var builds by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    // v2.3.5 "Save to file": the same report as Share, written to a .txt the user picks (Downloads, SD card …)
    var pendingSave by remember { mutableStateOf<String?>(null) }
    val saveLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val text = pendingSave; pendingSave = null
        if (uri != null && text != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false)
            }
            Toast.makeText(context, if (ok) R.string.diag_saved else R.string.diag_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(version) {
        withContext(Dispatchers.IO) {
            device = DiagnosticsLog.deviceSummary(context)
            build = DiagnosticsLog.lastBuildText(context)
            events = DiagnosticsLog.eventsText(context)
            builds = DiagnosticsLog.cloneSummaries(context)
        }
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.35f to c.background))) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), onBack)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { DiagnosticsLog.clear(context); logcat = null; version++ }) { Text(stringResource(R.string.diag_clear)) }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.diag_intro), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)

                SectionCard(stringResource(R.string.diag_share_title), icon = R.drawable.ms_upload) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.diag_include_logcat), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = withLogcat, onCheckedChange = { withLogcat = it })
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy, shape = CircleShape, onClick = {
                            busy = true
                            scope.launch {
                                val text = withContext(Dispatchers.IO) { DiagnosticsLog.report(context, graph, withLogcat) }
                                busy = false
                                share(context, text)
                            }
                        }) {
                            Icon(painterResource(R.drawable.ms_upload), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.diag_share))
                        }
                        FilledTonalButton(enabled = !busy, shape = CircleShape, onClick = {
                            scope.launch {
                                val text = withContext(Dispatchers.IO) { DiagnosticsLog.report(context, graph, withLogcat) }
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Mi Cloner report", text.takeLast(200_000)))
                                Toast.makeText(context, R.string.diag_copied, Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(painterResource(R.drawable.ms_content_copy), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.diag_copy))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(enabled = !busy, shape = CircleShape, onClick = {
                        busy = true
                        scope.launch {
                            val text = withContext(Dispatchers.IO) { DiagnosticsLog.report(context, graph, withLogcat) }
                            busy = false
                            pendingSave = text
                            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                            runCatching { saveLauncher.launch("MiCloner-report-$stamp.txt") }
                                .onFailure { pendingSave = null; Toast.makeText(context, R.string.diag_save_failed, Toast.LENGTH_SHORT).show() }
                        }
                    }) {
                        Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.diag_save))
                    }
                }

                // v1.3: ID probe — verify what a clone really sees
                SectionCard(stringResource(R.string.probe_title), icon = R.drawable.ms_search) {
                    Text(stringResource(R.string.probe_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Button(shape = CircleShape, onClick = {
                        scope.launch {
                            val src = withContext(Dispatchers.IO) {
                                runCatching {
                                    val dir = java.io.File(context.cacheDir, "picked").apply { mkdirs() }
                                    val f = java.io.File(dir, "idprobe.apk")
                                    context.assets.open("probe/idprobe.apk").use { i -> f.outputStream().use { i.copyTo(it) } }
                                    com.milad.micloner.ui.EditorSource.ApkFile(f, com.milad.micloner.engine.ApkReader.read(f))
                                }.getOrNull()
                            }
                            if (src != null) onCloneProbe(src) else Toast.makeText(context, R.string.apk_read_failed, Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(painterResource(R.drawable.ms_content_copy), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.probe_clone))
                    }
                }

                CloneCrashReportsCard()
                BuildTimingsCard()
                SectionCard(stringResource(R.string.diag_device), icon = R.drawable.ms_info) { Mono(device) }
                SectionCard(stringResource(R.string.diag_builds), icon = R.drawable.ms_layers) {
                    Text(stringResource(R.string.diag_builds_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Mono(if (builds.isEmpty()) stringResource(R.string.diag_none) else builds.joinToString("\n") { it.second.trimEnd() + "\n" })
                }
                SectionCard(stringResource(R.string.diag_last_build), icon = R.drawable.ms_layers) {
                    Mono(build.ifEmpty { stringResource(R.string.diag_none) })
                }
                SectionCard(stringResource(R.string.diag_events), icon = R.drawable.ms_bug_report) {
                    Mono(events.takeLast(40_000).ifEmpty { stringResource(R.string.diag_none) })
                }
                SectionCard(stringResource(R.string.diag_logcat), icon = R.drawable.ms_database) {
                    val lc = logcat
                    if (lc == null) {
                        FilledTonalButton(shape = CircleShape, onClick = {
                            scope.launch { logcat = withContext(Dispatchers.IO) { DiagnosticsLog.logcat(800) } }
                        }) { Text(stringResource(R.string.diag_load_logcat)) }
                    } else Mono(lc.takeLast(40_000))
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Mono(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(16.dp)) {
        Box(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr, fontSize = 11.sp, lineHeight = 15.sp),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

private fun share(context: Context, text: String) {
    val intent = runCatching {
        val f = DiagnosticsLog.writeReportFile(context, text)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Mi Cloner report")
            putExtra(Intent.EXTRA_TEXT, text.lineSequence().take(12).joinToString("\n"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }.getOrElse {
        Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text.takeLast(90_000)) }
    }
    runCatching { context.startActivity(Intent.createChooser(intent, context.getString(R.string.diag_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
