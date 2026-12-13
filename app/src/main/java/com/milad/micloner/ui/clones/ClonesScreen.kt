package com.milad.micloner.ui.clones

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.milad.micloner.R
import com.milad.micloner.core.LockShortcuts
import com.milad.micloner.data.CloneGroup
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.BitmapIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.components.StatusPill
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import com.milad.micloner.ui.editor.toLocalDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Re-reads package state each time the screen resumes (after install/uninstall dialogs). */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

/** Group colours offered when creating a group. */
val GROUP_COLORS = listOf(
    Brand.Lapis, Brand.Firouzeh, Brand.Saffron, Color(0xFFE0566F), Color(0xFF8E5BD8), Color(0xFF2F8F5B), Color(0xFF3B8EDB), Color(0xFF7A7F94),
)

private data class CloneRow(val record: CloneRecord, val installed: Boolean, val sourceInstalled: Boolean, val outdated: Boolean, val frozen: Boolean = false) {
    val hidden: Boolean get() = record.hidden
}

private const val FILTER_ALL = "__all"
private const val FILTER_NONE = "__none"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClonesScreen(onPickApp: () -> Unit, onSelectionMode: (Boolean) -> Unit = {}) {
    val graph = LocalGraph.current
    val ui = LocalCloneUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allRecords by graph.clones.clones.collectAsState(emptyList())
    // v2.0.0 #1: deleting is permanent; records still marked deleted by 1.x are hidden until the start-up purge wipes them
    val records = remember(allRecords) { allRecords.filter { !it.isDeleted } }
    var showActivity by remember { mutableStateOf(false) }
    val saveAllLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            val list = records.filter { graph.apps.isInstalled(it.clonePackage) }
            val n = withContext(Dispatchers.IO) { com.milad.micloner.core.ApkExport.saveAll(context, list.map { it.clonePackage to it.label }, tree) }
            android.widget.Toast.makeText(context, context.getString(R.string.apk_saved_n, n, list.size), android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val groups by graph.groups.groups.collectAsState(emptyList())
    val batch by graph.coordinator.batch.collectAsState()
    val outdated by graph.updates.outdated.collectAsState()
    val tick = rememberResumeTick()
    val outdatedPkgs = remember(outdated) { outdated.mapTo(HashSet()) { it.record.clonePackage } }
    var refreshTick by remember { mutableIntStateOf(0) }
    // v1.7.1 #4 hidden clones, #5 removal with leftovers, #7 folders per source app
    var showHidden by rememberSaveable { mutableStateOf(false) }
    // v1.7.4: folders (rename / colour / pin / edit / ungroup) and the actions sheet are shared with Apps → Cloned
    val folderStore = remember { FolderStore.get(context) }
    val fs by folderStore.state.collectAsState()
    val foldersOn = fs.enabled
    val launcher = rememberCloneLauncherState()
    var groupOptionsFor by remember { mutableStateOf<CloneGroup?>(null) }
    var groupMembersFor by remember { mutableStateOf<CloneGroup?>(null) }
    // ---- v1.7.5 #4: multi-select like the phone's gallery ("Select" or long-press a clone) ---------------------------
    var selectMode by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var assignManyFor by remember { mutableStateOf<List<String>?>(null) }
    var newGroupForMany by remember { mutableStateOf<List<String>?>(null) }
    var deleteManyFor by remember { mutableStateOf<List<CloneRecord>?>(null) }
    fun exitSelection() { selectMode = false; selection = emptySet() }
    // v1.7.6 #2: the folder page has its own selection; while it is on, the bottom nav makes room for its action bar too
    androidx.compose.runtime.LaunchedEffect(selectMode, launcher.folderSelecting) { onSelectionMode(selectMode || launcher.folderSelecting) }
    DisposableEffect(Unit) { onDispose { onSelectionMode(false) } }
    androidx.activity.compose.BackHandler(enabled = selectMode && launcher.openFolder == null) { exitSelection() }
    launcher.afterBulk = { exitSelection() }
    val rows0 by produceState(emptyList<CloneRow>(), records, tick, batch?.finished, outdatedPkgs, refreshTick) {
        value = withContext(Dispatchers.IO) {
            records.map { r ->
                CloneRow(r, graph.apps.isInstalled(r.clonePackage), graph.apps.isInstalled(r.sourcePackage), r.clonePackage in outdatedPkgs,
                    frozen = runCatching { !context.packageManager.getApplicationInfo(r.clonePackage, android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS).enabled }.getOrDefault(false))
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(tick) { graph.updates.refresh(notify = false) }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    var editGroup by remember { mutableStateOf<CloneGroup?>(null) }
    var newGroup by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    val groupIds = remember(groups) { groups.mapTo(HashSet()) { it.id } }
    // v1.3.1 S2: search (name, package, original, note) + sort inside each group
    val settings by graph.settings.settings.collectAsState(com.milad.micloner.data.AppSettings())
    var query by rememberSaveable { mutableStateOf("") }
    // v1.4.1 tags (research/12 #1): AND filter over the chips
    var tagFilter by remember { mutableStateOf(emptyList<String>()) }
    val allTags = remember(records) { com.milad.micloner.engine.CloneTags.all(records.map { it.tags }) }
    // v2.1.0: "By original app" order and a Reverse-order switch
    val sortDesc by graph.v150.cloneSortDesc.collectAsState()
    val sortedRows = remember(rows0, query, settings.cloneSort, tagFilter, sortDesc) {
        val mode = com.milad.micloner.engine.ListSorting.parse(settings.cloneSort)
        com.milad.micloner.engine.ListSorting.sort(
            rows0.filter {
                com.milad.micloner.engine.ListSorting.matches(query, it.record.label, it.record.clonePackage, it.record.sourceLabel, it.record.note, it.record.tags.joinToString(" ")) &&
                    com.milad.micloner.engine.CloneTags.matches(it.record.tags, tagFilter)
            },
            mode, emptySet(), { it.record.clonePackage }, { it.record.label },
            updated = { if (mode == com.milad.micloner.engine.ListSorting.Mode.CREATED) it.record.createdAt else it.record.updatedAt },
            descending = sortDesc,
            source = { it.record.sourceLabel },
        )
    }
    val rows = remember(sortedRows) { sortedRows.filter { !it.hidden } }
    androidx.compose.runtime.LaunchedEffect(rows0) {
        val alive = rows0.mapTo(HashSet()) { it.record.clonePackage }
        if (selection.any { it !in alive }) selection = selection.filterTo(HashSet()) { it in alive }
    }
    val hiddenRows = remember(sortedRows) { sortedRows.filter { it.hidden } }

    // Sections: when filtering "All", one section per group (user order), then "Ungrouped".
    val sections: List<Pair<CloneGroup?, List<CloneRow>>> = remember(rows, groups, filter) {
        fun of(gid: String?) = rows.filter { (it.record.groupId?.takeIf { g -> g in groupIds }) == gid }
        when (filter) {
            FILTER_ALL -> if (groups.isEmpty()) listOf(null to rows)
            else groups.map { it to of(it.id) }.filter { it.second.isNotEmpty() } + listOf(null to of(null)).filter { it.second.isNotEmpty() }
            FILTER_NONE -> listOf(null to of(null))
            else -> listOf(groups.firstOrNull { it.id == filter } to of(filter))
        }
    }


    // v1.7.2 #6 #7: launcher grid + folders per source app; one actions sheet for every clone
    fun cellOf(row: CloneRow) = CloneCell(row.record, row.installed, row.sourceInstalled, row.outdated, row.frozen)
    val allCells = remember(rows0) { rows0.map(::cellOf) }
    val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> androidx.compose.foundation.lazy.grid.GridItemSpan) =
        { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
    val placement = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.8f, stiffness = 380f)

    Box(Modifier.fillMaxSize()) {
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(com.milad.micloner.ui.theme.LocalMiLayout.current.gridCell),
        modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.35f to c.background)),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = com.milad.micloner.ui.components.navClearance()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "header", span = full) {
            Column(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 28.dp, bottom = 12.dp, start = 8.dp, end = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.clones_title), style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
                    if (records.isNotEmpty() && !selectMode) FilledTonalButton(onClick = { selectMode = true }, shape = CircleShape,
                        contentPadding = PaddingValues(start = 14.dp, end = 18.dp)) {
                        Icon(painterResource(R.drawable.ms_check), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cl_select), maxLines = 1)
                    }
                }
                if (records.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.cloned_count, records.size), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                    com.milad.micloner.ui.components.FirstRunHint("clones_v173", R.string.hint_clones, Modifier.padding(top = 12.dp))
                }
            }
        }
        val running = batch
        if (running != null && !running.finished) {
            item(key = "running", span = full) {
                val cur = running.items.getOrNull(running.current)
                Surface(
                    onClick = ui.openProgress, color = c.tertiaryContainer, shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (cur != null) AppIcon(cur.params.sourcePackage, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        // v2.2.0: the stage in words + a slim bar, so a long build in the background reads as alive
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (running.isSingle) cur?.params?.label ?: stringResource(R.string.progress_building)
                                else stringResource(R.string.batch_notif_title, running.current + 1, running.items.size),
                                color = c.onTertiaryContainer, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            if (cur != null && !cur.finished && cur.phase != com.milad.micloner.core.JobPhase.QUEUED) {
                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                Text(
                                    listOfNotNull(stringResource(com.milad.micloner.core.BuildProgress.stageRes(cur)), com.milad.micloner.core.BuildProgress.apkOf(ctx, cur)).joinToString(" · "),
                                    color = c.onTertiaryContainer.copy(alpha = 0.78f), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            val bar by androidx.compose.animation.core.animateFloatAsState(running.overall, androidx.compose.animation.core.spring(stiffness = 120f), label = "run")
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { bar }, modifier = Modifier.fillMaxWidth().height(4.dp),
                                color = c.tertiary, trackColor = c.onTertiaryContainer.copy(alpha = 0.12f), drawStopIndicator = {},
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.notif_progress_sub, (running.overall * 100).toInt().coerceIn(0, 100)), color = c.onTertiaryContainer, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        if (outdated.isNotEmpty() && (running == null || running.finished)) {
            item(key = "updates", span = full) {
                val saffron = LocalMiExtras.current.saffron
                Surface(
                    onClick = ui.openUpdates, color = saffron.copy(alpha = 0.2f), shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).animateItem(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(saffron), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ms_refresh), null, tint = Brand.Midnight, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.updates_title), style = MaterialTheme.typography.titleMedium)
                            Text(pluralStringResource(R.plurals.updates_banner, outdated.size, outdated.size), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        FilledTonalButton(onClick = ui.openUpdates, shape = CircleShape) { Text(stringResource(R.string.updates_review)) }
                    }
                }
            }
        }
        if (records.isEmpty()) {
            item(key = "empty", span = full) { EmptyState(onPickApp) }
        } else {
            item(key = "search", span = full) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.TextField(
                        value = query, onValueChange = { query = it }, modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        placeholder = { Text(stringResource(R.string.clones_search)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(painterResource(R.drawable.ms_close), stringResource(R.string.cancel)) } },
                        singleLine = true, shape = CircleShape,
                        colors = androidx.compose.material3.TextFieldDefaults.colors(
                            focusedContainerColor = c.surfaceContainerHigh, unfocusedContainerColor = c.surfaceContainerHigh,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                    Box {
                        var sortOpen by remember { mutableStateOf(false) }
                        com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_tune, stringResource(R.string.clones_more), { sortOpen = true },
                            Modifier.padding(start = 8.dp), size = 52.dp)
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }, shape = MaterialTheme.shapes.medium) {
                            listOf("NAME" to R.string.sort_name, "CREATED" to R.string.sort_created, "UPDATED" to R.string.sort_updated,
                                "SOURCE" to R.string.sort_source).forEach { (k, l) ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(l)) },
                                    leadingIcon = { if (settings.cloneSort == k) Icon(painterResource(R.drawable.ms_check), null) },
                                    onClick = { sortOpen = false; scope.launch { graph.settings.setCloneSort(k) } },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sort_reverse)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_swap_vert), null) },
                                trailingIcon = { if (sortDesc) Icon(painterResource(R.drawable.ms_check), null) },
                                onClick = { graph.v150.setCloneSortDesc(!sortDesc) },
                            )
                            androidx.compose.material3.HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.rec_find)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                                onClick = { sortOpen = false; scope.launch {
                                    val r = graph.recovery.discover("menu")
                                    android.widget.Toast.makeText(context, context.resources.getQuantityString(R.plurals.rec_found_all, r.found, r.found), android.widget.Toast.LENGTH_SHORT).show()
                                } },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.am_menu)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_select_all), null) },
                                onClick = { sortOpen = false; ui.applyMany(emptyList()) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.mkd_menu)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_restore_page), null) },
                                onClick = { sortOpen = false; ui.createFromData() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.apk_save_all)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_download), null) },
                                onClick = { sortOpen = false; saveAllLauncher.launch(null) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.clones_export_csv)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_upload_file), null) },
                                onClick = { sortOpen = false; scope.launch {
                                    val f = withContext(Dispatchers.IO) { runCatching { com.milad.micloner.core.ApkExport.clonesCsv(context, records, groups) }.getOrNull() }
                                    if (f != null) runCatching { context.startActivity(android.content.Intent.createChooser(com.milad.micloner.core.ApkExport.shareIntent(context, f, "text/csv"), context.getString(R.string.clones_export_csv))) }
                                } },
                            )
                            androidx.compose.material3.HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cl_folders)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_folder_open), null) },
                                trailingIcon = { if (foldersOn) Icon(painterResource(R.drawable.ms_check), null) },
                                onClick = { folderStore.setEnabled(!foldersOn) },
                            )
                            if (foldersOn) DropdownMenuItem(
                                text = { Text(stringResource(R.string.fo_new)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_create_new_folder), null) },
                                onClick = { sortOpen = false; launcher.newFolder = emptyList<String>() to POOL_ALL },
                            )
                            // v1.7.6 #3: "New group" lives here now (it left the filter-chip row)
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.group_new)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_category), null) },
                                onClick = { sortOpen = false; newGroup = true },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cl_hidden_n, hiddenRows.size)) },
                                leadingIcon = { Icon(painterResource(if (showHidden) R.drawable.ms_visibility_off else R.drawable.ms_visibility), null) },
                                trailingIcon = { if (showHidden) Icon(painterResource(R.drawable.ms_check), null) },
                                onClick = { sortOpen = false; showHidden = !showHidden },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.activity_title)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_info), null) },
                                onClick = { sortOpen = false; showActivity = true },
                            )
                        }
                    }
                }
            }
            item(key = "groups", span = full) {
                GroupChips(
                    groups = groups,
                    selected = filter,
                    counts = remember(rows, groups) { rows.groupingBy { it.record.groupId?.takeIf { g -> g in groupIds } ?: FILTER_NONE }.eachCount() },
                    total = rows.size,
                    onSelect = { filter = it },
                    onManage = { manage = true },
                    onLongPress = { gid -> groups.firstOrNull { it.id == gid }?.let { groupOptionsFor = it } },
                )
            }
        }
        if (allTags.isNotEmpty() && records.isNotEmpty()) {
            item(key = "tags", span = full) {
                TagFilterRow(
                    all = allTags, selected = tagFilter,
                    onToggle = { t -> tagFilter = if (tagFilter.any { it.equals(t, true) }) tagFilter.filterNot { it.equals(t, true) } else tagFilter + t },
                    onClear = { tagFilter = emptyList() },
                )
            }
        }
        fun androidx.compose.foundation.lazy.grid.LazyGridScope.tiles(list: List<CloneRow>, prefix: String) {
            launcherTiles(buildEntries(list.map(::cellOf), fs), prefix, launcher,
                selection = selection,
                onToggle = { pkgs -> selection = if (pkgs.all { it in selection }) selection - pkgs.toSet() else selection + pkgs },
                selectMode = selectMode,
                onLongSelect = { pkg -> selectMode = true; selection = selection + pkg },
            )
        }
        sections.forEach { (group, list) ->
            // a picked group shows its header even when empty, so clones can be added from right there
            if (groups.isNotEmpty() && (list.isNotEmpty() || (group != null && filter == group.id))) {
                item(key = "sec_${group?.id ?: FILTER_NONE}_$filter", span = full) {
                    // v1.7.6 #5: "All" stays clean (dot, name, count); a picked group gets its own card with the controls
                    if (group != null && filter == group.id) GroupCard(group, list.size, Modifier.animateItem(),
                        onAdd = { groupMembersFor = group },
                        onEdit = { editGroup = group },
                        onMore = { groupOptionsFor = group })
                    else SectionHeader(group, list.size, Modifier.animateItem())
                }
            }
            if (group != null && filter == group.id && list.isEmpty()) {
                item(key = "sec_empty_${group.id}", span = full) {
                    Text(stringResource(R.string.gr_empty), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp).animateItem())
                }
            }
            tiles(list, "g_${group?.id ?: FILTER_NONE}_")
        }
        // v1.7.1 #4: hidden clones (shown on request, dimmed); "Unhide" is in their actions sheet
        if (showHidden && hiddenRows.isNotEmpty()) {
            item(key = "hidden_header", span = full) {
                Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 6.dp).animateItem(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ms_visibility_off), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cl_hidden_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton({ showHidden = false }) { Text(stringResource(R.string.ca_hide_hidden)) }
                }
            }
            tiles(hiddenRows, "hidden_")
        } else if (hiddenRows.isNotEmpty() && records.isNotEmpty()) {
            item(key = "hidden_entry", span = full) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).animateItem(), horizontalArrangement = Arrangement.Center) {
                    TextButton({ showHidden = true }) {
                        Icon(painterResource(R.drawable.ms_visibility_off), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cl_hidden_n, hiddenRows.size))
                    }
                }
            }
        }
    }

    // ---- v1.7.5 #4: selection top bar (count, Select all, Cancel) and bottom action bar -------------------------------
    val visibleCells = remember(sections) { sections.flatMap { it.second }.map { it.record.clonePackage } }
    val selectedRecords = remember(selection, rows0) { rows0.filter { it.record.clonePackage in selection }.map { it.record } }
    AnimatedVisibility(
        visible = selectMode && launcher.openFolder == null,
        modifier = Modifier.align(Alignment.TopCenter),
        enter = androidx.compose.animation.slideInVertically(spring(dampingRatio = 0.8f, stiffness = 500f)) { -it } + fadeIn(spring(stiffness = 800f)),
        exit = androidx.compose.animation.slideOutVertically(spring(stiffness = 700f)) { -it } + fadeOut(spring(stiffness = 1200f)),
    ) {
        SelectionTopBar(
            count = selection.size,
            allSelected = com.milad.micloner.engine.ScopedSelection.allSelected(selection, visibleCells),
            canSelectAll = visibleCells.isNotEmpty(),
            onCancel = { exitSelection() },
            onToggleAll = { selection = com.milad.micloner.engine.ScopedSelection.toggleAll(selection, visibleCells) },
        )
    }
    AnimatedVisibility(
        visible = selectMode && launcher.openFolder == null,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = androidx.compose.animation.slideInVertically(spring(dampingRatio = 0.75f, stiffness = 500f)) { it } + fadeIn(),
        exit = androidx.compose.animation.slideOutVertically(spring(stiffness = 700f)) { it } + fadeOut(),
    ) {
        SelectionActionBar(
            hasSelection = selection.isNotEmpty(),
            canMove = fs.enabled,
            canUnfolder = selectedRecords.any { r -> fs.enabled && fs.folderOf(r) != null },
            onMove = { launcher.moveManyFor = selection.toList() },
            onGroup = { assignManyFor = selection.toList() },
            onUnfolder = {
                val leaving = selectedRecords.filter { fs.folderOf(it) != null }
                val names = leaving.mapNotNull { fs.folderOf(it) }.distinct()
                launcher.confirmRemove = RemoveAsk(if (names.size == 1) folderName(names.first(), allCells, fs) else "", leaving.map { it.label }, after = { exitSelection() }) {
                    folderStore.moveMany(leaving.map { it.clonePackage }, null)
                }
            },
            onDelete = { deleteManyFor = selectedRecords },
        )
    }

    // ---- v1.7.4: the opened folder page, folder options and the clone's actions (shared with Apps → Cloned) ---------
    CloneLauncherLayers(
        st = launcher,
        pool = { prefix ->
            when {
                prefix == "hidden_" -> hiddenRows.map(::cellOf)
                else -> sections.firstOrNull { (g, _) -> "g_${g?.id ?: FILTER_NONE}_" == prefix }?.second.orEmpty().map(::cellOf)
            }
        },
        cells = allCells,
        onChanged = { refreshTick++ },
    )
    }
    if (showActivity) ActivitySheet { showActivity = false }
    if (newGroup || editGroup != null) {
        GroupDialog(
            initial = editGroup,
            onDismiss = { newGroup = false; editGroup = null },
            onSave = { name, color ->
                val g = editGroup
                scope.launch { if (g == null) graph.groups.add(name, color) else graph.groups.update(g.copy(name = name, color = color)) }
                newGroup = false; editGroup = null
            },
        )
    }
    if (manage) {
        ManageGroupsSheet(
            groups = groups,
            onDismiss = { manage = false },
            onEdit = { editGroup = it },
            onMembers = { groupMembersFor = it },
            counts = remember(rows0) { rows0.groupingBy { it.record.groupId ?: "" }.eachCount() },
            onMove = { g, d -> scope.launch { graph.groups.move(g.id, d) } },
            onDelete = { g ->
                scope.launch { graph.groups.remove(g.id); graph.clones.clearGroup(g.id) }
                if (filter == g.id) filter = FILTER_ALL
            },
            onNew = { newGroup = true },
        )
    }
    // v1.7.4 #5: one group's options (long-press a chip or ⋮ on its section) and its members
    groupOptionsFor?.let { g0 ->
        val g = groups.firstOrNull { it.id == g0.id } ?: g0
        val i = groups.indexOfFirst { it.id == g.id }
        GroupOptionsSheet(
            group = g, count = rows0.count { it.record.groupId == g.id },
            canMoveUp = i > 0, canMoveDown = i in 0 until groups.lastIndex,
            onDismiss = { groupOptionsFor = null },
            onMembers = { groupMembersFor = g },
            onEdit = { editGroup = g },
            onMove = { d -> scope.launch { graph.groups.move(g.id, d) } },
            onDelete = {
                scope.launch { graph.groups.remove(g.id); graph.clones.clearGroup(g.id) }
                if (filter == g.id) filter = FILTER_ALL
            },
        )
    }
    groupMembersFor?.let { g ->
        val pool = remember(allCells) { allCells.filter { !it.record.isDeleted } }
        MembersPickerSheet(
            title = stringResource(R.string.gr_members_title, g.name),
            hint = stringResource(R.string.gr_members_hint),
            cells = pool,
            initial = remember(g.id) { pool.filter { it.record.groupId == g.id }.mapTo(HashSet()) { it.record.clonePackage } },
            note = { cell -> groups.firstOrNull { it.id == cell.record.groupId && it.id != g.id }?.name },
            onDismiss = { groupMembersFor = null },
        ) { add, remove ->
            groupMembersFor = null
            scope.launch {
                if (add.isNotEmpty()) graph.clones.setGroup(add, g.id)
                if (remove.isNotEmpty()) graph.clones.setGroup(remove, null)
            }
        }
    }
    // v1.7.5 #4: Add the selected clones to a group (existing or new), and Delete with a confirmation
    assignManyFor?.let { pkgs ->
        AssignGroupDialog(
            groups = groups,
            current = rows0.filter { it.record.clonePackage in pkgs }.map { it.record.groupId?.takeIf { g -> g in groupIds } }.distinct().singleOrNull(),
            onDismiss = { assignManyFor = null },
            onPick = { gid -> assignManyFor = null; scope.launch { graph.clones.setGroup(pkgs, gid) }; exitSelection() },
            onNew = { assignManyFor = null; newGroupForMany = pkgs },
        )
    }
    newGroupForMany?.let { pkgs ->
        GroupDialog(initial = null, onDismiss = { newGroupForMany = null }) { name, color ->
            newGroupForMany = null
            scope.launch { val g = graph.groups.add(name, color); graph.clones.setGroup(pkgs, g.id) }
            exitSelection()
        }
    }
    deleteManyFor?.let { rs ->
        DeleteClonesDialog(rs, onDismiss = { deleteManyFor = null }) { deleteManyFor = null; exitSelection(); ui.delete(rs) }
    }
}

@Composable
private fun GroupChips(
    groups: List<CloneGroup>,
    selected: String,
    counts: Map<String, Int>,
    total: Int,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    onLongPress: (String) -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupChip(stringResource(R.string.group_all), null, total, selected == FILTER_ALL) { onSelect(FILTER_ALL) }
        groups.forEach { g -> GroupChip(g.name, Color(g.color), counts[g.id] ?: 0, selected == g.id, onLongPress = { onLongPress(g.id) }) { onSelect(g.id) } }
        if (groups.isNotEmpty() && (counts[FILTER_NONE] ?: 0) > 0) {
            GroupChip(stringResource(R.string.group_none), MaterialTheme.colorScheme.outline, counts[FILTER_NONE] ?: 0, selected == FILTER_NONE) { onSelect(FILTER_NONE) }
        }
        // v1.7.6 #3: "New group" moved to the ⋮ menu; the row keeps only the filters (+ manage, once groups exist)
        if (groups.isNotEmpty()) {
            com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_tune, stringResource(R.string.group_manage), onManage, size = 40.dp)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GroupChip(label: String, color: Color?, count: Int, selected: Boolean, onLongPress: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val bg by animateColorAsState(if (selected) c.primary else c.surfaceContainerHigh, spring(stiffness = 900f), label = "bg")
    val fg by animateColorAsState(if (selected) c.onPrimary else c.onSurface, spring(stiffness = 900f), label = "fg")
    Row(
        Modifier.clip(CircleShape).background(bg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongPress?.let { f -> { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); f() } },
            )
            .heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color != null) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color).border(1.dp, c.surface.copy(alpha = 0.6f), CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
        Spacer(Modifier.width(6.dp))
        Text(String.format(java.util.Locale.getDefault(), "%d", count), style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.75f))
    }
}

/** Section title of a group in the "All" view: colour dot, name and count only (v1.7.6 #5 — the controls live in [GroupCard]). */
@Composable
private fun SectionHeader(group: CloneGroup?, count: Int, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(group?.let { Color(it.color) } ?: c.outline))
        Spacer(Modifier.width(10.dp))
        Text(group?.name ?: stringResource(R.string.group_none), style = MaterialTheme.typography.titleSmall, color = c.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        Text(toLocalDigits(count), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
    }
}

/**
 * v1.7.6 #5: the top of one group's own view (its chip picked): a tidy card in the group's colour with its name and
 * count, and the group's controls — Add (members), Edit (name & colour) and … (order, delete and the rest).
 */
@Composable
private fun GroupCard(group: CloneGroup, count: Int, modifier: Modifier = Modifier, onAdd: () -> Unit, onEdit: () -> Unit, onMore: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val tint = Color(group.color)
    val dark = c.background.luminance() < 0.5f
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 6.dp, bottom = 10.dp).clip(shape)
            .background(tint.copy(alpha = if (dark) 0.22f else 0.13f).compositeOver(c.surfaceContainerLow))
            .border(1.dp, tint.copy(alpha = if (dark) 0.30f else 0.22f), shape)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(tint.copy(alpha = if (dark) 0.35f else 0.22f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(tint).border(2.dp, c.surface.copy(alpha = 0.7f), CircleShape))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(group.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.cl_folder_count, count, toLocalDigits(count)), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1)
            }
            com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_more_horiz, stringResource(R.string.gr_options), onMore, size = 44.dp)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAdd, shape = CircleShape, contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                Icon(painterResource(R.drawable.ms_group_add), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.gr_add_short), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(onClick = onEdit, shape = CircleShape, contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                Icon(painterResource(R.drawable.ms_edit), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.gr_edit_short), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun GroupDialog(initial: CloneGroup?, onDismiss: () -> Unit, onSave: (String, Int) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var color by remember { mutableStateOf(initial?.color ?: GROUP_COLORS.first().toArgb()) }
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_folder_open), null) },
        title = { Text(stringResource(if (initial == null) R.string.group_new else R.string.group_edit)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(32) }, singleLine = true,
                    label = { Text(stringResource(R.string.group_name)) }, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GROUP_COLORS.forEach { col ->
                        val sel = col.toArgb() == color
                        val ring by animateColorAsState(if (sel) c.onSurface else Color.Transparent, spring(stiffness = 900f), label = "r")
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).border(2.5.dp, ring, CircleShape).padding(4.dp)
                                .clip(CircleShape).background(col).clickable { color = col.toArgb() },
                            contentAlignment = Alignment.Center,
                        ) { if (sel) Icon(painterResource(R.drawable.ms_check), null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        },
        confirmButton = { Button(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), color) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun AssignGroupDialog(groups: List<CloneGroup>, current: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit, onNew: () -> Unit) {
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_move)) },
        text = {
            Column {
                (listOf<CloneGroup?>(null) + groups).forEach { g ->
                    val sel = g?.id == current
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .background(if (sel) c.secondaryContainer else Color.Transparent)
                            .clickable { onPick(g?.id) }.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(g?.let { Color(it.color) } ?: c.outline))
                        Spacer(Modifier.width(12.dp))
                        Text(g?.name ?: stringResource(R.string.group_none), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (sel) Icon(painterResource(R.drawable.ms_check), null, tint = c.primary)
                    }
                }
            }
        },
        confirmButton = { TextButton(onNew) { Text(stringResource(R.string.group_new)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageGroupsSheet(
    groups: List<CloneGroup>,
    onDismiss: () -> Unit,
    onEdit: (CloneGroup) -> Unit,
    onMove: (CloneGroup, Int) -> Unit,
    onDelete: (CloneGroup) -> Unit,
    onNew: () -> Unit,
    onMembers: (CloneGroup) -> Unit = {},
    counts: Map<String, Int> = emptyMap(),
) {
    var confirmDelete by remember { mutableStateOf<CloneGroup?>(null) }
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.group_manage), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onNew) {
                    Icon(painterResource(R.drawable.ms_add), null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.group_new))
                }
            }
            Spacer(Modifier.height(8.dp))
            groups.forEachIndexed { i, g ->
                val top = if (i == 0) 24.dp else 6.dp
                val bottom = if (i == groups.lastIndex) 24.dp else 6.dp
                Surface(
                    color = c.surfaceContainer,
                    shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                ) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(g.color)))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pluralStringResource(R.plurals.cl_folder_count, counts[g.id] ?: 0, toLocalDigits(counts[g.id] ?: 0)),
                                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1)
                        }
                        IconButton(onClick = { onMembers(g) }) { Icon(painterResource(R.drawable.ms_group_add), stringResource(R.string.gr_members)) }
                        IconButton(onClick = { onEdit(g) }) { Icon(painterResource(R.drawable.ms_edit), stringResource(R.string.group_edit)) }
                        Box {
                            var more by remember { mutableStateOf(false) }
                            IconButton(onClick = { more = true }) { Icon(painterResource(R.drawable.ms_more_vert), stringResource(R.string.gr_options)) }
                            DropdownMenu(expanded = more, onDismissRequest = { more = false }, shape = MaterialTheme.shapes.medium) {
                                if (i > 0) DropdownMenuItem(text = { Text(stringResource(R.string.gr_move_earlier)) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ms_arrow_up), null) }, onClick = { more = false; onMove(g, -1) })
                                if (i < groups.lastIndex) DropdownMenuItem(text = { Text(stringResource(R.string.gr_move_later)) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ms_arrow_down), null) }, onClick = { more = false; onMove(g, 1) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.gr_delete), color = c.error) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ms_delete), null, tint = c.error) }, onClick = { more = false; confirmDelete = g })
                            }
                        }
                    }
                }
            }
        }
    }
    confirmDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(painterResource(R.drawable.ms_delete), null) },
            title = { Text(stringResource(R.string.gr_delete_title, g.name)) },
            text = { Text(stringResource(R.string.gr_delete_body)) },
            confirmButton = { Button(shape = CircleShape, onClick = { confirmDelete = null; onDelete(g) },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) { Text(stringResource(R.string.gr_delete)) } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Empty state: the brand mark (two mirrored tiles) drawn large and soft. */
@Composable
private fun EmptyState(onPickApp: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(width = 180.dp, height = 140.dp)) {
            val w = size.width; val h = size.height
            val tileW = w * 0.5f; val r = tileW * 0.3f
            drawRoundRect(c.primary.copy(alpha = 0.25f), topLeft = Offset(w * 0.12f, h * 0.1f), size = Size(tileW, h * 0.8f), cornerRadius = CornerRadius(r))
            drawRoundRect(c.tertiary.copy(alpha = 0.55f), topLeft = Offset(w * 0.38f, h * 0.1f), size = Size(tileW, h * 0.8f), cornerRadius = CornerRadius(r))
        }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.clones_empty_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.clones_empty_body), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onPickApp, shape = CircleShape) {
            Icon(painterResource(R.drawable.ms_apps), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.clones_empty_button))
        }
        Spacer(Modifier.height(10.dp))
        // v1.3.2: clones made earlier (before clear data / a reinstall) come back with one tap
        FindClonesButton(tonal = false)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.rec_find_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
    }
}
