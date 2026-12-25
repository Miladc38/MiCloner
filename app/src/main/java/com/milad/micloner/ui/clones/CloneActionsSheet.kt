package com.milad.micloner.ui.clones

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.components.StatusPill
import com.milad.micloner.ui.theme.LocalMiExtras

/** Everything the actions sheet can do; the Clones screen wires each one. */
internal class CloneActions(
    val open: () -> Unit,
    /** v1.7.3 #2: a new clone of this clone's source app (same as Apps → New clone). */
    val newClone: () -> Unit,
    val update: () -> Unit,
    val edit: () -> Unit,
    val lock: () -> Unit,
    val appData: () -> Unit,
    val note: () -> Unit,
    val tags: () -> Unit,
    val group: () -> Unit,
    val pin: (Boolean) -> Unit,
    val hide: () -> Unit,
    val unhide: () -> Unit,
    val freeze: (Boolean) -> Unit,
    val lockShortcut: () -> Unit,
    val shareApk: () -> Unit,
    val saveApk: () -> Unit,
    val report: () -> Unit,
    val insights: () -> Unit,
    val tools: () -> Unit,
    val liveRuntime: () -> Unit = {},
    val changes: () -> Unit,
    val obb: () -> Unit,
    /** v1.7.2 link handling (research/17 §2): links of the app open in this clone (true) or the original again (false). */
    val links: (Boolean) -> Unit,
    val linksHere: Boolean,
    val rollback: () -> Unit,
    val keyMissing: () -> Unit,
    val uninstall: () -> Unit,
    val remove: () -> Unit,
    /** v1.7.4: Move to folder (no folder, its app folder, another folder, a new one). */
    val folder: () -> Unit = {},
    /** v1.7.5 #1: take the clone out of the folder it shows in (asks first; null when it is a plain tile). */
    val removeFromFolder: (() -> Unit)? = null,
    /** v1.7.4 #5: take the clone out of its group (null when it has none). */
    val removeFromGroup: (() -> Unit)? = null,
    val groupName: String? = null,
    val folderName: String? = null,
    /** Apps → Cloned: start selecting with this clone. */
    val select: (() -> Unit)? = null,
)

private data class Act(val icon: Int, val label: String, val run: () -> Unit)

/**
 * v1.7.2 #7: the clone's actions as one compact sheet — header, four primary buttons (Open, Edit, Lock, App data),
 * three short groups (Organize · Share · Advanced) as two-column tiles, and Uninstall last, in red.
 * Every action closes the sheet first, then runs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CloneActionsSheet(cell: CloneCell, a: CloneActions, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val r = cell.record
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun go(f: () -> Unit): () -> Unit = { onDismiss(); f() }
    val rollback = remember(r.clonePackage, r.updatedAt) { if (cell.installed) com.milad.micloner.core.Rollback.info(ctx, r.clonePackage) else null }
    val privileged = com.milad.micloner.installer.Privileged.ready

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            // ---- header --------------------------------------------------------------------------------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box { CloneIconImage(cell, 52.dp) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() })
                    LtrText(r.clonePackage)
                    r.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.primary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val ex = LocalMiExtras.current
                when {
                    !cell.installed -> StatusPill(stringResource(R.string.clone_not_installed), c.errorContainer, c.onErrorContainer)
                    r.keyMissing || r.keyKind == "legacy" -> Surface(onClick = go(a.keyMissing), color = ex.saffron.copy(alpha = 0.25f), shape = CircleShape) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ms_key), null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.key_missing_pill), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    cell.frozen -> StatusPill(stringResource(R.string.clone_frozen), c.secondaryContainer, c.onSecondaryContainer)
                    cell.outdated -> StatusPill(stringResource(R.string.clone_update_available), ex.saffron.copy(alpha = 0.22f), c.onSurface)
                    else -> StatusPill(stringResource(R.string.clone_installed), c.tertiaryContainer, c.onTertiaryContainer)
                }
                if (r.locked) StatusPill(stringResource(R.string.lock_locked), c.primaryContainer, c.onPrimaryContainer)
                if (r.pinnedVersion) StatusPill(stringResource(R.string.ca_pinned), c.surfaceContainerHighest, c.onSurfaceVariant)
            }
            // where it is organised: its group and its folder (v1.7.4)
            if (a.groupName != null || a.folderName != null) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    a.groupName?.let { StatusPill(stringResource(R.string.ca_in_group, it), c.secondaryContainer, c.onSecondaryContainer, Modifier.weight(1f, fill = false)) }
                    a.folderName?.let { StatusPill(stringResource(R.string.ca_in_folder, it), c.surfaceContainerHighest, c.onSurfaceVariant, Modifier.weight(1f, fill = false)) }
                }
            }

            // ---- update / reinstall, when it applies ---------------------------------------------------------
            val canBuild = cell.sourceInstalled && !(cell.installed && r.keyMissing)
            if ((cell.outdated || !cell.installed) && canBuild) {
                Spacer(Modifier.height(14.dp))
                Button(onClick = go(a.update), shape = CircleShape, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary)) {
                    Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (cell.installed) R.string.action_update else R.string.action_reinstall), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // ---- four primary actions ------------------------------------------------------------------------
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val openAct = if (cell.installed && cell.frozen && privileged) Act(R.drawable.ms_ac_unit, stringResource(R.string.action_unfreeze)) { a.freeze(false) }
                    else Act(R.drawable.ms_open_in_new, stringResource(R.string.action_open), a.open)
                PrimaryAction(openAct.icon, openAct.label, enabled = cell.installed, emphasized = true, onClick = go(openAct.run), modifier = Modifier.weight(1f).fillMaxHeight())
                PrimaryAction(R.drawable.ms_edit, stringResource(R.string.action_edit), onClick = go(a.edit), modifier = Modifier.weight(1f).fillMaxHeight())
                PrimaryAction(if (r.locked) R.drawable.ms_lock else R.drawable.ms_lock_open, stringResource(R.string.ca_lock), enabled = cell.installed, onClick = go(a.lock), modifier = Modifier.weight(1f).fillMaxHeight())
                PrimaryAction(R.drawable.ms_database, stringResource(R.string.ca_app_data), enabled = cell.installed, onClick = go(a.appData), modifier = Modifier.weight(1f).fillMaxHeight())
            }

            // ---- grouped sections ----------------------------------------------------------------------------
            val organize = buildList {
                if (cell.sourceInstalled) add(Act(R.drawable.ms_add, stringResource(R.string.ca_new_clone), a.newClone))
                add(Act(R.drawable.ms_edit, stringResource(R.string.clone_note), a.note))
                add(Act(R.drawable.ms_sell, stringResource(R.string.tags_menu), a.tags))
                a.select?.let { add(Act(R.drawable.ms_check, stringResource(R.string.ca_select), it)) }
                add(Act(R.drawable.ms_folder_open, stringResource(R.string.fo_move), a.folder))
                a.removeFromFolder?.let { add(Act(R.drawable.ms_folder_off, stringResource(R.string.fo_remove_from), it)) }
                add(Act(R.drawable.ms_group_add, stringResource(if (a.groupName != null) R.string.group_move else R.string.ca_add_to_group), a.group))
                a.removeFromGroup?.let { add(Act(R.drawable.ms_label_off, stringResource(R.string.ca_remove_from_group), it)) }
                if (cell.installed && !r.keyMissing) add(Act(R.drawable.ms_push_pin, stringResource(if (r.pinnedVersion) R.string.unpin_version else R.string.pin_version)) { a.pin(!r.pinnedVersion) })
                if (cell.hidden) add(Act(R.drawable.ms_visibility, stringResource(R.string.cl_unhide), a.unhide))
                else add(Act(R.drawable.ms_visibility_off, stringResource(R.string.cl_hide), a.hide))
                if (cell.installed && privileged && !cell.frozen) add(Act(R.drawable.ms_ac_unit, stringResource(R.string.action_freeze)) { a.freeze(true) })
                if (cell.installed && r.locked) add(Act(R.drawable.ms_home, stringResource(R.string.lock_add_shortcut), a.lockShortcut))
            }
            val share = buildList {
                if (cell.installed) add(Act(R.drawable.ms_upload, stringResource(R.string.apk_share), a.shareApk))
                if (cell.installed) add(Act(R.drawable.ms_download, stringResource(R.string.apk_save), a.saveApk))
                add(Act(R.drawable.ms_bug_report, stringResource(R.string.clone_report), a.report))
            }
            val advanced = buildList {
                if (cell.installed) add(Act(R.drawable.ms_insights, stringResource(R.string.ins_menu), a.insights))
                if (cell.installed) add(Act(R.drawable.ms_developer_mode, stringResource(R.string.tools_menu), a.tools))
                if (cell.installed) add(Act(R.drawable.ms_tune, stringResource(R.string.rt_live_menu), a.liveRuntime))
                add(Act(R.drawable.ms_info, stringResource(R.string.what_changed), a.changes))
                if (cell.installed) add(Act(R.drawable.ms_sports_esports, stringResource(R.string.obb_menu), a.obb))
                if (cell.installed && android.os.Build.VERSION.SDK_INT >= 31)
                    add(Act(R.drawable.ms_public, stringResource(if (a.linksHere) R.string.lh_restore else R.string.lh_open_here)) { a.links(!a.linksHere) })
                if (cell.installed && rollback != null && !r.keyMissing) add(Act(R.drawable.ms_undo, stringResource(R.string.rollback_to, com.milad.micloner.core.Rollback.label(rollback)), a.rollback))
            }
            ActionGroup(stringResource(R.string.ca_organize), organize, ::go)
            ActionGroup(stringResource(R.string.ca_share), share, ::go)
            ActionGroup(stringResource(R.string.ca_advanced), advanced, ::go)

            // ---- destructive, last --------------------------------------------------------------------------
            Spacer(Modifier.height(16.dp))
            val del = if (cell.installed) Act(R.drawable.ms_delete, stringResource(R.string.action_uninstall), a.uninstall)
                else Act(R.drawable.ms_delete, stringResource(R.string.cl_remove), a.remove)
            Surface(onClick = go(del.run), color = c.errorContainer.copy(alpha = 0.55f), contentColor = c.error, shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(painterResource(del.icon), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(del.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PrimaryAction(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, emphasized: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "pa")
    val bg = if (emphasized) c.primary else c.secondaryContainer
    val fg = if (emphasized) c.onPrimary else c.onSecondaryContainer
    Column(
        modifier.graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else 0.38f }
            .clip(RoundedCornerShape(22.dp)).background(c.surfaceContainerHigh)
            .clickable(src, androidx.compose.material3.ripple(), enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ActionGroup(title: String, items: List<Act>, go: (() -> Unit) -> () -> Unit) {
    if (items.isEmpty()) return
    val c = MaterialTheme.colorScheme
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.labelLarge, color = c.primary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
    Column(Modifier.clip(RoundedCornerShape(22.dp)).background(c.surfaceContainer).padding(4.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                row.forEach { act -> ActionTile(act, go(act.run), Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ActionTile(act: Act, onClick: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(act.icon), null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(act.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
