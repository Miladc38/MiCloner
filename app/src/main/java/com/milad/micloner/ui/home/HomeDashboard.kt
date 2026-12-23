package com.milad.micloner.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.launch
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.ActivityLog
import com.milad.micloner.installer.ShizukuBridge
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Callbacks the dashboard needs from the root (navigation lives there). */
class HomeActions(
    val openApps: () -> Unit,
    val openClones: () -> Unit,
    val openSettings: () -> Unit,
    val pickApk: () -> Unit,
    val openUpdates: () -> Unit,
    val createFromData: () -> Unit,
    val openDiagnostics: () -> Unit,
    val openActivity: () -> Unit,
    /** v2.1.0: Settings → Recovery & backup (from the backup reminder). */
    val openBackup: () -> Unit = openSettings,
)

/**
 * v1.5.0 #68 Home dashboard (App Cloner 4 Home, reimagined): counts, update prompt with "Remind me later" and Close,
 * Shizuku / root status, quick actions and recent activity — all from the existing state flows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeDashboard(a: HomeActions) {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val ex = LocalMiExtras.current
    val records by graph.clones.clones.collectAsState(emptyList())
    val apps by graph.apps.apps.collectAsState()
    val groups by graph.groups.groups.collectAsState(emptyList())
    val outdated by graph.updates.outdated.collectAsState()
    val dismissed by graph.v150.updatesDismissed.collectAsState()
    val snoozedUntil by graph.v150.updatesSnoozedUntil.collectAsState()
    val live = records.filter { it.deletedAt == null }

    // v2.3.0 transparent: the app-wide background + bubbles show through (MiClonerRoot paints the background colour)
    Box(Modifier.fillMaxSize()) {
        // glow (+ aurora) behind the page
        Canvas(Modifier.fillMaxWidth().height(420.dp)) {
            drawCircle(Brush.radialGradient(listOf(ex.glow.copy(alpha = ex.glow.alpha * 2.2f), Color.Transparent), Offset(size.width * 0.2f, 0f), size.width), size.width, Offset(size.width * 0.2f, 0f))
            ex.glow2?.let { g -> drawCircle(Brush.radialGradient(listOf(g.copy(alpha = g.alpha * 2f), Color.Transparent), Offset(size.width, size.height * 0.5f), size.width * 0.8f), size.width * 0.8f, Offset(size.width, size.height * 0.5f)) }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = com.milad.micloner.ui.components.navClearance()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HomeTitle()
            CountsRow(live.size, apps?.count { !it.isSystem }, groups.size, a)

            // ---- updates: Update all · Remind me later (1 day / 1 week) · Close -------------------------------
            val keys = remember(outdated) { outdated.map { "${it.record.clonePackage}:${it.newVersionCode}" }.toSet() }
            val now = System.currentTimeMillis()
            val showUpdates = outdated.isNotEmpty() && now >= snoozedUntil && !dismissed.containsAll(keys)
            AnimatedVisibility(showUpdates, enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                UpdatesCard(outdated.size, outdated.take(3).map { Triple(it.record.clonePackage, it.record.label, it.newVersionName ?: it.newVersionCode.toString()) },
                    onUpdate = a.openUpdates,
                    onSnooze = { ms -> graph.v150.snoozeUpdates(System.currentTimeMillis() + ms) },
                    onClose = { graph.v150.dismissUpdates(dismissed + keys) })
            }
            if (outdated.isNotEmpty() && !showUpdates) {
                Row(Modifier.clip(CircleShape).background(c.surfaceContainerHigh).clickable(onClick = a.openUpdates).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ms_snooze), null, Modifier.size(16.dp), tint = c.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(pluralStringResource(R.plurals.home_updates_quiet, outdated.size, outdated.size), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                }
            }

            // ---- v2.1.0 backup reminder: clones exist and no backup in 30 days; "Later" hides it for two weeks ----------
            val lastBackup by graph.v150.lastBackupAt.collectAsState()
            val nudgeUntil by graph.v150.backupNudgeUntil.collectAsState()
            val showBackup = live.isNotEmpty() && now >= nudgeUntil && (lastBackup == 0L || now - lastBackup > 30L * 24 * 3_600_000L)
            AnimatedVisibility(showBackup, enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                BackupNudgeCard(lastBackup, onBackup = a.openBackup,
                    onLater = { graph.v150.snoozeBackupNudge(System.currentTimeMillis() + 14L * 24 * 3_600_000L) })
            }

            StatusRow(a)
            QuickActions(a)
            RecentActivity(a)
        }
    }
}

@Composable
private fun HomeTitle() {
    // v2.3.1: the time-of-day greeting is gone; the title shares one row with a quick dark / light switch
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Mi Cloner", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
            maxLines = 1, modifier = Modifier.weight(1f),
        )
        QuickThemeToggle()
    }
}

/**
 * v2.3.1 quick dark / light switch (like Telegram's moon / sun): moon while the app is light, sun while it is dark.
 * Writes the same theme setting as Settings → Appearance (Light / Dark); when that setting follows the system it
 * switches to the opposite of what is on screen now. Colours ease over (~300 ms, no activity restart) and the icon
 * turns and cross-fades. Settings → Appearance can still set it back to "System".
 */
@Composable
private fun QuickThemeToggle() {
    val graph = LocalGraph.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val dark = LocalMiExtras.current.isDark
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val label = stringResource(if (dark) R.string.theme_quick_light else R.string.theme_quick_dark)
    // the icon turns only after a tap here (not every time Home opens)
    var tapped by remember { androidx.compose.runtime.mutableStateOf(false) }
    IconButton(
        onClick = {
            tapped = true
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            val next = if (dark) com.milad.micloner.data.ThemeMode.LIGHT else com.milad.micloner.data.ThemeMode.DARK
            scope.launch { graph.settings.setTheme(next) }
        },
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = dark,
            transitionSpec = {
                (fadeIn(androidx.compose.animation.core.tween(260)) + androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(260), initialScale = 0.6f))
                    .togetherWith(fadeOut(androidx.compose.animation.core.tween(180)) + androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(180), targetScale = 0.6f))
            },
            label = "themeIcon",
        ) { isDark ->
            // a quarter turn as the new icon arrives
            val turn = remember { androidx.compose.animation.core.Animatable(if (tapped) -90f else 0f) }
            LaunchedEffect(Unit) { turn.animateTo(0f, androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            Icon(
                painterResource(if (isDark) R.drawable.ms_sunny else R.drawable.ms_dark_mode),
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn.value },
            )
        }
    }
}

/** v2.1.0: friendly reminder to keep a fresh .micloner backup. */
@Composable
private fun BackupNudgeCard(lastBackup: Long, onBackup: () -> Unit, onLater: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(c.secondaryContainer).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.onSecondaryContainer.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ms_backup), null, tint = c.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.home_backup_title), style = MaterialTheme.typography.titleMedium, color = c.onSecondaryContainer)
            Text(
                if (lastBackup > 0) stringResource(R.string.backup_last, android.text.format.DateUtils.getRelativeTimeSpanString(lastBackup, System.currentTimeMillis(), android.text.format.DateUtils.DAY_IN_MILLIS).toString())
                else stringResource(R.string.home_backup_desc),
                style = MaterialTheme.typography.bodySmall, color = c.onSecondaryContainer.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onBackup, shape = CircleShape) { Text(stringResource(R.string.home_backup_now)) }
                TextButton(onClick = onLater) { Text(stringResource(R.string.home_backup_later), color = c.onSecondaryContainer) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CountsRow(clones: Int, apps: Int?, groups: Int, a: HomeActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // v1.7.2 #9: one shape, one icon size, equal widths — the three tiles line up exactly
        val shape = MaterialShapes.Cookie9Sided.toShape()
        CountTile(clones, stringResource(R.string.home_clones), R.drawable.ms_content_copy, shape, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, Modifier.weight(1f), a.openClones)
        CountTile(apps, stringResource(R.string.home_apps), R.drawable.ms_apps, shape, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, Modifier.weight(1f), a.openApps)
        CountTile(groups, stringResource(R.string.home_groups), R.drawable.ms_folder_open, shape, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, Modifier.weight(1f), a.openClones)
    }
}

@Composable
private fun CountTile(n: Int?, label: String, icon: Int, shape: Shape, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(n) { if (n != null) shown.animateTo(n.toFloat(), tween(700)) }
    val spin = rememberInfiniteTransition(label = "tile")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000), RepeatMode.Restart), label = "r")
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "p")
    Column(
        modifier.graphicsLayer { scaleX = press; scaleY = press }.clip(MaterialTheme.shapes.large).background(bg)
            .clickable(src, androidx.compose.material3.ripple(), onClick = onClick).padding(14.dp),
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(40.dp).graphicsLayer { rotationZ = angle }.clip(shape).background(fg.copy(alpha = 0.14f)))
            Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(if (n == null) "…" else String.format(Locale.getDefault(), "%d", shown.value.toInt()), style = MaterialTheme.typography.headlineMedium, color = fg)
        Text(label, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun UpdatesCard(count: Int, first: List<Triple<String, String, String>>, onUpdate: () -> Unit, onSnooze: (Long) -> Unit, onClose: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val saffron = LocalMiExtras.current.saffron
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(saffron.copy(alpha = 0.22f), c.surfaceContainerHigh)))
            .border(1.dp, saffron.copy(alpha = 0.35f), MaterialTheme.shapes.large).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(saffron), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ms_system_update), null, tint = com.milad.micloner.ui.theme.onAccentColor(saffron), modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(pluralStringResource(R.plurals.home_updates_title, count, count), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.home_updates_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ms_close), stringResource(R.string.home_close)) }
        }
        Spacer(Modifier.height(8.dp))
        first.forEach { (pkg, label, ver) ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg, 28.dp)
                Spacer(Modifier.width(10.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("→ $ver", style = MaterialTheme.typography.labelMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr), color = c.primary)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onUpdate, shape = CircleShape) { Text(stringResource(R.string.home_update)) }
            Box {
                FilledTonalButton(onClick = { menu = true }, shape = CircleShape) {
                    Icon(painterResource(R.drawable.ms_snooze), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.home_remind_later))
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.home_remind_day)) }, onClick = { menu = false; onSnooze(24 * 3_600_000L) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.home_remind_week)) }, onClick = { menu = false; onSnooze(7 * 24 * 3_600_000L) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusRow(a: HomeActions) {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val shizuku by ShizukuBridge.status.collectAsState()
    val root by graph.v150.root.collectAsState()
    val comp by graph.v150.backupCompression.collectAsState()
    val kdf by graph.v150.backupKdf.collectAsState()
    Column {
        Text(stringResource(R.string.home_status), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val ok = c.tertiary
            StatusChip("Shizuku", stringResource(if (shizuku == ShizukuBridge.Status.READY) R.string.home_ready else R.string.home_off), if (shizuku == ShizukuBridge.Status.READY) ok else c.outline, R.drawable.ms_bolt, a.openSettings)
            StatusChip(stringResource(R.string.home_root), stringResource(if (root) R.string.home_on else R.string.home_off), if (root) ok else c.outline, R.drawable.ms_terminal, a.openSettings)
            StatusChip(stringResource(R.string.home_backups), (if (comp == "zstd") "zstd" else "gzip") + " · " + (if (kdf == "argon2id") "Argon2id" else "PBKDF2"), c.primary, R.drawable.ms_encrypted, a.openSettings)
        }
    }
}

@Composable
private fun StatusChip(title: String, value: String, dot: Color, icon: Int, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(CircleShape).background(c.surfaceContainerHigh).clickable(onClick = onClick).padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(4.dp))
        Text(value, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickActions(a: HomeActions) {
    val c = MaterialTheme.colorScheme
    Column {
        Text(stringResource(R.string.home_quick), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        val items = listOf(
            Triple(R.string.home_qa_clone, R.drawable.ms_content_copy, a.openApps) to MaterialShapes.Cookie9Sided,
            Triple(R.string.home_qa_apk, R.drawable.ms_upload_file, a.pickApk) to MaterialShapes.Cookie9Sided,
            Triple(R.string.home_qa_updates, R.drawable.ms_refresh, a.openUpdates) to MaterialShapes.Cookie9Sided,
            Triple(R.string.home_qa_from_data, R.drawable.ms_restore_page, a.createFromData) to MaterialShapes.Cookie9Sided,
            Triple(R.string.home_qa_backup, R.drawable.ms_backup, a.openSettings) to MaterialShapes.Cookie9Sided,
            Triple(R.string.home_qa_diag, R.drawable.ms_bug_report, a.openDiagnostics) to MaterialShapes.Cookie9Sided,
        )
        val tints = listOf(c.primary, c.tertiary, LocalMiExtras.current.saffron, c.secondary, c.primary, c.tertiary)
        items.chunked(3).forEachIndexed { row, chunk ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                chunk.forEachIndexed { i, (t, shape) ->
                    val (label, icon, go) = t
                    val tint = tints[row * 3 + i]
                    val src = remember { MutableInteractionSource() }
                    val pressed by src.collectIsPressedAsState()
                    val s by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.45f, stiffness = 650f), label = "qa")
                    Column(Modifier.weight(1f).fillMaxHeight().graphicsLayer { scaleX = s; scaleY = s }.clip(MaterialTheme.shapes.large).background(c.surfaceContainerLow)
                        .clickable(src, androidx.compose.material3.ripple(), onClick = go).padding(vertical = 14.dp, horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(46.dp).clip(shape.toShape()).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                            Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentActivity(a: HomeActions) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val list by produceState(emptyList<ActivityLog.Entry>()) { delay(150); value = withContext(Dispatchers.IO) { ActivityLog.read(ctx).take(5) } }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(c.surfaceContainerLow).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.activity_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = a.openActivity) { Text(stringResource(R.string.home_see_all)) }
        }
        if (list.isEmpty()) Text(stringResource(R.string.activity_empty), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        list.forEach { e ->
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(e.pkg, 30.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.label.ifEmpty { e.pkg }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(com.milad.micloner.ui.clones.activityKindLabel(e.kind) + " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(e.at)),
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        }
    }
}
