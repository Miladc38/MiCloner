package com.milad.micloner.ui.clones

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.data.CloneGroup
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.core.LockShortcuts
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.editor.toLocalDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v1.7.4: one launcher for clones, shared by the Clones tab and Apps → Cloned so both look and behave the same:
 * the tile grid with folders, the full-screen folder page with Edit folder, the folder long-press options, the
 * members picker, and the clone's actions sheet with every sheet and dialog it opens.
 */
@Stable
internal class CloneLauncherState {
    /** Opened folder: its id and the list it was opened from (a group section, Hidden, Apps → Cloned …). */
    var openFolder by mutableStateOf<Pair<String, String>?>(null)
    var editing by mutableStateOf(false)
    var actionsFor by mutableStateOf<CloneCell?>(null)
    var optionsFor by mutableStateOf<Pair<GridEntry.Folder, String>?>(null)
    var renameFor by mutableStateOf<GridEntry.Folder?>(null)
    var colorFor by mutableStateOf<GridEntry.Folder?>(null)
    var membersFor by mutableStateOf<Pair<GridEntry.Folder, String>?>(null)
    var moveFolderFor by mutableStateOf<CloneCell?>(null)
    var newFolder by mutableStateOf<Pair<List<String>, String>?>(null)
    /** v1.7.5 #1: a removal from a folder waiting for the user's yes. */
    var confirmRemove by mutableStateOf<RemoveAsk?>(null)
    /** v1.7.5 #4: "Move to folder" for the selected clones. */
    var moveManyFor by mutableStateOf<List<String>?>(null)
    /** Called after a bulk change from the selection bar went through (the Clones tab leaves selection mode). */
    var afterBulk: () -> Unit = {}

    // ---- v1.7.6 #2: the folder page's own selection (never shared with the Clones tab / Apps → Cloned) -----------
    var folderSelectMode by mutableStateOf(false)
    var folderSelection by mutableStateOf(emptySet<String>())
    /** "Add to group" for clones selected on the folder page. */
    var groupManyFor by mutableStateOf<List<String>?>(null)
    var newGroupMany by mutableStateOf<List<String>?>(null)
    /** "Delete" for clones selected on the folder page, waiting for the user's yes. */
    var deleteManyFor by mutableStateOf<List<CloneRecord>?>(null)
    /** True while a folder page is open and selecting (the host hides its bottom nav for the action bar). */
    val folderSelecting: Boolean get() = folderSelectMode && openFolder != null

    fun startFolderSelection(first: String? = null) {
        editing = false; folderSelectMode = true
        if (first != null) folderSelection = folderSelection + first
    }
    fun exitFolderSelection() { folderSelectMode = false; folderSelection = emptySet() }

    /** After a bulk change: leaves the selection it came from (the folder page's, or the host screen's). */
    fun finishBulk() { if (folderSelectMode) exitFolderSelection() else afterBulk() }

    fun open(f: GridEntry.Folder, prefix: String, edit: Boolean = false) { exitFolderSelection(); editing = edit; openFolder = f.id to prefix }
    fun close() { exitFolderSelection(); openFolder = null; editing = false }
}

/** v1.7.5 #1: what a "Remove from folder" confirmation is about; [run] happens only after Remove is pressed. */
internal class RemoveAsk(val folder: String, val clones: List<String>, val ungroup: Boolean = false, val after: () -> Unit = {}, val run: () -> Unit)

@Composable
internal fun rememberCloneLauncherState() = remember { CloneLauncherState() }

/** Pool key for "every clone" (used by New folder from the menu). */
internal const val POOL_ALL = "*"

/** Tiles of one list (a group section, Hidden, Apps → Cloned) as plain clones and folders. */
internal fun LazyGridScope.launcherTiles(
    entries: List<GridEntry>,
    prefix: String,
    st: CloneLauncherState,
    selection: Set<String>? = null,
    onToggle: ((List<String>) -> Unit)? = null,
    /** v1.7.5 #4: selection mode is on (also with nothing ticked yet, after "Select"). */
    selectMode: Boolean = selection != null && selection.isNotEmpty(),
    /** v1.7.5 #4: long-press on a clone starts selecting with it (gallery style); null keeps the actions sheet. */
    onLongSelect: ((String) -> Unit)? = null,
) {
    val placement = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.8f, stiffness = 380f)
    val selecting = selectMode && selection != null && onToggle != null
    items(entries.size, key = { prefix + entries[it].key }, contentType = { if (entries[it] is GridEntry.Folder) "folder" else "clone" }) { i ->
        val mod = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = placement)
        when (val e = entries[i]) {
            is GridEntry.Single -> CloneTile(
                e.cell,
                onTap = { if (selecting) onToggle!!(listOf(e.cell.record.clonePackage)) else st.actionsFor = e.cell },
                onLongPress = {
                    when {
                        selecting -> onToggle!!(listOf(e.cell.record.clonePackage))
                        onLongSelect != null -> onLongSelect(e.cell.record.clonePackage)
                        else -> st.actionsFor = e.cell
                    }
                },
                modifier = mod,
                selected = if (selecting) e.cell.record.clonePackage in selection!! else null,
            )
            is GridEntry.Folder -> FolderTile(
                e,
                onTap = { if (selecting) onToggle!!(e.cells.map { it.record.clonePackage }) else st.open(e, prefix) },
                onLongPress = { if (selecting) onToggle!!(e.cells.map { it.record.clonePackage }) else st.optionsFor = e to prefix },
                modifier = mod,
                selected = if (selecting) e.cells.all { it.record.clonePackage in selection!! } else null,
                partial = selecting && e.cells.any { it.record.clonePackage in selection!! } && !e.cells.all { it.record.clonePackage in selection!! },
            )
        }
    }
}

/**
 * Everything drawn over a launcher grid: the opened folder page (spring in/out), folder options, rename, colour,
 * members, Move to folder, New folder and the clone's actions. Call it inside the screen's full-size Box.
 *
 * [pool] gives the clones of one list by its prefix (what the opened folder shows); [cells] is every clone the
 * screen knows (fresh state for the actions sheet). [onSelect] adds "Select" to the actions sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CloneLauncherLayers(
    st: CloneLauncherState,
    pool: (String) -> List<CloneCell>,
    cells: List<CloneCell>,
    onChanged: () -> Unit = {},
    onSelect: ((CloneCell) -> Unit)? = null,
) {
    val context = LocalContext.current
    val ui = LocalCloneUi.current
    val scope = rememberCoroutineScope()
    val store = remember { FolderStore.get(context) }
    val fs by store.state.collectAsState()

    // ---- opened folder ------------------------------------------------------------------------------------------
    val folderNow: GridEntry.Folder? = st.openFolder?.let { (id, prefix) -> resolveFolder(id, pool(prefix), fs) }
    if (st.openFolder != null && folderNow == null) androidx.compose.runtime.LaunchedEffect(st.openFolder) { st.close() }
    // v1.7.6 #2: a clone that leaves the folder (moved, uninstalled …) leaves the folder page's selection too
    val folderPkgs = folderNow?.cells?.map { it.record.clonePackage }.orEmpty()
    androidx.compose.runtime.LaunchedEffect(folderPkgs) {
        st.folderSelection = com.milad.micloner.engine.ScopedSelection.prune(st.folderSelection, folderPkgs)
    }
    var lastFolder by remember { mutableStateOf<GridEntry.Folder?>(null) }
    if (folderNow != null) lastFolder = folderNow
    AnimatedVisibility(
        visible = folderNow != null,
        enter = androidx.compose.animation.slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 420f)) { it / 3 } +
            androidx.compose.animation.scaleIn(spring(dampingRatio = 0.8f, stiffness = 420f), initialScale = 0.94f) + fadeIn(spring(stiffness = 600f)),
        exit = androidx.compose.animation.slideOutHorizontally(spring(stiffness = 600f)) { it / 3 } +
            androidx.compose.animation.scaleOut(spring(stiffness = 600f), targetScale = 0.94f) + fadeOut(spring(stiffness = 900f)),
    ) {
        lastFolder?.let { f ->
            val prefix = st.openFolder?.second ?: ""
            val selecting = st.folderSelectMode
            val pkgs = f.cells.map { it.record.clonePackage }
            Box(Modifier.fillMaxSize()) {
            FolderPage(f, st.editing, { on -> if (on) st.exitFolderSelection(); st.editing = on }, FolderPageActions(
                back = { st.close() },
                tap = { st.actionsFor = it },
                // v1.7.6 #2: long-press starts the folder page's own selection (gallery style, like the Clones tab)
                longPress = { st.startFolderSelection(it.record.clonePackage) },
                newClone = { f.sourcePackage?.let(ui.newClone) },
                options = { st.optionsFor = f to prefix },
                rename = { st.renameFor = f },
                color = { st.colorFor = f },
                pin = { store.setPinned(f.id, it) },
                add = { st.membersFor = f to prefix },
                remove = { cell ->
                    st.confirmRemove = RemoveAsk(f.label, listOf(cell.record.label)) {
                        store.setMembers(f.id, emptyList(), listOf(cell.record.clonePackage))
                        com.milad.micloner.core.DiagnosticsLog.event(context, "folder", "${cell.record.clonePackage} removed from ${f.id}")
                    }
                },
                ungroup = {
                    st.confirmRemove = RemoveAsk(f.label, f.cells.map { it.record.label }, ungroup = true) {
                        store.ungroup(f.id, f.cells.map { it.record.clonePackage })
                        st.close()
                        android.widget.Toast.makeText(context, context.getString(R.string.fo_ungrouped, f.label), android.widget.Toast.LENGTH_SHORT).show()
                    }
                },
                select = { st.startFolderSelection() },
            ), selection = FolderSelection(
                active = selecting,
                selected = st.folderSelection,
                toggle = { pkg -> st.folderSelection = com.milad.micloner.engine.ScopedSelection.toggle(st.folderSelection, listOf(pkg)) },
                exit = { st.exitFolderSelection() },
            ))
            // the folder page's selection bars: count / Select all / Cancel on top, the actions at the bottom
            AnimatedVisibility(
                visible = selecting, modifier = Modifier.align(Alignment.TopCenter),
                enter = androidx.compose.animation.slideInVertically(spring(dampingRatio = 0.8f, stiffness = 500f)) { -it } + fadeIn(spring(stiffness = 800f)),
                exit = androidx.compose.animation.slideOutVertically(spring(stiffness = 700f)) { -it } + fadeOut(spring(stiffness = 1200f)),
            ) {
                SelectionTopBar(
                    count = st.folderSelection.size,
                    allSelected = com.milad.micloner.engine.ScopedSelection.allSelected(st.folderSelection, pkgs),
                    canSelectAll = pkgs.isNotEmpty(),
                    onCancel = { st.exitFolderSelection() },
                    onToggleAll = { st.folderSelection = com.milad.micloner.engine.ScopedSelection.toggleAll(st.folderSelection, pkgs) },
                    title = f.label,
                )
            }
            AnimatedVisibility(
                visible = selecting, modifier = Modifier.align(Alignment.BottomCenter),
                enter = androidx.compose.animation.slideInVertically(spring(dampingRatio = 0.75f, stiffness = 500f)) { it } + fadeIn(),
                exit = androidx.compose.animation.slideOutVertically(spring(stiffness = 700f)) { it } + fadeOut(),
            ) {
                val chosen = f.cells.filter { it.record.clonePackage in st.folderSelection }
                SelectionActionBar(
                    hasSelection = chosen.isNotEmpty(),
                    canMove = fs.enabled,
                    canUnfolder = true,
                    onMove = { st.moveManyFor = chosen.map { it.record.clonePackage } },
                    onGroup = { st.groupManyFor = chosen.map { it.record.clonePackage } },
                    onUnfolder = {
                        st.confirmRemove = RemoveAsk(f.label, chosen.map { it.record.label }, after = { st.exitFolderSelection() }) {
                            store.setMembers(f.id, emptyList(), chosen.map { it.record.clonePackage })
                            com.milad.micloner.core.DiagnosticsLog.event(context, "folder", "${chosen.size} removed from ${f.id}")
                        }
                    },
                    onDelete = { st.deleteManyFor = chosen.map { it.record } },
                )
            }
            }
        }
    }

    // ---- folder long-press options ------------------------------------------------------------------------------
    st.optionsFor?.let { (f0, prefix) ->
        val f = resolveFolder(f0.id, pool(prefix), fs) ?: f0
        FolderOptionsSheet(
            folder = f,
            onDismiss = { st.optionsFor = null },
            onOpen = { st.open(f, prefix) },
            onEdit = { st.open(f, prefix, edit = true) },
            onRename = { st.renameFor = f },
            onColor = { st.colorFor = f },
            onPin = { store.setPinned(f.id, !f.pinned) },
            onSort = { store.setSort(f.id, it) },
            onMembers = { st.membersFor = f to prefix },
            onNewClone = f.sourcePackage?.takeIf { s -> f.cells.any { it.sourceInstalled } }?.let { s -> { ui.newClone(s) } },
            onUngroup = {
                st.confirmRemove = RemoveAsk(f.label, f.cells.map { it.record.label }, ungroup = true) {
                    store.ungroup(f.id, f.cells.map { it.record.clonePackage })
                    if (st.openFolder?.first == f.id) st.close()
                    android.widget.Toast.makeText(context, context.getString(R.string.fo_ungrouped, f.label), android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    st.renameFor?.let { f ->
        FolderRenameDialog(f, onDismiss = { st.renameFor = null }) { name -> store.rename(f.id, name); st.renameFor = null }
    }
    st.colorFor?.let { f ->
        FolderColorDialog(f, onDismiss = { st.colorFor = null }) { col -> store.setColor(f.id, col); st.colorFor = null }
    }
    st.membersFor?.let { (f, prefix) ->
        val list = if (prefix == POOL_ALL) cells.filter { !it.hidden } else pool(prefix)
        MembersPickerSheet(
            title = stringResource(R.string.fo_members_title, f.label),
            hint = stringResource(R.string.fo_members_hint),
            cells = list,
            initial = remember(f.id) { list.filter { fs.folderOf(it.record) == f.id }.mapTo(HashSet()) { it.record.clonePackage } },
            note = { cell -> fs.folderOf(cell.record)?.takeIf { it != f.id }?.let { other -> folderName(other, cells, fs) } },
            onDismiss = { st.membersFor = null },
        ) { add, remove ->
            st.membersFor = null
            if (remove.isEmpty()) store.setMembers(f.id, add, remove)
            else st.confirmRemove = RemoveAsk(f.label, list.filter { it.record.clonePackage in remove }.map { it.record.label }) {
                // added clones join right away only together with the confirmed removal (one Save = one change)
                store.setMembers(f.id, add, remove)
            }
        }
    }
    st.moveManyFor?.let { pkgs ->
        val moving = cells.filter { it.record.clonePackage in pkgs }
        MoveToFolderDialog(moving, cells, fs,
            onDismiss = { st.moveManyFor = null },
            onPick = { id ->
                st.moveManyFor = null
                val leaving = moving.filter { folderLabelOf(it, cells, fs) != null }
                if (id == null && leaving.isNotEmpty()) {
                    val names = leaving.mapNotNull { fs.folderOf(it.record) }.distinct()
                    st.confirmRemove = RemoveAsk(if (names.size == 1) folderName(names.first(), cells, fs) else "", leaving.map { it.record.label }, after = { st.finishBulk() }) {
                        store.moveMany(leaving.map { it.record.clonePackage }, null)
                    }
                } else { store.moveMany(pkgs, id); st.finishBulk() }
            },
            onNew = { st.moveManyFor = null; st.newFolder = pkgs to POOL_ALL },
        )
    }
    st.moveFolderFor?.let { cell ->
        MoveToFolderDialog(listOf(cell), cells, fs,
            onDismiss = { st.moveFolderFor = null },
            onPick = { id ->
                st.moveFolderFor = null
                val from = fs.folderOf(cell.record)
                if (id == null && from != null && folderLabelOf(cell, cells, fs) != null) {
                    st.confirmRemove = RemoveAsk(folderName(from, cells, fs), listOf(cell.record.label)) { store.moveTo(cell.record.clonePackage, null) }
                } else store.moveTo(cell.record.clonePackage, id)
            },
            onNew = { st.moveFolderFor = null; st.newFolder = listOf(cell.record.clonePackage) to POOL_ALL },
        )
    }
    st.newFolder?.let { (members, prefix) ->
        NewFolderDialog(onDismiss = { st.newFolder = null }) { name, color ->
            st.newFolder = null
            val id = store.create(name, color, members)
            if (members.isNotEmpty()) st.finishBulk()
            if (members.isEmpty()) st.membersFor = GridEntry.Folder(id, null, name, emptyList(), color) to prefix
        }
    }

    st.confirmRemove?.let { ask -> RemoveFromFolderDialog(ask, onDismiss = { st.confirmRemove = null }) }

    // ---- v1.7.6 #2: Add to group / Delete for the clones selected on the folder page -----------------------------
    val graph = LocalGraph.current
    val groups by graph.groups.groups.collectAsState(emptyList())
    st.groupManyFor?.let { pkgs ->
        val ids = groups.mapTo(HashSet()) { it.id }
        AssignGroupDialog(
            groups = groups,
            current = cells.filter { it.record.clonePackage in pkgs }.map { it.record.groupId?.takeIf { g -> g in ids } }.distinct().singleOrNull(),
            onDismiss = { st.groupManyFor = null },
            onPick = { gid -> st.groupManyFor = null; scope.launch { graph.clones.setGroup(pkgs, gid) }; st.finishBulk() },
            onNew = { st.groupManyFor = null; st.newGroupMany = pkgs },
        )
    }
    st.newGroupMany?.let { pkgs ->
        GroupDialog(initial = null, onDismiss = { st.newGroupMany = null }) { name, color ->
            st.newGroupMany = null
            scope.launch { val g = graph.groups.add(name, color); graph.clones.setGroup(pkgs, g.id) }
            st.finishBulk()
        }
    }
    st.deleteManyFor?.let { rs ->
        DeleteClonesDialog(rs, onDismiss = { st.deleteManyFor = null }) { st.deleteManyFor = null; st.finishBulk(); ui.delete(rs) }
    }

    // v1.7.6 #2: "Select" in a clone's actions on the folder page selects on that page (the root cause of the
    // 1.7.5 bug: it went into the host screen's selection, drawn under the full-screen folder page)
    val selectHere: ((CloneCell) -> Unit)? = if (st.openFolder != null) ({ cell -> st.startFolderSelection(cell.record.clonePackage) }) else onSelect
    CloneActionsLayer(st, cells, onChanged, selectHere,
        removeFromFolder = { cell ->
            val from = fs.folderOf(cell.record)
            if (from != null) st.confirmRemove = RemoveAsk(folderName(from, cells, fs), listOf(cell.record.label)) { store.moveTo(cell.record.clonePackage, null) }
        },
    ) { cell -> folderLabelOf(cell, cells, fs) }
}

/** v1.7.5 #1: "Take … out of the folder?" — nothing changes until Remove is pressed. */
@Composable
internal fun RemoveFromFolderDialog(ask: RemoveAsk, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_folder_off), null) },
        title = {
            Text(
                when {
                    ask.ungroup -> stringResource(R.string.fo_confirm_ungroup_title, ask.folder)
                    ask.folder.isEmpty() -> pluralStringResource(R.plurals.fo_confirm_remove_mixed, ask.clones.size, toLocalDigits(ask.clones.size))
                    ask.clones.size == 1 -> stringResource(R.string.fo_confirm_remove_one, ask.clones.first(), ask.folder)
                    else -> pluralStringResource(R.plurals.fo_confirm_remove_many, ask.clones.size, toLocalDigits(ask.clones.size), ask.folder)
                },
            )
        },
        text = { Text(stringResource(if (ask.ungroup) R.string.fo_confirm_ungroup_body else R.string.fo_confirm_remove_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) },
        confirmButton = {
            Button(onClick = { onDismiss(); ask.run(); ask.after() }, shape = CircleShape) {
                Text(stringResource(if (ask.ungroup) R.string.fo_confirm_ungroup else R.string.fo_confirm_remove))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Name of a folder as the grid shows it. */
internal fun folderName(id: String, cells: List<CloneCell>, fs: FolderState): String {
    fs.metaOf(id).name?.let { return it }
    val src = FolderStore.sourceOf(id)
    return cells.firstOrNull { it.record.sourcePackage == src }?.record?.sourceLabel ?: src ?: id
}

/** The folder a clone shows in (null when it is a plain tile, also when its app folder has only this clone). */
private fun folderLabelOf(cell: CloneCell, cells: List<CloneCell>, fs: FolderState): String? {
    if (!fs.enabled) return null
    val id = fs.folderOf(cell.record) ?: return null
    if (!fs.shows(id, cells.filter { !it.hidden && fs.folderOf(it.record) == id }.map { it.record })) return null
    return folderName(id, cells, fs)
}

/** v1.7.4: the clone's actions sheet and every sheet / dialog it opens (moved here from the Clones tab). */
@Composable
private fun CloneActionsLayer(
    st: CloneLauncherState,
    cells: List<CloneCell>,
    onChanged: () -> Unit,
    onSelect: ((CloneCell) -> Unit)?,
    removeFromFolder: (CloneCell) -> Unit,
    folderLabel: (CloneCell) -> String?,
) {
    val graph = LocalGraph.current
    val ui = LocalCloneUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val groups by graph.groups.groups.collectAsState(emptyList())
    val records by graph.clones.clones.collectAsState(emptyList())
    val allTags = remember(records) { com.milad.micloner.engine.CloneTags.all(records.filter { !it.isDeleted }.map { it.tags }) }
    val uiPrefs = remember { context.getSharedPreferences("clones_ui", android.content.Context.MODE_PRIVATE) }
    var keyMissingFor by remember { mutableStateOf<CloneRecord?>(null) }
    var saveApkFor by remember { mutableStateOf<CloneRecord?>(null) }
    var lockFor by remember { mutableStateOf<CloneRecord?>(null) }
    var rtFor by remember { mutableStateOf<CloneRecord?>(null) }
    var obbFor by remember { mutableStateOf<CloneRecord?>(null) }
    var insightsFor by remember { mutableStateOf<CloneRecord?>(null) }
    var toolsFor by remember { mutableStateOf<CloneRecord?>(null) }
    var tagsFor by remember { mutableStateOf<CloneRecord?>(null) }
    var removeFor by remember { mutableStateOf<CloneRecord?>(null) }
    var noteFor by remember { mutableStateOf<CloneRecord?>(null) }
    var changesFor by remember { mutableStateOf<CloneRecord?>(null) }
    var assignFor by remember { mutableStateOf<CloneRecord?>(null) }
    var newGroupFor by remember { mutableStateOf<CloneRecord?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val saveApkLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val r = saveApkFor; saveApkFor = null
        if (uri != null && r != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { com.milad.micloner.core.ApkExport.saveTo(context, r.clonePackage, r.label, uri) }.isSuccess }
            android.widget.Toast.makeText(context, if (ok) R.string.apk_saved else R.string.apk_export_failed, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    st.actionsFor?.let { cell0 ->
        val cell = cells.firstOrNull { it.record.clonePackage == cell0.record.clonePackage } ?: cell0
        val r = cell.record
        CloneActionsSheet(cell, CloneActions(
            open = { ui.open(r) },
            newClone = { ui.newClone(r.sourcePackage) },
            update = { ui.update(listOf(r)) },
            edit = { ui.edit(r) },
            lock = { lockFor = r },
            appData = { ui.openData(r) },
            note = { noteFor = r },
            tags = { tagsFor = r },
            group = { assignFor = r },
            pin = { pin -> scope.launch { graph.clones.update(r.clonePackage) { it.copy(pinnedVersion = pin) }; graph.updates.refresh(notify = false) } },
            hide = { scope.launch { graph.clones.update(r.clonePackage) { it.copy(hidden = true) } } },
            unhide = { scope.launch { graph.clones.update(r.clonePackage) { it.copy(hidden = false) } } },
            freeze = { on ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { com.milad.micloner.installer.ShizukuShell.setFrozen(r.clonePackage, on).code == 0 }.getOrDefault(false)
                    }
                    if (!ok) android.widget.Toast.makeText(context, R.string.freeze_failed, android.widget.Toast.LENGTH_LONG).show()
                    else { com.milad.micloner.core.DiagnosticsLog.event(context, "freeze", "${r.clonePackage} frozen=$on"); onChanged() }
                }
            },
            lockShortcut = {
                val icon = r.iconFile?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
                LockShortcuts.publish(context, r.clonePackage, r.label, icon, forcePin = true)
            },
            shareApk = {
                if (!exporting) { exporting = true
                    scope.launch {
                        val f = withContext(Dispatchers.IO) { runCatching { com.milad.micloner.core.ApkExport.export(context, r.clonePackage, r.label) }.getOrNull() }
                        exporting = false
                        if (f == null) android.widget.Toast.makeText(context, R.string.apk_export_failed, android.widget.Toast.LENGTH_LONG).show()
                        else runCatching { context.startActivity(android.content.Intent.createChooser(com.milad.micloner.core.ApkExport.shareIntent(context, f), context.getString(R.string.apk_share_title))) }
                    }
                }
            },
            saveApk = { saveApkFor = r; saveApkLauncher.launch(com.milad.micloner.core.ApkExport.fileName(context, r.clonePackage, r.label)) },
            report = { scope.launch {
                val f = withContext(Dispatchers.IO) { runCatching { com.milad.micloner.core.DiagnosticsLog.cloneReport(context, r) }.getOrNull() }
                if (f != null) runCatching { context.startActivity(android.content.Intent.createChooser(com.milad.micloner.core.ApkExport.shareIntent(context, f, "text/plain"), context.getString(R.string.clone_report))) }
            } },
            insights = { insightsFor = r },
            tools = { toolsFor = r },
            liveRuntime = { rtFor = r },
            changes = { changesFor = r },
            obb = { obbFor = r },
            linksHere = uiPrefs.getBoolean("links_" + r.clonePackage, false),
            links = { on ->
                if (com.milad.micloner.installer.Privileged.ready) scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            (if (on) com.milad.micloner.installer.ShizukuShell.openLinksIn(r.clonePackage, r.sourcePackage)
                             else com.milad.micloner.installer.ShizukuShell.restoreLinks(r.clonePackage, r.sourcePackage)).code == 0
                        }.getOrDefault(false)
                    }
                    if (ok) uiPrefs.edit().putBoolean("links_" + r.clonePackage, on).apply()
                    com.milad.micloner.core.DiagnosticsLog.event(context, "links", "${r.clonePackage} links here=$on ok=$ok")
                    android.widget.Toast.makeText(context, if (!ok) R.string.lh_failed else if (on) R.string.lh_done else R.string.lh_restored, android.widget.Toast.LENGTH_LONG).show()
                } else runCatching {
                    // no Shizuku / root: Android's own "Open by default" page of the clone
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                        android.net.Uri.parse("package:" + r.clonePackage)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    android.widget.Toast.makeText(context, R.string.lh_manual, android.widget.Toast.LENGTH_LONG).show()
                }
            },
            rollback = { ui.rollback(r) },
            keyMissing = { keyMissingFor = r },
            uninstall = { st.deleteManyFor = listOf(r) }, // v2.0.0: permanent → always confirm first
            remove = { removeFor = r },
            folder = { st.moveFolderFor = cell },
            removeFromFolder = if (folderLabel(cell) != null) ({ removeFromFolder(cell) }) else null,
            removeFromGroup = if (r.groupId != null && groups.any { it.id == r.groupId }) ({ scope.launch { graph.clones.setGroup(listOf(r.clonePackage), null) } }) else null,
            groupName = groups.firstOrNull { it.id == r.groupId }?.name,
            folderName = folderLabel(cell),
            select = onSelect?.let { f -> { f(cell) } },
        ), onDismiss = { st.actionsFor = null })
    }
    lockFor?.let { r -> CloneLockSheet(r) { lockFor = null } }
    rtFor?.let { r -> CloneRuntimeSheet(r) { rtFor = null } }
    obbFor?.let { r -> ObbSheet(r) { obbFor = null } }
    insightsFor?.let { r -> CloneInsightsSheet(r, 0) { insightsFor = null } }
    toolsFor?.let { r -> CloneToolsSheet(r) { toolsFor = null } }
    tagsFor?.let { r ->
        TagsDialog(r.label, r.tags, allTags, onDismiss = { tagsFor = null }) { t ->
            tagsFor = null
            scope.launch(Dispatchers.IO) { graph.clones.update(r.clonePackage) { it.copy(tags = t) } }
        }
    }

    keyMissingFor?.let { r -> KeyMissingSheet(r) { keyMissingFor = null } }
    removeFor?.let { r -> RemoveCloneDialog(r) { removeFor = null } }
    changesFor?.let { rec ->
        val text by produceState<String?>(null, rec) {
            value = withContext(Dispatchers.IO) { com.milad.micloner.core.DiagnosticsLog.cloneSummary(context, rec.clonePackage) }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { changesFor = null },
            icon = { Icon(painterResource(R.drawable.ms_info), null) },
            title = { Text(stringResource(R.string.what_changed)) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    Text(stringResource(R.string.what_changed_intro, rec.sourceLabel), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    val opts = com.milad.micloner.core.CloneOptions.fromJson(rec.optionsJson)
                    val lines = buildList {
                        add(stringResource(R.string.wc_package, rec.clonePackage))
                        add(stringResource(if (rec.keyId != null) R.string.wc_key_own else R.string.wc_key_shared))
                        if (rec.removedPermissions.isNotEmpty()) add(stringResource(R.string.wc_perms, rec.removedPermissions.size.toString()))
                        if (rec.identityJson != null) add(stringResource(R.string.wc_profile))
                        if (opts?.versionEdited == true) add(stringResource(R.string.wc_version))
                        if (rec.lock != null) add(stringResource(R.string.wc_lock))
                    }
                    lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(10.dp))
                    Surface(color = c.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                            Text(text ?: stringResource(R.string.wc_no_summary), style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                                modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ changesFor = null }) { Text(stringResource(R.string.compat_ok)) } },
        )
    }
    noteFor?.let { rec ->
        var text by remember(rec) { mutableStateOf(rec.note ?: "") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { noteFor = null },
            icon = { Icon(painterResource(R.drawable.ms_edit), null) },
            title = { Text(stringResource(R.string.clone_note)) },
            text = {
                Column {
                    Text(stringResource(R.string.clone_note_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(value = text, onValueChange = { text = it.take(500) }, minLines = 2, maxLines = 5,
                        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button(onClick = {
                val v = text.trim().ifEmpty { null }; noteFor = null
                scope.launch { graph.clones.update(rec.clonePackage) { it.copy(note = v) } }
            }, shape = CircleShape) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton({ noteFor = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    assignFor?.let { r ->
        AssignGroupDialog(
            groups = groups,
            current = r.groupId?.takeIf { g -> groups.any { it.id == g } },
            onDismiss = { assignFor = null },
            onPick = { gid -> scope.launch { graph.clones.setGroup(listOf(r.clonePackage), gid) }; assignFor = null },
            onNew = { assignFor = null; newGroupFor = r },
        )
    }
    // a new group made from a clone's "Move to group" takes that clone in right away
    newGroupFor?.let { r ->
        GroupDialog(initial = null, onDismiss = { newGroupFor = null }) { name, color ->
            newGroupFor = null
            scope.launch { val g = graph.groups.add(name, color); graph.clones.setGroup(listOf(r.clonePackage), g.id) }
        }
    }
}

// ---- folder sheets and dialogs ------------------------------------------------------------------------------------

private class Opt(val icon: Int, val label: String, val danger: Boolean = false, val run: () -> Unit)

/** v1.7.4 #3: long-press on a folder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderOptionsSheet(
    folder: GridEntry.Folder,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onColor: () -> Unit,
    onPin: () -> Unit,
    onSort: (String) -> Unit,
    onMembers: () -> Unit,
    onNewClone: (() -> Unit)?,
    onUngroup: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun go(f: () -> Unit): () -> Unit = { onDismiss(); f() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FolderIcon(folder.cells, 56.dp, color = folderColorOf(folder))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(folder.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pluralStringResource(R.plurals.cl_folder_count, folder.cells.size, toLocalDigits(folder.cells.size)),
                        style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            // big two: Open and Edit folder
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = go(onOpen), shape = CircleShape, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(painterResource(R.drawable.ms_folder_open), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.fo_open), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                androidx.compose.material3.FilledTonalButton(onClick = go(onEdit), shape = CircleShape, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(painterResource(R.drawable.ms_edit), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.fo_edit), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val opts = buildList {
                add(Opt(R.drawable.ms_edit, stringResource(R.string.fo_rename), run = onRename))
                add(Opt(R.drawable.ms_palette, stringResource(R.string.fo_color), run = onColor))
                add(Opt(R.drawable.ms_push_pin, stringResource(if (folder.pinned) R.string.fo_unpin else R.string.fo_pin), run = onPin))
                add(Opt(R.drawable.ms_group_add, stringResource(R.string.fo_members), run = onMembers))
                onNewClone?.let { add(Opt(R.drawable.ms_add, stringResource(R.string.ca_new_clone), run = it)) }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.clip(RoundedCornerShape(22.dp)).background(c.surfaceContainer).padding(4.dp)) {
                opts.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { o -> OptTile(o, go(o.run), Modifier.weight(1f)) }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            // order inside the folder
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.fo_sort), style = MaterialTheme.typography.labelLarge, color = c.primary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(FolderStore.SORT_LIST to R.string.fo_sort_list, FolderStore.SORT_NAME to R.string.sort_name,
                    FolderStore.SORT_NEWEST to R.string.fo_sort_newest, FolderStore.SORT_OLDEST to R.string.fo_sort_oldest).forEach { (k, l) ->
                    androidx.compose.material3.FilterChip(
                        selected = folder.sort == k, onClick = { onSort(k) },
                        label = { Text(stringResource(l)) }, shape = CircleShape,
                        leadingIcon = { if (folder.sort == k) Icon(painterResource(R.drawable.ms_check), null, Modifier.size(16.dp)) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Surface(onClick = go(onUngroup), color = c.surfaceContainerHigh, shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ms_folder_off), null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.fo_ungroup), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(if (FolderStore.isAuto(folder.id)) R.string.fo_ungroup_desc_app else R.string.fo_ungroup_desc_own),
                            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun OptTile(o: Opt, onClick: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(o.icon), null, tint = if (o.danger) c.error else c.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(o.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FolderRenameDialog(folder: GridEntry.Folder, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var name by remember { mutableStateOf(folder.label) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_edit), null) },
        title = { Text(stringResource(R.string.fo_rename)) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                    label = { Text(stringResource(R.string.fo_name)) }, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                if (FolderStore.isAuto(folder.id) && folder.renamed) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.fo_name_reset)) }
                }
            }
        },
        confirmButton = { Button(enabled = name.isNotBlank(), shape = CircleShape, onClick = { onSave(name.trim()) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * v1.7.6 #6: the folder colour picker — "Automatic" (A) first, a full Material-style palette ([FolderPalette],
 * 22 colours) and "Custom" last, laid out in two rows that scroll together sideways, with the full colour picker
 * behind Custom. A custom colour shows on the Custom swatch, ticked. Every colour the older picker offered is still
 * a swatch, so earlier choices stay ticked.
 */
@Composable
internal fun ColorSwatches(selected: Int?, onPick: (Int?) -> Unit, allowDefault: Boolean = true, auto: Int? = null) {
    val c = MaterialTheme.colorScheme
    var customOpen by remember { mutableStateOf(false) }
    val rows = remember(allowDefault) { com.milad.micloner.engine.FolderPalette.rows(withAuto = allowDefault) }
    val custom = com.milad.micloner.engine.FolderPalette.isCustom(selected)
    val scroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // bring the ticked swatch into view when the picker opens
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val col = rows.maxOf { r -> r.indexOfFirst { slot ->
            when (slot) {
                is com.milad.micloner.engine.FolderPalette.Slot.Swatch -> slot.argb == selected
                com.milad.micloner.engine.FolderPalette.Slot.Custom -> custom
                com.milad.micloner.engine.FolderPalette.Slot.Auto -> selected == null
            }
        } }
        if (col > 3) scroll.scrollTo(with(density) { ((col - 2) * 46).dp.roundToPx() })
    }
    Box {
        Column(Modifier.horizontalScroll(scroll).padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { slot ->
                        when (slot) {
                            com.milad.micloner.engine.FolderPalette.Slot.Auto -> Swatch(
                                fill = auto?.let { Color(it) } ?: c.surfaceContainerHighest, selected = selected == null,
                                label = stringResource(R.string.fo_color_default), outlined = auto == null, isAuto = true,
                            ) { onPick(null) }
                            is com.milad.micloner.engine.FolderPalette.Slot.Swatch -> Swatch(Color(slot.argb), selected == slot.argb, null) { onPick(slot.argb) }
                            com.milad.micloner.engine.FolderPalette.Slot.Custom -> Swatch(
                                fill = if (custom) Color(selected!!) else null, selected = custom,
                                label = stringResource(R.string.fo_color_custom),
                            ) { customOpen = true }
                        }
                    }
                }
            }
        }
        // soft edge fades hint that the rows scroll sideways
        val bg = c.surfaceContainerHigh
        if (scroll.canScrollBackward) Box(Modifier.align(Alignment.CenterStart).width(20.dp).height(92.dp)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(bg, bg.copy(alpha = 0f)))))
        if (scroll.canScrollForward) Box(Modifier.align(Alignment.CenterEnd).width(20.dp).height(92.dp)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(bg.copy(alpha = 0f), bg))))
    }
    if (customOpen) com.milad.micloner.ui.editor.ColorPickerDialog(
        initial = Color(selected ?: auto ?: GROUP_COLORS.first().toArgb()), iconBitmap = null, allowAlpha = false,
        onDismiss = { customOpen = false },
    ) { col -> customOpen = false; onPick(col.copy(alpha = 1f).toArgb()) }
}

/** One round swatch; [fill] null draws the rainbow "Custom" ring; [label] marks Auto ("A") and Custom for screen readers. */
@Composable
private fun Swatch(fill: Color?, selected: Boolean, label: String?, outlined: Boolean = false, isAuto: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected) c.onSurface else Color.Transparent, spring(stiffness = 900f), label = "r")
    val scale by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0.92f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "sc")
    val rainbow = remember {
        androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color(0xFFF44336), Color(0xFFFFC107), Color(0xFF8BC34A), Color(0xFF00BCD4), Color(0xFF3F51B5), Color(0xFF9C27B0), Color(0xFFF44336)))
    }
    Box(
        Modifier.size(40.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).border(2.5.dp, ring, CircleShape).padding(4.dp)
            .clip(CircleShape)
            .then(if (fill != null) Modifier.background(fill) else Modifier.background(rainbow))
            .then(if (outlined) Modifier.border(1.dp, c.outlineVariant, CircleShape) else Modifier)
            .clickable(onClickLabel = label, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val ink = when {
            fill == null -> Color.White
            outlined -> c.onSurface
            com.milad.micloner.engine.FolderPalette.inkIsDark(fill.toArgb()) -> Color(0xFF1B1B1F)
            else -> Color.White
        }
        when {
            selected -> Icon(painterResource(R.drawable.ms_check), null, tint = ink, modifier = Modifier.size(16.dp))
            fill == null -> Box(Modifier.size(20.dp).clip(CircleShape).background(c.surface), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ms_add), null, tint = c.onSurface, modifier = Modifier.size(14.dp))
            }
            isAuto -> Text("A", style = MaterialTheme.typography.labelMedium, color = ink)
        }
    }
}

@Composable
private fun FolderColorDialog(folder: GridEntry.Folder, onDismiss: () -> Unit, onSave: (Int?) -> Unit) {
    var color by remember { mutableStateOf(folder.color) }
    val auto = autoFolderColor(folder.id, folder.sourcePackage)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_palette), null) },
        title = { Text(stringResource(R.string.fo_color)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                // live preview of the folder icon
                FolderIcon(folder.cells, 84.dp, color = color ?: auto)
                Spacer(Modifier.height(18.dp))
                ColorSwatches(color, { color = it }, auto = auto)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(if (color == null) R.string.fo_color_auto_on else R.string.fo_color_auto_hint),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(shape = CircleShape, onClick = { onSave(color) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun NewFolderDialog(onDismiss: () -> Unit, onSave: (String, Int?) -> Unit) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_create_new_folder), null) },
        title = { Text(stringResource(R.string.fo_new)) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                    label = { Text(stringResource(R.string.fo_name)) }, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                ColorSwatches(color, { color = it })
            }
        },
        confirmButton = { Button(enabled = name.isNotBlank(), shape = CircleShape, onClick = { onSave(name.trim(), color) }) { Text(stringResource(R.string.fo_create)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** "Move to folder" from a clone's actions: no folder, its app folder, any folder on the grid, or a new one. */
@Composable
private fun MoveToFolderDialog(
    moving: List<CloneCell>, cells: List<CloneCell>, fs: FolderState,
    onDismiss: () -> Unit, onPick: (String?) -> Unit, onNew: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val current = moving.map { fs.folderOf(it.record) }.distinct().singleOrNull()
    val auto = moving.map { it.record.sourcePackage }.distinct().singleOrNull()?.let { FolderStore.autoId(it) }
    // every folder that exists now (two clones of one app, or one of the user's own), plus this clone's app folder
    val ids = remember(cells, fs) {
        val visible = cells.filter { !it.hidden }
        val list = LinkedHashSet<String>()
        auto?.let { list += it }
        visible.groupBy { fs.folderOf(it.record) }.forEach { (id, m) -> if (id != null && fs.shows(id, m.map { it.record })) list += id }
        fs.meta.keys.filter { !FolderStore.isAuto(it) }.forEach { list += it }
        list.toList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_folder_open), null) },
        title = { Text(if (moving.size == 1) stringResource(R.string.fo_move) else pluralStringResource(R.plurals.fo_move_n, moving.size, toLocalDigits(moving.size))) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item(key = "none") { PickRow(null, stringResource(R.string.fo_none), current == null && moving.all { fs.folderOf(it.record) == null }) { onPick(null) } }
                items(ids.size, key = { ids[it] }) { i ->
                    val id = ids[i]
                    val name = folderName(id, cells, fs)
                    val label = if (id == auto && fs.metaOf(id).name == null) stringResource(R.string.fo_app_folder, name) else name
                    val col = fs.metaOf(id).color ?: autoFolderColor(id, FolderStore.sourceOf(id) ?: cells.filter { fs.folderOf(it.record) == id }.map { it.record.sourcePackage }.distinct().singleOrNull())
                    PickRow(Color(col), label, current == id) { onPick(id) }
                }
            }
        },
        confirmButton = { TextButton(onNew) { Text(stringResource(R.string.fo_new)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PickRow(color: Color?, label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(if (selected) c.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color == null) Icon(painterResource(R.drawable.ms_folder_off), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
        else Box(Modifier.size(18.dp).clip(RoundedCornerShape(6.dp)).background(color))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(painterResource(R.drawable.ms_check), null, tint = c.primary)
    }
}

/**
 * v1.7.4 #4 #5: who is in a folder or a group, as one checklist — ticked = inside. Members first, then the rest;
 * Save applies what was added and what was taken out. [note] marks a clone that sits somewhere else now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MembersPickerSheet(
    title: String,
    hint: String,
    cells: List<CloneCell>,
    initial: Set<String>,
    note: (CloneCell) -> String?,
    onDismiss: () -> Unit,
    onSave: (add: List<String>, remove: List<String>) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var checked by remember { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    val ordered = remember(cells, initial) { cells.sortedBy { if (it.record.clonePackage in initial) 0 else 1 } }
    val shown = remember(ordered, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) ordered else ordered.filter { it.record.label.lowercase().contains(q) || it.record.sourceLabel.lowercase().contains(q) || it.record.clonePackage.contains(q) }
    }
    val add = (checked - initial).toList(); val remove = (initial - checked).toList()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // v1.7.5 #5: the sheet opens fully; title + search stay on top, Save / Cancel stay at the bottom, and only the
    // list between them scrolls (fills the sheet when there are many clones, wraps when there are a few).
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = c.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().then(if (cells.size > 6) Modifier.fillMaxHeight() else Modifier).navigationBarsPadding()) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                if (cells.size > 8) {
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.TextField(
                        value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.clones_search)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                        singleLine = true, shape = CircleShape,
                        colors = androidx.compose.material3.TextFieldDefaults.colors(
                            focusedContainerColor = c.surfaceContainerHigh, unfocusedContainerColor = c.surfaceContainerHigh,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (cells.isEmpty()) Text(stringResource(R.string.fo_members_empty), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp))
            }
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 2.dp)) {
                items(shown.size, key = { shown[it].record.clonePackage }) { i ->
                    val cell = shown[i]
                    val pkg = cell.record.clonePackage
                    val on = pkg in checked
                    val bg by animateColorAsState(if (on) c.secondaryContainer.copy(alpha = 0.6f) else Color.Transparent, spring(stiffness = 800f), label = "mb")
                    Row(
                        Modifier.animateItem().fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(18.dp)).background(bg)
                            .clickable { checked = if (on) checked - pkg else checked + pkg }
                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CloneIconImage(cell, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(cell.record.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val n = note(cell)
                            Text(
                                when {
                                    pkg in initial && !on -> stringResource(R.string.fo_will_leave)
                                    pkg !in initial && on -> stringResource(R.string.fo_will_join)
                                    n != null -> stringResource(R.string.fo_now_in, n)
                                    else -> cell.record.sourceLabel
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (pkg in initial != on) c.primary else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Checkbox(on, { checked = if (on) checked - pkg else checked + pkg })
                    }
                }
            }
            // sticky footer: a hairline appears while the list scrolls under it
            val scrolled = listState.canScrollForward
            Surface(color = c.surfaceContainerLow, shadowElevation = if (scrolled) 6.dp else 0.dp, modifier = Modifier.fillMaxWidth()) {
                Column {
                    if (scrolled) androidx.compose.material3.HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.6f))
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (add.isEmpty() && remove.isEmpty()) stringResource(R.string.fo_no_changes)
                            else stringResource(R.string.fo_changes, toLocalDigits(add.size), toLocalDigits(remove.size)),
                            style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        TextButton(onDismiss) { Text(stringResource(R.string.cancel)) }
                        Spacer(Modifier.width(6.dp))
                        Button(enabled = add.isNotEmpty() || remove.isNotEmpty(), shape = CircleShape, onClick = { onSave(add, remove) }) { Text(stringResource(R.string.save)) }
                    }
                }
            }
        }
    }
}

/** v1.7.4 #5: long-press on a group chip, or its section's ⋮ — everything about one group in one place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupOptionsSheet(
    group: CloneGroup,
    count: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDismiss: () -> Unit,
    onMembers: () -> Unit,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var confirm by remember { mutableStateOf(false) }
    fun go(f: () -> Unit): () -> Unit = { onDismiss(); f() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Color(group.color).copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(Color(group.color)))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(group.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pluralStringResource(R.plurals.cl_folder_count, count, toLocalDigits(count)), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = go(onMembers), shape = CircleShape, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ms_group_add), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.gr_members), maxLines = 1)
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.clip(RoundedCornerShape(22.dp)).background(c.surfaceContainer).padding(4.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    OptTile(Opt(R.drawable.ms_edit, stringResource(R.string.gr_rename_color)) {}, go(onEdit), Modifier.weight(1f))
                    OptTile(Opt(R.drawable.ms_delete, stringResource(R.string.gr_delete), danger = true) {}, { confirm = true }, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    if (canMoveUp) OptTile(Opt(R.drawable.ms_arrow_up, stringResource(R.string.gr_move_earlier)) {}, { onMove(-1) }, Modifier.weight(1f))
                    if (canMoveDown) OptTile(Opt(R.drawable.ms_arrow_down, stringResource(R.string.gr_move_later)) {}, { onMove(1) }, Modifier.weight(1f))
                    if (canMoveUp != canMoveDown) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        icon = { Icon(painterResource(R.drawable.ms_delete), null) },
        title = { Text(stringResource(R.string.gr_delete_title, group.name)) },
        text = { Text(stringResource(R.string.gr_delete_body)) },
        confirmButton = { Button(shape = CircleShape, onClick = { confirm = false; onDismiss(); onDelete() },
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) { Text(stringResource(R.string.gr_delete)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * v1.7.4 #1: Apps → Cloned as the same launcher grid as the Clones tab — same tiles, same folders (with their names,
 * colours and pins), same folder page and actions sheet. While selecting, a tap ticks a clone (or a whole folder).
 */
@Composable
internal fun ClonedLauncherGrid(
    cells: List<CloneCell>?,
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    st: CloneLauncherState,
    selection: Set<String>,
    onToggle: (List<String>) -> Unit,
    emptyText: Int,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val fs by remember { FolderStore.get(context) }.state.collectAsState()
    val entries = remember(cells, fs) { cells?.let { buildEntries(it, fs) } }
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(com.milad.micloner.ui.theme.LocalMiLayout.current.gridCell),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = com.milad.micloner.ui.components.navClearance()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        when {
            entries == null -> items(12, contentType = { "placeholder" }) {
                Column(Modifier.padding(vertical = 10.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(ICON_SIZE).clip(RoundedCornerShape(ICON_SIZE * 0.3f)).background(c.surfaceContainerHigh))
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.width(52.dp).height(10.dp).clip(CircleShape).background(c.surfaceContainerHigh))
                }
            }
            entries.isEmpty() -> item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "empty") {
                com.milad.micloner.ui.components.EmptyHint(R.drawable.ms_content_copy, stringResource(emptyText))
            }
            else -> launcherTiles(entries, "apps_", st, selection, onToggle)
        }
    }
}
