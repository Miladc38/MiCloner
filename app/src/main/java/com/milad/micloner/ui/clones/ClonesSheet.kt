package com.milad.micloner.ui.clones

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.components.StatusPill
import com.milad.micloner.ui.theme.LocalMiExtras

/** All clones of one original, with per-clone Open / Edit / Update / Delete and a "New clone" button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClonesSheet(sourcePackage: String, focus: String?, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val ui = LocalCloneUi.current
    val records by graph.clones.clones.collectAsState(emptyList())
    val outdated by graph.updates.outdated.collectAsState()
    val apps by graph.apps.apps.collectAsState()
    val mine = remember(records, sourcePackage) { records.filter { it.sourcePackage == sourcePackage }.sortedBy { it.index } }
    val outdatedPkgs = remember(outdated) { outdated.mapTo(HashSet()) { it.record.clonePackage } }
    val installed = remember(apps) { apps?.mapTo(HashSet()) { it.packageName } ?: emptySet() }
    val source = remember(apps, sourcePackage) { apps?.firstOrNull { it.packageName == sourcePackage } }
    val c = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = mine.size > 3)
    fun act(f: () -> Unit) { f(); onDismiss() }
    // v2.0.0 #1: deleting is permanent, so a single clone is confirmed here too
    var confirmDelete by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<CloneRecord?>(null) }

    confirmDelete?.let { r ->
        DeleteClonesDialog(listOf(r), onDismiss = { confirmDelete = null }) { confirmDelete = null; act { ui.delete(listOf(r)) } }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(sourcePackage, 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        source?.label ?: mine.firstOrNull()?.sourceLabel ?: sourcePackage,
                        style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(pluralStringResource(R.plurals.clone_count, mine.size, mine.size), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
                Button(onClick = { act { ui.newClone(sourcePackage) } }, shape = CircleShape, contentPadding = PaddingValues(horizontal = 16.dp)) {
                    Icon(painterResource(R.drawable.ms_add), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_new_clone))
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(mine, key = { _, r -> r.clonePackage }) { i, r ->
                    val top = if (i == 0) 24.dp else 8.dp
                    val bottom = if (i == mine.lastIndex) 24.dp else 8.dp
                    SheetRow(
                        r = r,
                        installed = r.clonePackage in installed,
                        outdated = r.clonePackage in outdatedPkgs,
                        highlighted = r.clonePackage == focus,
                        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
                        onOpen = { act { ui.open(r) } },
                        onEdit = { act { ui.edit(r) } },
                        onUpdate = { act { ui.update(listOf(r)) } },
                        onDelete = { confirmDelete = r },
                        onData = { act { ui.openData(r) } },
                        modifier = Modifier.animateItem(placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetRow(
    r: CloneRecord,
    installed: Boolean,
    outdated: Boolean,
    highlighted: Boolean,
    shape: RoundedCornerShape,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onUpdate: () -> Unit,
    onDelete: () -> Unit,
    onData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val saffron = LocalMiExtras.current.saffron
    Surface(
        color = if (highlighted) c.secondaryContainer else c.surfaceContainer,
        shape = shape,
        modifier = modifier.fillMaxWidth().then(if (highlighted) Modifier.border(1.5.dp, c.primary.copy(alpha = 0.5f), shape) else Modifier),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    AppIcon(if (installed) r.clonePackage else r.sourcePackage, 46.dp)
                    if (r.locked) LockDot(Modifier.align(Alignment.BottomEnd))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LtrText(r.clonePackage)
                }
                if (installed) Button(onClick = onOpen, shape = CircleShape, contentPadding = PaddingValues(horizontal = 18.dp)) {
                    Text(stringResource(R.string.action_open))
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !installed -> StatusPill(stringResource(R.string.clone_not_installed), c.errorContainer, c.onErrorContainer)
                    outdated -> StatusPill(stringResource(R.string.clone_update_available), saffron.copy(alpha = 0.24f), c.onSurface)
                    else -> StatusPill(stringResource(R.string.clone_installed), c.tertiaryContainer, c.onTertiaryContainer)
                }
                Spacer(Modifier.weight(1f))
                if (installed) SheetAction(R.drawable.ms_database, stringResource(R.string.action_data), onData)
                // v1.4.0 #12: home-screen shortcut to one of the clone's exported activities
                var shortcutPicker by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                if (installed && !r.locked) SheetAction(R.drawable.ms_touch_app, stringResource(R.string.sc_act_action), { shortcutPicker = true })
                if (shortcutPicker) ActivityShortcutDialog(r.clonePackage, r.label) { shortcutPicker = false }
                SheetAction(R.drawable.ms_edit, stringResource(R.string.action_edit), onEdit)
                SheetAction(
                    R.drawable.ms_refresh, stringResource(R.string.action_update), onUpdate,
                    container = if (outdated || !installed) saffron.copy(alpha = 0.28f) else c.secondaryContainer,
                )
                SheetAction(R.drawable.ms_delete, stringResource(R.string.action_delete), onDelete, container = c.errorContainer, content = c.onErrorContainer)
            }
        }
    }
}

@Composable
private fun SheetAction(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondaryContainer,
    content: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    FilledTonalIconButton(
        onClick = onClick, modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = container, contentColor = content),
    ) { Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(20.dp)) }
}

/** Small lock badge for locked clones. */
@Composable
fun LockDot(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.size(20.dp).clip(CircleShape).background(c.surface).padding(2.dp).clip(CircleShape).background(c.primary),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(R.drawable.ms_lock), null, tint = c.onPrimary, modifier = Modifier.size(11.dp)) }
}


/** v1.4.0 #12: lists the clone's exported activities; picking one asks the launcher to pin a shortcut to it. */
@Composable
private fun ActivityShortcutDialog(clonePackage: String, label: String, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val entries by androidx.compose.runtime.produceState<List<com.milad.micloner.core.ActivityShortcuts.Entry>?>(null, clonePackage) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.milad.micloner.core.ActivityShortcuts.exportedActivities(context, clonePackage) }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_touch_app), null) },
        title = { Text(stringResource(R.string.sc_act_title)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(stringResource(R.string.sc_act_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val list = entries
                when {
                    list == null -> androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    list.isEmpty() -> Text(stringResource(R.string.sc_act_none))
                    else -> list.forEach { e ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            val ok = com.milad.micloner.core.ActivityShortcuts.pin(context, clonePackage, label, e)
                            android.widget.Toast.makeText(context, if (ok) R.string.sc_act_pinned else R.string.sc_act_unsupported, android.widget.Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }.padding(vertical = 8.dp, horizontal = 4.dp)) {
                            Text(if (e.isLauncher) e.label + " ★" else e.label, style = MaterialTheme.typography.bodyLarge)
                            LtrText(e.name.removePrefix(clonePackage))
                        }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
