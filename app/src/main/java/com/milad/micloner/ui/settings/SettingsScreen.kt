package com.milad.micloner.ui.settings

import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.core.BackupManager
import com.milad.micloner.core.BatchKind
import com.milad.micloner.core.PinHash
import com.milad.micloner.R
import com.milad.micloner.data.AppSettings
import com.milad.micloner.data.ThemeMode
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.SwitchRow
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class KeyOp { BACKUP, RESTORE }

/** v2.1.0: a Settings page to open next time the Settings tab shows (category key, e.g. "recovery"). */
object SettingsNav {
    val request = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: AppSettings, onProgress: () -> Unit = {}, onDiagnostics: () -> Unit = {}) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    var keyVersion by remember { mutableIntStateOf(0) }
    val fingerprint by produceState<String?>(null, keyVersion) {
        value = withContext(Dispatchers.IO) { runCatching { graph.signingKey().sha256 }.getOrNull() }
    }
    var pendingOp by remember { mutableStateOf<KeyOp?>(null) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var password by remember { mutableStateOf("") }
    var showLicenses by remember { mutableStateOf(false) }
    var pinDialog by remember { mutableStateOf(false) }
    var restored by remember { mutableStateOf<BackupManager.Restored?>(null) }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) { pendingUri = uri; pendingOp = KeyOp.BACKUP }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { pendingUri = uri; pendingOp = KeyOp.RESTORE }
    }

    // v1.4.0: categories → one page per category (Milad: "tapping a category opens a page with ALL its settings").
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    // v2.1.0: other screens can open a page directly (Home's backup reminder → Recovery & backup)
    val requested by SettingsNav.request.collectAsState()
    androidx.compose.runtime.LaunchedEffect(requested) { requested?.let { page = it; SettingsNav.request.value = null } }
    androidx.activity.compose.BackHandler(page != null) { page = null }
    val rtlDir = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    androidx.compose.animation.AnimatedContent(
        targetState = page,
        transitionSpec = {
            val forward = targetState != null
            val dir = if (forward != rtlDir) 1 else -1
            (androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 420f)) { it / 3 * dir } +
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.spring(stiffness = 600f)))
                .togetherWith(androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.spring(stiffness = 600f)) { -it / 4 * dir } +
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.spring(stiffness = 900f)))
        },
        label = "settingsPage",
    ) { pg ->
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.35f to androidx.compose.ui.graphics.Color.Transparent)) // v2.3.0 bubbles show through
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = com.milad.micloner.ui.components.navClearance()),
        verticalArrangement = Arrangement.spacedBy(com.milad.micloner.ui.theme.LocalMiLayout.current.sp(14.dp)),
    ) {
        if (pg == null) {
            Text(
                stringResource(R.string.settings_title), style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 28.dp, start = 8.dp, end = 8.dp, bottom = 4.dp),
            )

            SettingsCategories(settings) { page = it }
        } else {
            SettingsPageHeader(pg) { page = null }
            when (pg) {
                "appearance" -> {
                    // v2.1.0: live light/dark preview + mode, pure black and wallpaper colours in one card at the top
                    AppearancePreviewCard(settings)
                    // v1.5.0 #69 themes, #70 text size, #67 launcher icon, #68 start page
                    ThemeStudioCard(settings.dynamicColor && Build.VERSION.SDK_INT >= 31) { scope.launch { graph.settings.setDynamic(false) } }
                    // v2.0.0: environment (layout style) — apps grid / list, spacing, corners, cards
                    LayoutStyleCard()
                    // v2.1.0: contrast, motion, font — next to text size
                    ReadabilityCard()
                    // v2.3.0 soft bubbles behind every screen
                    BubblesCard()
                    TextSizeCard()
                    LauncherIconCard()
                    StartPageCard()

                    SectionCard(stringResource(R.string.settings_language), icon = R.drawable.ms_language) {
                        // Two segments as in v1.0.0. Until the user picks one, the app follows the phone and the tick shows
                        // the language actually on screen (an English phone shows English ticked). Tapping overrides.
                        val appLocales = AppCompatDelegate.getApplicationLocales()
                        val shown = if (!appLocales.isEmpty) appLocales[0]?.language.orEmpty()
                        else androidx.compose.ui.platform.LocalConfiguration.current.locales[0]?.language.orEmpty()
                        val effective = if (shown.startsWith("fa")) "fa" else "en"
                        val langs = listOf("fa" to R.string.lang_fa, "en" to R.string.lang_en)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            langs.forEachIndexed { i, (tag, res) ->
                                SegmentedButton(
                                    selected = effective == tag,
                                    onClick = { if (effective != tag || appLocales.isEmpty) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) },
                                    shape = SegmentedButtonDefaults.itemShape(i, langs.size),
                                ) { Text(stringResource(res)) }
                            }
                        }
                    }
                    ResetAppearanceRow()
                }
                "notifications" -> NotificationsPage(settings)
                "updates" -> UpdatesPage(settings)
                "network" -> NetworkPage(settings)
                "privacy" -> {
                    SectionCard(stringResource(R.string.lock_section), icon = R.drawable.ms_lock) {
                        Text(stringResource(R.string.lock_settings_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { pinDialog = true }, shape = CircleShape) {
                                Icon(painterResource(R.drawable.ms_key), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(stringResource(if (settings.lockPin == null) R.string.lock_set_pin else R.string.lock_change_pin))
                            }
                            if (settings.lockPin != null) TextButton(onClick = { scope.launch { graph.settings.setLockPin(null) } }) {
                                Text(stringResource(R.string.lock_remove_pin))
                            }
                        }
                    }

                    SectionCard(stringResource(R.string.section_compat), icon = R.drawable.ms_shield) {
                        SwitchRow(stringResource(R.string.settings_compat_warnings), stringResource(R.string.settings_compat_warnings_desc), settings.showCompatWarnings,
                            { scope.launch { graph.settings.setShowCompatWarnings(it) } }, R.drawable.ms_info)
                        if (settings.compatMuted.isNotEmpty()) {
                            TextButton(onClick = { scope.launch { settings.compatMuted.forEach { graph.settings.muteCompat(it, false) } } }) {
                                Text(stringResource(R.string.settings_compat_unmute, String.format(java.util.Locale.getDefault(), "%d", settings.compatMuted.size)))
                            }
                        }
                    }

                    PrivacyNote()
                }
                "recovery" -> {
                    // v1.3.2 Recovery & backup: clones describe themselves and keys are fixed → nothing to set up here.
                    SectionCard(stringResource(R.string.rec_section), icon = R.drawable.ms_key) {
                        Text(stringResource(R.string.rec_settings_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        com.milad.micloner.ui.clones.FindClonesButton()
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.key_fingerprint), style = MaterialTheme.typography.labelLarge)
                        Text(
                            fingerprint ?: stringResource(R.string.key_generating),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                            color = c.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        SwitchRow(stringResource(R.string.rec_auto_update), stringResource(R.string.rec_auto_update_desc), settings.autoUpdate,
                            { scope.launch { graph.settings.setAutoUpdate(it) } }, R.drawable.ms_refresh)
                        if (settings.autoUpdate) {
                            SwitchRow(stringResource(R.string.rec_auto_update_wifi), null, settings.autoUpdateUnmetered,
                                { scope.launch { graph.settings.setAutoUpdateUnmetered(it) } }, R.drawable.ms_refresh)
                            SwitchRow(stringResource(R.string.rec_auto_update_charging), null, settings.autoUpdateCharging,
                                { scope.launch { graph.settings.setAutoUpdateCharging(it) } }, R.drawable.ms_refresh)
                        }
                        SwitchRow(stringResource(R.string.rollback_keep), stringResource(R.string.rollback_keep_desc), settings.keepRollback,
                            { scope.launch { graph.settings.setKeepRollback(it) } }, R.drawable.ms_backup)
                        val skipped by graph.clones.clones.collectAsState(emptyList())
                        val held = skipped.count { it.pinnedVersion || it.skipVersionCode != null }
                        SwitchRow(stringResource(R.string.rec_skip_pin), stringResource(R.string.rec_skip_pin_desc, String.format(java.util.Locale.getDefault(), "%d", held)), held > 0,
                            { on -> if (!on) scope.launch {
                                skipped.filter { it.pinnedVersion || it.skipVersionCode != null }.forEach { r -> graph.clones.update(r.clonePackage) { it.copy(pinnedVersion = false, skipVersionCode = null) } }
                                graph.updates.refresh(notify = false)
                            } }, R.drawable.ms_info, enabled = held > 0)
                    }

                    SectionCard(stringResource(R.string.backup_section), icon = R.drawable.ms_backup) {
                        Text(stringResource(R.string.backup_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        // v2.1.0: when the last backup on this phone was made
                        val lastBackup by graph.v150.lastBackupAt.collectAsState()
                        Spacer(Modifier.height(10.dp))
                        com.milad.micloner.ui.components.StatusPill(
                            if (lastBackup > 0) stringResource(R.string.backup_last, android.text.format.DateUtils.getRelativeTimeSpanString(lastBackup, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString())
                            else stringResource(R.string.backup_never),
                            if (lastBackup > 0) c.secondaryContainer else c.tertiaryContainer,
                            if (lastBackup > 0) c.onSecondaryContainer else c.onTertiaryContainer,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { backupLauncher.launch("micloner-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".micloner") }, shape = CircleShape) {
                                Icon(painterResource(R.drawable.ms_backup), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.backup_export))
                            }
                            FilledTonalButton(onClick = { restoreLauncher.launch(arrayOf("application/octet-stream", "*/*")) }, shape = CircleShape) {
                                Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.backup_restore))
                            }
                        }
                        // v1.5.0 #58 / #59: format choices for data exports and full backups
                        Spacer(Modifier.height(10.dp))
                        val comp by graph.v150.backupCompression.collectAsState()
                        val kdf by graph.v150.backupKdf.collectAsState()
                        val zstdOk = remember { com.milad.micloner.engine.ZstdCodec.available }
                        SwitchRow(stringResource(R.string.backup_zstd),
                            stringResource(if (zstdOk) R.string.backup_zstd_desc else R.string.backup_zstd_off),
                            comp == "zstd" && zstdOk, { graph.v150.setBackupCompression(if (it) "zstd" else "gzip") }, R.drawable.ms_compress, enabled = zstdOk)
                        SwitchRow(stringResource(R.string.backup_argon), stringResource(R.string.backup_argon_desc),
                            kdf == "argon2id", { graph.v150.setBackupKdf(if (it) "argon2id" else "pbkdf2") }, R.drawable.ms_encrypted)
                    }

                }
                "shizuku" -> {
                    ShizukuSection(settings)

                }
                "diagnostics" -> {
                    SectionCard(stringResource(R.string.diag_title), icon = R.drawable.ms_bug_report) {
                        Text(stringResource(R.string.diag_settings_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = onDiagnostics, shape = CircleShape) {
                            Icon(painterResource(R.drawable.ms_bug_report), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.diag_open))
                        }
                    }
                    StorageCard()
                }
                "advanced" -> {
                    NameTemplateCard()
                    AdvancedPage(settings)
                    LegacyProfileCard()
                }
                "about" -> AboutPage()
            }
        }
    }
    }

    val op = pendingOp
    if (op != null) {
        AlertDialog(
            onDismissRequest = { pendingOp = null; password = "" },
            icon = { Icon(painterResource(R.drawable.ms_key), null) },
            title = { Text(stringResource(R.string.key_password_title)) },
            text = {
                Column {
                    if (op == KeyOp.RESTORE) {
                        Text(stringResource(R.string.key_import_warn), style = MaterialTheme.typography.bodySmall, color = c.error)
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text(stringResource(R.string.key_password_hint)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(enabled = password.length >= 6, onClick = {
                    val uri = pendingUri ?: return@Button
                    val pw = password.toCharArray()
                    pendingOp = null; password = ""
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                when (op) {
                                    KeyOp.BACKUP -> context.contentResolver.openOutputStream(uri)!!.use {
                                        kotlinx.coroutines.runBlocking { BackupManager.export(graph, it, pw) }
                                    }
                                    KeyOp.RESTORE -> context.contentResolver.openInputStream(uri)!!.use {
                                        restored = kotlinx.coroutines.runBlocking { BackupManager.import(graph, it, pw) }
                                    }
                                }
                            }
                        }
                        result.onSuccess {
                            if (op == KeyOp.BACKUP) graph.v150.setLastBackupAt(System.currentTimeMillis())
                            val msg = when (op) {
                                KeyOp.BACKUP -> R.string.backup_done
                                KeyOp.RESTORE -> R.string.restore_done
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            keyVersion++
                        }.onFailure {
                            val m = when (it) {
                                is BackupManager.WrongPassword -> context.getString(R.string.backup_wrong_password)
                                is BackupManager.BadFile -> context.getString(R.string.backup_bad_file)
                                else -> context.getString(R.string.key_failed, it.message ?: it.javaClass.simpleName)
                            }
                            Toast.makeText(context, m, Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton({ pendingOp = null; password = "" }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (pinDialog) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { pinDialog = false }) {
            androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(32.dp), color = c.surfaceContainerLow) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    com.milad.micloner.ui.components.SetPinFlow(
                        title = stringResource(R.string.lock_set_pin),
                        confirmTitle = stringResource(R.string.lock_confirm_pin),
                        mismatch = stringResource(R.string.lock_pin_mismatch),
                        onDone = { p -> scope.launch { graph.settings.setLockPin(PinHash.make(p)) }; pinDialog = false },
                    )
                }
            }
        }
    }
    restored?.let { r ->
        val rebuildable = remember(r) { r.records.filter { graph.apps.isInstalled(it.sourcePackage) && !graph.apps.isInstalled(it.clonePackage) } }
        AlertDialog(
            onDismissRequest = { restored = null },
            icon = { Icon(painterResource(R.drawable.ms_download), null) },
            title = { Text(stringResource(R.string.restore_title)) },
            text = {
                Text(
                    stringResource(R.string.restore_body, r.records.size, r.groups, r.presets) + "\n\n" +
                        if (rebuildable.isEmpty()) stringResource(R.string.restore_nothing_to_build)
                        else stringResource(R.string.restore_rebuild_q, rebuildable.size)
                )
            },
            confirmButton = {
                if (rebuildable.isNotEmpty()) Button(onClick = {
                    restored = null
                    if (!graph.installer.canRequestInstalls) {
                        runCatching { context.startActivity(graph.installer.unknownSourcesSettingsIntent()) }
                    } else if (graph.coordinator.recloneAll(rebuildable, BatchKind.RESTORE) > 0) onProgress()
                }) { Text(stringResource(R.string.restore_rebuild)) }
                else TextButton({ restored = null }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { if (rebuildable.isNotEmpty()) TextButton({ restored = null }) { Text(stringResource(R.string.later)) } },
        )
    }
}

// v1.9.4: free up the transient build scratch (merge dirs, export/share temp). Clones and backups are untouched.
@androidx.compose.runtime.Composable
private fun StorageCard() {
    val ctx = LocalContext.current
    val graph = com.milad.micloner.ui.LocalGraph.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    var working by remember { mutableStateOf(false) }
    val bytes by produceState<Long?>(null, refresh) {
        value = withContext(Dispatchers.IO) { com.milad.micloner.core.StorageCleanup.reclaimableBytes(ctx) }
    }
    SectionCard(stringResource(R.string.storage_title), icon = R.drawable.ms_storage) {
        Text(stringResource(R.string.storage_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        val size = bytes
        val label = if (size != null && size > 0L)
            stringResource(R.string.storage_free_n, android.text.format.Formatter.formatShortFileSize(ctx, size))
        else stringResource(R.string.storage_free)
        FilledTonalButton(
            onClick = {
                if (working) return@FilledTonalButton
                working = true
                scope.launch {
                    val freed = withContext(Dispatchers.IO) { com.milad.micloner.core.StorageCleanup.freeUp(ctx, busy = graph.coordinator.isBusy) }
                    working = false; refresh++
                    Toast.makeText(ctx, ctx.getString(R.string.storage_freed, android.text.format.Formatter.formatShortFileSize(ctx, freed)), Toast.LENGTH_SHORT).show()
                }
            },
            shape = CircleShape, enabled = !working && (size == null || size > 0L),
        ) {
            Icon(painterResource(R.drawable.ms_cleaning_services), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(label)
        }
    }
}
