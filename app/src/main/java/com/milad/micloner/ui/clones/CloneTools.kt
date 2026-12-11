package com.milad.micloner.ui.clones

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.ApkInspector
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** APK files of an installed package (base first). */
fun installedApks(ctx: Context, pkg: String): List<File>? = runCatching {
    val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
    (listOf(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).map(::File)
}.getOrNull()

/** v1.5.0 #83 #84 #90 tools for one clone: APK info & signature, manifest + diff, LSPatch hand-off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloneToolsSheet(r: CloneRecord, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var tab by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().heightIn(min = 560.dp).navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(r.clonePackage, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.tools_title), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            PillTabs(listOf(R.string.tools_tab_info to R.drawable.ms_verified_user, R.string.tools_tab_manifest to R.drawable.ms_difference,
                R.string.tools_tab_lspatch to R.drawable.ms_extension), tab) { tab = it }
            Spacer(Modifier.height(8.dp))
            AnimatedContent(tab, transitionSpec = { fadeIn(spring(stiffness = 600f)).togetherWith(fadeOut(spring(stiffness = 1200f))) }, label = "tools") { t ->
                when (t) {
                    0 -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                        val ctx = LocalContext.current
                        val apks = remember(r) { installedApks(ctx, r.clonePackage) }
                        if (apks != null) ApkInfoContent(apks) else Text(stringResource(R.string.clone_not_installed))
                        Spacer(Modifier.height(24.dp))
                    }
                    1 -> ManifestDiffContent(r)
                    else -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                        LsPatchContent(r, onDismiss)
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

/** Sheet with only the APK info page, for originals and picked files (editor). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkInfoSheet(title: String, apks: List<File>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.tools_tab_info), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            ApkInfoContent(apks)
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun copy(ctx: Context, label: String, text: String) {
    runCatching {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(ctx, R.string.copied, Toast.LENGTH_SHORT).show()
    }
}

private fun androidName(api: Int?): String = when (api) {
    null -> "—"
    21, 22 -> "5"; 23 -> "6"; 24 -> "7"; 25 -> "7.1"; 26 -> "8"; 27 -> "8.1"; 28 -> "9"; 29 -> "10"; 30 -> "11"; 31 -> "12"; 32 -> "12L"
    33 -> "13"; 34 -> "14"; 35 -> "15"; 36 -> "16"; 37 -> "17"; else -> "?"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApkInfoContent(apks: List<File>) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val info by produceState<Result<ApkInspector.Info>?>(null, apks) { value = withContext(Dispatchers.IO) { runCatching { ApkInspector.inspect(apks) } } }
    val res = info
    if (res == null) { Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }; return }
    val i = res.getOrNull()
    if (i == null) { Text(stringResource(R.string.tools_read_failed, res.exceptionOrNull()?.message ?: ""), color = c.error); return }

    // ---- signature hero -------------------------------------------------------------------------------------
    val ok = i.verified && i.schemes.isNotEmpty()
    val tint = if (ok) Brand.Firouzeh else c.error
    val pop = remember { Animatable(0.5f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
    Surface(shape = RoundedCornerShape(26.dp), color = tint.copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                Icon(painterResource(if (ok) R.drawable.ms_verified_user else R.drawable.ms_warning), null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (ok) R.string.ai_sig_ok else R.string.ai_sig_bad), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    i.schemes.forEach { s ->
                        Text(s, style = MaterialTheme.typography.labelMedium, color = Color.White,
                            modifier = Modifier.clip(CircleShape).background(tint).padding(horizontal = 10.dp, vertical = 3.dp))
                    }
                }
            }
        }
    }
    i.problems.takeIf { it.isNotEmpty() }?.let { p ->
        Spacer(Modifier.height(8.dp))
        p.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = c.error) }
    }
    // ---- signer ---------------------------------------------------------------------------------------------
    i.signers.forEach { s ->
        Spacer(Modifier.height(12.dp))
        Surface(shape = RoundedCornerShape(22.dp), color = c.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ms_key), null, tint = c.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ai_signer), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("${s.keyAlgorithm} ${s.keyBits}", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                Text(s.subject, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                val df = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
                Text(stringResource(R.string.ai_valid, df.format(java.util.Date(s.notBefore)), df.format(java.util.Date(s.notAfter))), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                FingerprintRow("SHA-256", s.sha256) { copy(ctx, "SHA-256", s.sha256) }
                Spacer(Modifier.height(6.dp))
                FingerprintRow("SHA-1", s.sha1) { copy(ctx, "SHA-1", s.sha1) }
            }
        }
    }
    // ---- facts grid -------------------------------------------------------------------------------------------
    Spacer(Modifier.height(14.dp))
    val tiles = listOf(
        Triple(R.drawable.ms_new_releases, R.string.ai_version, "${i.versionName ?: "—"} (${i.versionCode})"),
        Triple(R.drawable.ms_android, R.string.ai_sdk, "${i.minSdk ?: "—"} · ${i.targetSdk ?: "—"} · ${i.compileSdk ?: "—"}\nAndroid ${androidName(i.minSdk)} · ${androidName(i.targetSdk)} · ${androidName(i.compileSdk)}"),
        Triple(R.drawable.ms_memory, R.string.ai_abis, i.abis.joinToString(", ").ifEmpty { stringResource(R.string.ai_no_native) }),
        Triple(R.drawable.ms_code, R.string.ai_dex, "${i.dexCount} dex · ${i.nativeLibs} .so"),
        Triple(R.drawable.ms_layers, R.string.ai_apks, "${i.apkCount} · " + Formatter.formatShortFileSize(ctx, i.totalBytes)),
        Triple(R.drawable.ms_account_tree, R.string.ai_components, "${i.activities} · ${i.services} · ${i.receivers} · ${i.providers}"),
        Triple(R.drawable.ms_key, R.string.ai_permissions, i.permissions.toString()),
        Triple(R.drawable.ms_bug_report, R.string.ai_debuggable, stringResource(if (i.debuggable) R.string.yes else R.string.no)),
    ) + listOfNotNull(i.miClonerHelper?.let { Triple(R.drawable.ms_content_copy, R.string.ai_helper, "v$it") })
    tiles.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (icon, label, value) ->
                Surface(shape = RoundedCornerShape(18.dp), color = c.surfaceContainer, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(icon), null, tint = c.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    if (i.splitNames.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.ai_splits), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            i.splitNames.forEach { s -> Text(s, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp).clip(CircleShape).background(c.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 3.dp)) }
        }
    }
    i.appComponentFactory?.let {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.ai_factory), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
}

@Composable
private fun FingerprintRow(label: String, value: String, onCopy: () -> Unit) {
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHighest).clickable(onClick = onCopy).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = c.primary)
                Text(value, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp))
            }
            Icon(painterResource(R.drawable.ms_content_copy), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

// =============================================================================================== #84 manifest

private sealed interface MRow {
    data class Line(val l: ApkInspector.DiffLine) : MRow
    data class Fold(val id: Int, val count: Int) : MRow
}

@Composable
private fun ManifestDiffContent(r: CloneRecord) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var mode by remember { mutableIntStateOf(0) } // 0 changes · 1 clone · 2 original
    val data by produceState<Triple<String, String?, List<ApkInspector.DiffLine>?>?>(null, r) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val clone = ApkInspector.manifestXml(installedApks(ctx, r.clonePackage)!!.first())
                val orig = installedApks(ctx, r.sourcePackage)?.firstOrNull()?.let { ApkInspector.manifestXml(it) }
                Triple(clone, orig, orig?.let { ApkInspector.diff(it, clone) })
            }.getOrNull()
        }
    }
    val expanded = remember { mutableStateListOf<Int>() }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(R.string.mf_changes, R.string.mf_clone, R.string.mf_original).forEachIndexed { i, l ->
                FilterChip(selected = mode == i, onClick = { mode = i }, label = { Text(stringResource(l)) }, shape = CircleShape, enabled = i == 1 || data?.second != null)
            }
            IconButton(onClick = {
                val d = data ?: return@IconButton
                val txt = if (mode == 2) d.second ?: d.first else d.first
                val f = File(ctx.cacheDir, "export").apply { mkdirs() }.let { File(it, (if (mode == 2) r.sourcePackage else r.clonePackage) + "-AndroidManifest.xml") }
                f.writeText(txt)
                runCatching { ctx.startActivity(Intent.createChooser(com.milad.micloner.core.ApkExport.shareIntent(ctx, f, "text/xml"), null)) }
            }) { Icon(painterResource(R.drawable.ms_upload), stringResource(R.string.mf_share)) }
        }
        val d = data
        if (d == null) { Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }; return@Column }
        val rows: List<MRow> = remember(d, mode, expanded.toList()) {
            when {
                mode == 1 || (mode == 0 && d.third == null) -> d.first.lines().mapIndexed { i, s -> MRow.Line(ApkInspector.DiffLine(ApkInspector.Change.SAME, s, null, i + 1)) }
                mode == 2 -> d.second!!.lines().mapIndexed { i, s -> MRow.Line(ApkInspector.DiffLine(ApkInspector.Change.SAME, s, i + 1, null)) }
                else -> {
                    // changes with 2 lines of context; longer unchanged runs fold into one tappable row
                    val lines = d.third!!
                    val keep = BooleanArray(lines.size)
                    lines.forEachIndexed { i, l -> if (l.change != ApkInspector.Change.SAME) for (k in (i - 2).coerceAtLeast(0)..(i + 2).coerceAtMost(lines.lastIndex)) keep[k] = true }
                    val out = ArrayList<MRow>(); var i = 0
                    while (i < lines.size) {
                        if (keep[i] || i in expanded) { out += MRow.Line(lines[i]); i++; continue }
                        val st = i
                        while (i < lines.size && !keep[i] && i !in expanded) i++
                        out += MRow.Fold(st, i - st)
                    }
                    out
                }
            }
        }
        val added = d.third?.count { it.change == ApkInspector.Change.ADDED } ?: 0
        val removed = d.third?.count { it.change == ApkInspector.Change.REMOVED } ?: 0
        if (mode == 0 && d.third != null) Text(stringResource(R.string.mf_summary, added, removed), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        val green = Brand.Firouzeh; val red = c.error
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 620.dp).padding(horizontal = 12.dp).clip(RoundedCornerShape(18.dp)).background(c.surfaceContainerLowest)) {
                items(rows) { row ->
                    when (row) {
                        is MRow.Fold -> Text(stringResource(R.string.mf_fold, row.count), style = MaterialTheme.typography.labelMedium, color = c.primary,
                            modifier = Modifier.fillMaxWidth().clickable { (row.id until row.id + row.count).forEach { expanded += it } }.background(c.primary.copy(alpha = 0.06f)).padding(horizontal = 12.dp, vertical = 6.dp))
                        is MRow.Line -> {
                            val l = row.l
                            val bg = when (l.change) { ApkInspector.Change.ADDED -> green.copy(alpha = 0.14f); ApkInspector.Change.REMOVED -> red.copy(alpha = 0.12f); else -> Color.Transparent }
                            val mark = when (l.change) { ApkInspector.Change.ADDED -> "+"; ApkInspector.Change.REMOVED -> "−"; else -> " " }
                            Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = 8.dp, vertical = 1.dp)) {
                                Text(((l.rightNo ?: l.leftNo)?.toString() ?: "").padStart(4), style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = c.outline)
                                Text(" $mark ", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = when (l.change) { ApkInspector.Change.ADDED -> green; ApkInspector.Change.REMOVED -> red; else -> c.outline })
                                Text(l.text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// =============================================================================================== #90 LSPatch

private val LSPATCH_PACKAGES = listOf("org.lsposed.lspatch", "org.lsposed.npatch")

@Composable
private fun LsPatchContent(r: CloneRecord, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val ui = LocalCloneUi.current
    val scope = rememberCoroutineScope()
    val manager = remember { LSPATCH_PACKAGES.firstOrNull { runCatching { ctx.packageManager.getPackageInfo(it, 0) }.isSuccess } }
    val single = remember(r) { installedApks(ctx, r.clonePackage)?.size == 1 }
    Surface(shape = RoundedCornerShape(26.dp), color = c.secondaryContainer.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(c.secondary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_extension), null, tint = c.onSecondary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.lsp_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (manager != null) R.string.lsp_found else R.string.lsp_missing), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.lsp_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(14.dp))
    val steps = listOf(R.string.lsp_step1, if (single) R.string.lsp_step2_file else R.string.lsp_step2_installed, R.string.lsp_step3, R.string.lsp_step4)
    steps.forEachIndexed { i, s ->
        Row(Modifier.padding(vertical = 5.dp)) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                Text(String.format(java.util.Locale.getDefault(), "%d", i + 1), style = MaterialTheme.typography.labelMedium, color = c.onPrimaryContainer)
            }
            Spacer(Modifier.width(10.dp))
            Text(stringResource(s, r.label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(14.dp))
    OutlinedButton(onClick = { onDismiss(); ui.openData(r) }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
        Icon(painterResource(R.drawable.ms_database), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.lsp_export_data))
    }
    Spacer(Modifier.height(8.dp))
    if (manager == null) {
        Button(onClick = {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/JingMatrix/LSPatch/releases")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.lsp_get))
        }
    } else {
        Button(onClick = {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        if (single) {
                            val f = com.milad.micloner.core.ApkExport.export(ctx, r.clonePackage, r.label)
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                            val i = Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_DEFAULT).setDataAndType(uri, "application/vnd.android.package-archive")
                                .setPackage(manager).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(i)
                        } else {
                            ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(manager)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        com.milad.micloner.core.ActivityLog.add(ctx, "lspatch", r.clonePackage, r.label)
                        true
                    }.getOrDefault(false)
                }
                if (!ok) Toast.makeText(ctx, R.string.lsp_open_failed, Toast.LENGTH_LONG).show()
            }
        }, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(painterResource(R.drawable.ms_open_in_new), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(if (single) R.string.lsp_open_with else R.string.lsp_open))
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.lsp_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
}
