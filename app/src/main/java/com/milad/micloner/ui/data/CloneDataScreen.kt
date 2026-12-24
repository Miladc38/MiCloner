package com.milad.micloner.ui.data

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.LockShortcuts
import com.milad.micloner.core.data.AppDataManager
import com.milad.micloner.core.data.DataJob
import com.milad.micloner.core.data.DataKind
import com.milad.micloner.core.data.DataPhase
import com.milad.micloner.core.data.HelperClient
import com.milad.micloner.core.data.HelperInfo
import com.milad.micloner.core.data.HelperState
import com.milad.micloner.core.data.ImportPlan
import com.milad.micloner.core.data.SafetyBackups
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.StatusPill
import com.milad.micloner.ui.components.SwitchRow
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class PwFor { EXPORT, IMPORT }

/** "App data" screen of one clone: sizes, export, import (with check + summary), undo last import. */
@Composable
fun CloneDataScreen(
    clonePackage: String,
    onBack: () -> Unit,
    onRebuild: (CloneRecord) -> Unit,
    onOpenEditor: () -> Unit = {},
) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    val records by graph.clones.clones.collectAsState(emptyList())
    val record = records.firstOrNull { it.clonePackage == clonePackage }
    val job by graph.data.job.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val state by produceState<HelperState?>(null, clonePackage, refresh, job?.finished) {
        value = withContext(Dispatchers.IO) { HelperClient.state(context, clonePackage) }
    }
    val info by produceState<Result<HelperInfo>?>(null, state, refresh, job?.finished) {
        value = if (state == HelperState.READY && record != null && job?.running != true) graph.data.info(record) else null
    }
    var includeCache by remember { mutableStateOf(false) }
    var includeExternal by remember { mutableStateOf(true) }
    var includeNoBackup by remember { mutableStateOf(true) }
    var pwFor by remember { mutableStateOf<PwFor?>(null) }
    var pickedImport by remember { mutableStateOf<Uri?>(null) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    var askUndo by remember { mutableStateOf(false) }
    val undoFile = remember(clonePackage, job?.finished, refresh) { SafetyBackups.latest(context, clonePackage) }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = exportPassword
        exportPassword = null
        if (uri != null && pw != null && record != null) {
            graph.data.startExport(record, uri, pw, AppDataManager.ExportOptions(includeCache, includeNoBackup, includeExternal))
        }
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { pickedImport = uri; pwFor = PwFor.IMPORT }
    }

    val activeHere = job?.takeIf { it.clonePackage == clonePackage && it.kind != DataKind.BATCH_EXPORT && it.kind != DataKind.CREATE_FROM }
    BackHandler(enabled = activeHere != null && activeHere.finished) { graph.data.dismiss() }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.4f to c.background))) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 32.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), onBack)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.data_title), style = MaterialTheme.typography.headlineSmall)
            }
            // ---- header ------------------------------------------------------------------------------
            Surface(color = c.surfaceContainerLow, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(clonePackage, 56.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(record?.label ?: clonePackage, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LtrText(clonePackage)
                        Spacer(Modifier.height(6.dp))
                        when (state) {
                            HelperState.READY -> StatusPill(stringResource(R.string.data_ready), c.tertiaryContainer, c.onTertiaryContainer)
                            HelperState.NEEDS_REBUILD -> StatusPill(stringResource(R.string.data_needs_rebuild_pill), LocalMiExtras.current.saffron.copy(alpha = 0.28f), c.onSurface)
                            HelperState.OS_TOO_OLD, HelperState.NOT_INSTALLED -> StatusPill(stringResource(R.string.data_unavailable), c.errorContainer, c.onErrorContainer)
                            null -> {}
                        }
                    }
                }
            }

            when (state) {
                HelperState.NOT_INSTALLED -> InfoCard(R.drawable.ms_warning, stringResource(R.string.clone_not_installed), null)
                HelperState.OS_TOO_OLD -> InfoCard(R.drawable.ms_info, stringResource(R.string.data_os_too_old_title), stringResource(R.string.data_os_too_old))
                HelperState.NEEDS_REBUILD -> SectionCard(stringResource(R.string.data_rebuild_title), icon = R.drawable.ms_refresh) {
                    Text(stringResource(R.string.data_rebuild_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { record?.let(onRebuild) }, enabled = record != null && graph.apps.isInstalled(record.sourcePackage), shape = CircleShape) {
                        Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.data_rebuild_button))
                    }
                    if (record != null && !graph.apps.isInstalled(record.sourcePackage)) {
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.clone_original_missing), style = MaterialTheme.typography.bodySmall, color = c.error)
                    }
                }
                HelperState.READY -> {
                    SizesCard(info)
                    info?.getOrNull()?.let { i -> if (i.keystoreRisk != "none") KeystoreCard(i) }
                    SectionCard(stringResource(R.string.de_entry_title), icon = R.drawable.ms_tune) {
                        Text(stringResource(R.string.de_entry_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onOpenEditor,
                            enabled = job?.running != true && record != null,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = com.milad.micloner.ui.theme.Brand.Firouzeh,
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(painterResource(R.drawable.ms_edit), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.de_entry_button))
                        }
                    }
                    SectionCard(stringResource(R.string.data_export_title), icon = R.drawable.ms_upload) {
                        Text(stringResource(R.string.data_export_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        val i = info?.getOrNull()
                        SwitchRow(stringResource(R.string.data_opt_external), i?.let { size(it.externalBytes) } ?: stringResource(R.string.data_opt_external_desc), includeExternal, { includeExternal = it }, R.drawable.ms_folder_open)
                        SwitchRow(stringResource(R.string.data_opt_cache), i?.let { size(it.cacheBytes) } ?: stringResource(R.string.data_opt_cache_desc), includeCache, { includeCache = it }, R.drawable.ms_layers)
                        SwitchRow(stringResource(R.string.data_opt_nobackup), stringResource(R.string.data_opt_nobackup_desc), includeNoBackup, { includeNoBackup = it }, R.drawable.ms_key)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { pwFor = PwFor.EXPORT }, enabled = job?.running != true && record != null, shape = CircleShape) {
                            Icon(painterResource(R.drawable.ms_upload), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.data_export_button))
                        }
                    }
                    SectionCard(stringResource(R.string.data_import_title), icon = R.drawable.ms_download) {
                        Text(stringResource(R.string.data_import_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = { openDoc.launch(arrayOf("application/octet-stream", "*/*")) }, enabled = job?.running != true, shape = CircleShape) {
                            Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.data_import_button))
                        }
                    }
                    if (undoFile != null) SectionCard(stringResource(R.string.data_undo_title), icon = R.drawable.ms_undo) {
                        val at = remember(undoFile) { SafetyBackups.importedAt(context, clonePackage) }
                        Text(
                            stringResource(R.string.data_undo_body, android.text.format.DateUtils.getRelativeTimeSpanString(at).toString(), size(undoFile.length())),
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { askUndo = true }, enabled = job?.running != true, shape = CircleShape) {
                            Icon(painterResource(R.drawable.ms_undo), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.data_undo_button))
                        }
                    }
                    NotesCard()
                }
                null -> {}
            }
        }

        // ---- progress / result overlay ------------------------------------------------------------
        AnimatedVisibility(
            visible = activeHere != null && activeHere.phase != DataPhase.AWAITING_CONFIRM,
            enter = fadeIn() + slideInVertically { it / 6 }, exit = fadeOut(),
        ) {
            val j = activeHere
            if (j != null) Box(Modifier.fillMaxSize().background(c.scrim.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                DataProgressCard(j, onClose = { graph.data.dismiss(); refresh++ }, onOpen = {
                    graph.data.dismiss(); LockShortcuts.open(context, record, clonePackage)
                }, modifier = Modifier.padding(20.dp))
            }
        }
    }

    // ---- dialogs ---------------------------------------------------------------------------------
    when (pwFor) {
        PwFor.EXPORT -> PasswordDialog(confirm = true, onDismiss = { pwFor = null }) { pw ->
            pwFor = null
            exportPassword = pw
            record?.let { createDoc.launch(graph.data.fileName(it)) }
        }
        PwFor.IMPORT -> PasswordDialog(confirm = false, onDismiss = { pwFor = null; pickedImport = null }) { pw ->
            pwFor = null
            val uri = pickedImport
            if (uri != null && record != null) graph.data.startImportCheck(record, uri, pw)
            pickedImport = null
        }
        null -> {}
    }
    activeHere?.takeIf { it.phase == DataPhase.AWAITING_CONFIRM }?.plan?.let { plan ->
        ImportPlanDialog(plan, record, onConfirm = { graph.data.confirmImport() }, onCancel = { graph.data.cancel(); graph.data.dismiss() })
    }
    if (askUndo && record != null) AlertDialog(
        onDismissRequest = { askUndo = false },
        icon = { Icon(painterResource(R.drawable.ms_undo), null) },
        title = { Text(stringResource(R.string.data_undo_title)) },
        text = { Text(stringResource(R.string.data_undo_confirm)) },
        confirmButton = { Button(onClick = { askUndo = false; graph.data.startUndo(record) }) { Text(stringResource(R.string.data_undo_button)) } },
        dismissButton = { TextButton({ askUndo = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
private fun InfoCard(icon: Int, title: String, body: String?) {
    SectionCard(title, icon = icon) {
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SizesCard(info: Result<HelperInfo>?) {
    val c = MaterialTheme.colorScheme
    SectionCard(stringResource(R.string.data_size_title), icon = R.drawable.ms_database) {
        when {
            info == null -> LinearWavyProgressIndicatorCompat()
            info.isFailure -> Text(stringResource(R.string.data_info_failed, info.exceptionOrNull()?.message ?: ""), style = MaterialTheme.typography.bodyMedium, color = c.error)
            else -> {
                val i = info.getOrThrow()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat(stringResource(R.string.data_size_internal), size(i.internalBytes), Modifier.weight(1f))
                    Stat(stringResource(R.string.data_size_external), size(i.externalBytes), Modifier.weight(1f))
                    Stat(stringResource(R.string.data_size_files), String.format(java.util.Locale.getDefault(), "%,d", i.files), Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.data_size_cache_note, size(i.cacheBytes)), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LinearWavyProgressIndicatorCompat() {
    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp))
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(c.surfaceContainerHigh).padding(12.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun KeystoreCard(i: HelperInfo) {
    val c = MaterialTheme.colorScheme
    val high = i.keystoreRisk == "high"
    Surface(color = if (high) c.errorContainer else LocalMiExtras.current.saffron.copy(alpha = 0.22f), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(18.dp)) {
            Icon(painterResource(R.drawable.ms_shield), null, tint = if (high) c.onErrorContainer else c.onSurface, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(stringResource(if (high) R.string.data_keystore_high_title else R.string.data_keystore_medium_title), style = MaterialTheme.typography.titleSmall, color = if (high) c.onErrorContainer else c.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.data_keystore_body), style = MaterialTheme.typography.bodySmall, color = if (high) c.onErrorContainer else c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun NotesCard() {
    val c = MaterialTheme.colorScheme
    Surface(color = c.surfaceContainerLow, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_info), null, tint = c.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.data_notes_title), style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(8.dp))
            listOf(R.string.data_note_keystore, R.string.data_note_telegram, R.string.data_note_not_included, R.string.data_note_same_key).forEach { res ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(c.primary.copy(alpha = 0.7f)))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        }
    }
}

/** Password entry; [confirm] adds a repeat field and a strength hint (export). */
@Composable
fun PasswordDialog(confirm: Boolean, onDismiss: () -> Unit, onDone: (CharArray) -> Unit) {
    val c = MaterialTheme.colorScheme
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val strong = pw.length >= 10 && pw.any { it.isDigit() } && pw.any { it.isLetter() }
    val ok = pw.length >= 6 && (!confirm || pw == pw2)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_key), null) },
        title = { Text(stringResource(if (confirm) R.string.data_pw_title_export else R.string.data_pw_title_import)) },
        text = {
            Column {
                Text(stringResource(if (confirm) R.string.data_pw_body_export else R.string.data_pw_body_import), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = pw, onValueChange = { pw = it }, singleLine = true,
                    label = { Text(stringResource(R.string.key_password_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = if (confirm && pw.isNotEmpty()) ({
                        Text(stringResource(if (strong) R.string.data_pw_strong else R.string.data_pw_weak), color = if (strong) c.tertiary else c.onSurfaceVariant)
                    }) else null,
                )
                if (confirm) OutlinedTextField(
                    value = pw2, onValueChange = { pw2 = it }, singleLine = true,
                    label = { Text(stringResource(R.string.data_pw_repeat)) },
                    isError = pw2.isNotEmpty() && pw2 != pw,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = { Button(enabled = ok, onClick = { onDone(pw.toCharArray()) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** What the verified file contains + blocks/warnings, before anything is replaced. */
@Composable
private fun ImportPlanDialog(plan: ImportPlan, record: CloneRecord?, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val blocked = plan.blocks.isNotEmpty()
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(painterResource(if (blocked) R.drawable.ms_warning else R.drawable.ms_check), null, tint = if (blocked) c.error else c.tertiary) },
        title = { Text(stringResource(if (blocked) R.string.data_plan_blocked_title else R.string.data_plan_ok_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.data_plan_verified, String.format(java.util.Locale.getDefault(), "%,d", plan.files), size(plan.bytes)),
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                PlanRow(stringResource(R.string.data_plan_from), plan.sourceLabel.ifBlank { plan.sourcePackage })
                PlanRow(stringResource(R.string.data_plan_version), plan.sourceVersionName ?: plan.sourceVersionCode.toString())
                if (plan.device.isNotBlank()) PlanRow(stringResource(R.string.data_plan_device), plan.device + if (plan.sameDevice) " ✓" else "")
                PlanRow(stringResource(R.string.data_plan_date), plan.createdAt.replace('T', ' ').removeSuffix("Z"))
                plan.blocks.forEach { b ->
                    Spacer(Modifier.height(8.dp))
                    Surface(color = c.errorContainer, shape = RoundedCornerShape(16.dp)) {
                        Text(blockText(b), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = c.onErrorContainer)
                    }
                }
                plan.warnings.forEach { w ->
                    Spacer(Modifier.height(8.dp))
                    Surface(color = LocalMiExtras.current.saffron.copy(alpha = 0.2f), shape = RoundedCornerShape(16.dp)) {
                        Text(warnText(w), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!blocked) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.data_plan_replace_note, record?.label ?: ""), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            if (!blocked) Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) {
                Text(stringResource(R.string.data_plan_replace))
            } else TextButton(onCancel) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { if (!blocked) TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PlanRow(k: String, v: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(k, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
        Text(v, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun blockText(code: String) = stringResource(
    when (code) {
        "other_app" -> R.string.data_block_other_app
        "older_version" -> R.string.data_block_older_version
        "needs_rebuild" -> R.string.data_block_needs_rebuild
        "no_space" -> R.string.data_block_no_space
        else -> R.string.data_err_io
    }
)

@Composable
internal fun warnText(code: String) = stringResource(
    when (code) {
        "other_clone" -> R.string.data_warn_other_clone
        "keystore_high" -> R.string.data_warn_keystore_high
        "keystore_medium" -> R.string.data_warn_keystore_medium
        "keystore_clone_high" -> R.string.data_warn_keystore_clone_high
        "keystore_clone_medium" -> R.string.data_warn_keystore_clone_medium
        "other_device" -> R.string.data_warn_other_device
        "newer_android" -> R.string.data_warn_newer_android
        "abi" -> R.string.data_warn_abi
        else -> R.string.data_warn_other_device
    }
)

@Composable
fun phaseText(j: DataJob): String = stringResource(
    when (j.phase) {
        DataPhase.PREPARING -> R.string.data_phase_preparing
        DataPhase.STOPPING -> R.string.data_phase_stopping
        DataPhase.READING -> R.string.data_phase_reading
        DataPhase.VERIFYING -> if (j.kind == DataKind.IMPORT || j.kind == DataKind.UNDO) R.string.data_phase_checking else R.string.data_phase_verifying
        DataPhase.AWAITING_CONFIRM -> R.string.data_phase_checking
        DataPhase.SAFETY_BACKUP -> R.string.data_phase_safety
        DataPhase.WRITING -> R.string.data_phase_writing
        DataPhase.COMMITTING -> R.string.data_phase_committing
        DataPhase.BUILDING -> if (j.waitingUser) R.string.mkd_phase_confirm else R.string.mkd_phase_building
        DataPhase.WAITING_HELPER -> R.string.mkd_phase_helper
        DataPhase.ROLLING_BACK -> R.string.mkd_phase_rollback
        DataPhase.DONE -> when (j.kind) {
            DataKind.EXPORT, DataKind.BATCH_EXPORT -> R.string.data_done_export
            DataKind.IMPORT -> R.string.data_done_import
            DataKind.UNDO -> R.string.data_done_undo
            DataKind.CREATE_FROM -> R.string.mkd_done
        }
        DataPhase.FAILED -> R.string.data_failed
        DataPhase.CANCELLED -> R.string.data_cancelled
    }
)

@Composable
fun errorText(code: String?): String = stringResource(
    when (code) {
        "wrong_password" -> R.string.data_err_wrong_password
        "bad_file", "bad_manifest" -> R.string.data_err_bad_file
        "corrupted" -> R.string.data_err_corrupted
        "truncated" -> R.string.data_err_truncated
        "needs_rebuild" -> R.string.data_block_needs_rebuild
        "helper" -> R.string.data_err_helper
        "no_space" -> R.string.data_block_no_space
        "safety_backup" -> R.string.data_err_safety
        "commit" -> R.string.data_err_commit
        "batch_all_failed" -> R.string.data_err_batch
        "build_failed" -> R.string.mkd_err_build
        "busy" -> R.string.mkd_busy
        "original_missing" -> R.string.mkd_block_original
        else -> R.string.data_err_io
    }
)

/** Progress / result card shared by the data screen and the batch export screen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DataProgressCard(j: DataJob, onClose: () -> Unit, onOpen: (() -> Unit)?, modifier: Modifier = Modifier) {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val frac by animateFloatAsState(if (j.phase == DataPhase.DONE) 1f else j.fraction, spring(stiffness = 120f), label = "f")
    Surface(color = c.surfaceContainerLow, shape = RoundedCornerShape(36.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                val indeterminate = j.running && j.totalBytes <= 0 && j.totalFiles <= 0
                if (indeterminate) CircularWavyProgressIndicator(Modifier.size(132.dp))
                else CircularWavyProgressIndicator(
                    progress = { frac }, modifier = Modifier.size(132.dp),
                    color = when (j.phase) { DataPhase.DONE -> c.tertiary; DataPhase.FAILED -> c.error; else -> c.primary },
                    trackColor = c.primary.copy(alpha = 0.14f),
                )
                AnimatedContent(
                    targetState = j.phase == DataPhase.DONE || j.phase == DataPhase.FAILED || j.phase == DataPhase.CANCELLED,
                    transitionSpec = { (scaleIn(spring(dampingRatio = 0.55f, stiffness = 500f)) + fadeIn()).togetherWith(scaleOut() + fadeOut()) },
                    label = "center",
                ) { done ->
                    if (done) {
                        val okish = j.phase == DataPhase.DONE
                        Box(Modifier.size(76.dp).clip(CircleShape).background(if (okish) c.tertiary else c.errorContainer), contentAlignment = Alignment.Center) {
                            Icon(painterResource(if (okish) R.drawable.ms_check else R.drawable.ms_warning), null,
                                tint = if (okish) c.onTertiary else c.onErrorContainer, modifier = Modifier.size(40.dp))
                        }
                    } else AppIcon(j.clonePackage, 64.dp)
                }
            }
            Spacer(Modifier.height(16.dp))
            if (j.batchTotal > 1) Text(
                stringResource(R.string.data_batch_progress, (j.batchIndex + 1).coerceAtMost(j.batchTotal), j.batchTotal),
                style = MaterialTheme.typography.labelLarge, color = c.primary,
            )
            Text(j.label, style = MaterialTheme.typography.titleMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(phaseText(j), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            if (j.running && j.progress == null && (j.totalFiles > 0 || j.files > 0)) {
                Text(
                    stringResource(R.string.data_progress_counts,
                        String.format(java.util.Locale.getDefault(), "%,d", j.files),
                        String.format(java.util.Locale.getDefault(), "%,d", j.totalFiles.coerceAtLeast(j.files)),
                        Formatter.formatShortFileSize(context, j.bytes), Formatter.formatShortFileSize(context, j.totalBytes.coerceAtLeast(j.bytes))),
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
            if (j.phase == DataPhase.DONE && j.resultName != null) Text(j.resultName, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            if (j.phase == DataPhase.DONE && j.kind == DataKind.BATCH_EXPORT) Text(
                stringResource(R.string.data_batch_done, j.batchTotal - j.batchFailed, j.batchTotal), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
            )
            if (j.phase == DataPhase.DONE && j.kind == DataKind.CREATE_FROM) Text(stringResource(R.string.mkd_done_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            if (j.running && j.phase == DataPhase.BUILDING && j.waitingUser) Text(stringResource(R.string.mkd_confirm_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            if (j.phase == DataPhase.DONE && (j.kind == DataKind.IMPORT)) Text(stringResource(R.string.data_done_import_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            if (j.phase == DataPhase.FAILED) {
                Text(errorText(j.errorCode), style = MaterialTheme.typography.bodyMedium, color = c.error, textAlign = TextAlign.Center)
                if (!j.error.isNullOrBlank()) Text(j.error, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.data_failed_see_diag), style = MaterialTheme.typography.labelSmall, color = c.primary, textAlign = TextAlign.Center)
            }
            if (j.running && (j.phase == DataPhase.WRITING || j.phase == DataPhase.COMMITTING || j.phase == DataPhase.ROLLING_BACK || j.phase == DataPhase.WAITING_HELPER)) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.data_dont_close), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (j.running) {
                    if (j.cancellable) OutlinedButton(onClick = { graph.data.cancel() }, shape = CircleShape) { Text(stringResource(R.string.cancel)) }
                } else {
                    if (onOpen != null && j.phase == DataPhase.DONE && (j.kind == DataKind.IMPORT || j.kind == DataKind.UNDO || j.kind == DataKind.CREATE_FROM)) {
                        Button(onClick = onOpen, shape = CircleShape) { Text(stringResource(R.string.data_open_clone)) }
                    }
                    FilledTonalButton(onClick = onClose, shape = CircleShape) { Text(stringResource(R.string.done)) }
                }
            }
        }
    }
}

/** Full-screen progress for batch export (and notification deep links). */
@Composable
fun DataJobScreen(onClose: () -> Unit) {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    val job by graph.data.job.collectAsState()
    LaunchedEffect(job == null) { if (job == null) onClose() }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.5f to c.background)).statusBarsPadding().navigationBarsPadding(), contentAlignment = Alignment.Center) {
        job?.let { j -> DataProgressCard(j, onClose = { graph.data.dismiss(); onClose() }, onOpen = null, modifier = Modifier.padding(20.dp)) }
    }
}
