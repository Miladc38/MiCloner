package com.milad.micloner.ui.data

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.LockShortcuts
import com.milad.micloner.core.data.DataEditorClient
import com.milad.micloner.core.data.DbExecResult
import com.milad.micloner.core.data.DbFileInfo
import com.milad.micloner.core.data.DbQueryResult
import com.milad.micloner.core.data.DbRowDetail
import com.milad.micloner.core.data.DbTableInfo
import com.milad.micloner.core.data.HelperClient
import com.milad.micloner.core.data.HelperState
import com.milad.micloner.core.data.HostIdentity
import com.milad.micloner.core.data.PrefEntry
import com.milad.micloner.core.data.PrefType
import com.milad.micloner.core.data.PrefsFileData
import com.milad.micloner.core.data.PrefsFileInfo
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.CircleIconButton
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.StatusPill
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class EditorTab { PREFS, SQLITE }

/** Live No-Root SharedPreferences + SQLite Data Editor for a single clone (stubVersion ≥ 7). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DataEditorScreen(
    clonePackage: String,
    onBack: () -> Unit,
    onRebuild: (CloneRecord) -> Unit,
    onOpenBackup: () -> Unit,
) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    val snackbar = remember { SnackbarHostState() }

    val records by graph.clones.clones.collectAsState(emptyList())
    val record = records.firstOrNull { it.clonePackage == clonePackage }
    val client = remember(context, clonePackage) { DataEditorClient(context, clonePackage) }

    var tab by remember { mutableStateOf(EditorTab.PREFS) }
    var searchOpen by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var debouncedDbSearch by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var helperState by remember { mutableStateOf<HelperState?>(null) }
    var stubVersion by remember { mutableStateOf<Int?>(null) }
    var gateError by remember { mutableStateOf<String?>(null) }

    // Prefs state
    var prefsFiles by remember { mutableStateOf<List<PrefsFileInfo>>(emptyList()) }
    var selectedPrefs by remember { mutableStateOf<PrefsFileInfo?>(null) }
    var prefsData by remember { mutableStateOf<PrefsFileData?>(null) }
    var prefsLoading by remember { mutableStateOf(false) }
    var prefsError by remember { mutableStateOf<String?>(null) }
    var editingPref by remember { mutableStateOf<PrefEntry?>(null) }
    var addingPref by remember { mutableStateOf(false) }
    var newPrefsFileOpen by remember { mutableStateOf(false) }

    // DB state
    var dbs by remember { mutableStateOf<List<DbFileInfo>>(emptyList()) }
    var selectedDb by remember { mutableStateOf<DbFileInfo?>(null) }
    var tables by remember { mutableStateOf<List<DbTableInfo>>(emptyList()) }
    var selectedTable by remember { mutableStateOf<DbTableInfo?>(null) }
    var dbOffset by remember { mutableIntStateOf(0) }
    var dbQuery by remember { mutableStateOf<DbQueryResult?>(null) }
    var dbLoading by remember { mutableStateOf(false) }
    var dbError by remember { mutableStateOf<String?>(null) }
    var editingRow by remember { mutableStateOf<DbRowDetail?>(null) }
    var addingRow by remember { mutableStateOf(false) }
    var sqlOpen by remember { mutableStateOf(false) }
    var sqlRunning by remember { mutableStateOf(false) }
    var sqlResult by remember { mutableStateOf<DbExecResult?>(null) }
    var sqlError by remember { mutableStateOf<String?>(null) }

    val savedMsg = stringResource(R.string.de_saved)
    val deletedMsg = stringResource(R.string.de_deleted)

    // Debounce DB search so typing doesn't hammer ContentProvider
    LaunchedEffect(search, tab) {
        if (tab == EditorTab.SQLITE) {
            delay(280)
            debouncedDbSearch = search
            dbOffset = 0
        }
    }

    // Check helper availability + stub version
    LaunchedEffect(clonePackage, refreshTick) {
        gateError = null
        val st = withContext(Dispatchers.IO) { HelperClient.state(context, clonePackage) }
        helperState = st
        if (st == HelperState.READY) {
            client.checkInfo()
                .onSuccess { stubVersion = it.stubVersion }
                .onFailure { gateError = it.message ?: it.javaClass.simpleName }
        }
    }

    val editorReady = helperState == HelperState.READY && (stubVersion ?: 0) >= HostIdentity.LIVE_EDITOR_STUB_VERSION

    fun reloadPrefsList(keepSelection: Boolean = true) {
        scope.launch {
            prefsLoading = true; prefsError = null
            client.prefsList()
                .onSuccess { list ->
                    prefsFiles = list
                    val current = selectedPrefs
                    selectedPrefs = if (keepSelection && current != null) {
                        list.firstOrNull { it.root == current.root && it.name == current.name } ?: list.firstOrNull()
                    } else list.firstOrNull()
                }
                .onFailure { prefsError = it.message ?: it.javaClass.simpleName }
            prefsLoading = false
        }
    }

    fun reloadPrefsData(target: PrefsFileInfo?) {
        if (target == null) { prefsData = null; return }
        if (target.encrypted || target.tooLarge) { prefsData = null; return }
        scope.launch {
            prefsLoading = true; prefsError = null
            client.prefsRead(target.root, target.name)
                .onSuccess { prefsData = it }
                .onFailure { prefsError = it.message ?: it.javaClass.simpleName }
            prefsLoading = false
        }
    }

    fun reloadDbList(keepSelection: Boolean = true) {
        scope.launch {
            dbLoading = true; dbError = null
            client.dbList()
                .onSuccess { list ->
                    dbs = list
                    val current = selectedDb
                    selectedDb = if (keepSelection && current != null) {
                        list.firstOrNull { it.root == current.root && it.name == current.name } ?: list.firstOrNull()
                    } else list.firstOrNull()
                }
                .onFailure { dbError = it.message ?: it.javaClass.simpleName }
            dbLoading = false
        }
    }

    fun reloadTables(db: DbFileInfo?, keepSelection: Boolean = true) {
        if (db == null || !db.validSqlite) { tables = emptyList(); selectedTable = null; dbQuery = null; return }
        scope.launch {
            dbLoading = true; dbError = null
            client.dbTables(db.root, db.name)
                .onSuccess { list ->
                    tables = list
                    val cur = selectedTable
                    selectedTable = if (keepSelection && cur != null) {
                        list.firstOrNull { it.name == cur.name } ?: list.firstOrNull { !it.system } ?: list.firstOrNull()
                    } else list.firstOrNull { !it.system } ?: list.firstOrNull()
                    dbOffset = 0
                }
                .onFailure { dbError = it.message ?: it.javaClass.simpleName }
            dbLoading = false
        }
    }

    fun reloadQuery(db: DbFileInfo?, tbl: DbTableInfo?, offset: Int, searchTerm: String) {
        if (db == null || tbl == null || !db.validSqlite) { dbQuery = null; return }
        scope.launch {
            dbLoading = true; dbError = null
            client.dbQuery(db.root, db.name, tbl.name, searchTerm, limit = 50, offset = offset)
                .onSuccess { dbQuery = it }
                .onFailure { dbError = it.message ?: it.javaClass.simpleName }
            dbLoading = false
        }
    }

    LaunchedEffect(editorReady, refreshTick) {
        if (editorReady) {
            reloadPrefsList()
            reloadDbList()
        }
    }
    LaunchedEffect(editorReady, selectedPrefs, refreshTick) {
        if (editorReady) reloadPrefsData(selectedPrefs)
    }
    LaunchedEffect(editorReady, selectedDb, refreshTick) {
        if (editorReady) reloadTables(selectedDb)
    }
    LaunchedEffect(editorReady, selectedDb, selectedTable, dbOffset, debouncedDbSearch, refreshTick) {
        if (editorReady) reloadQuery(selectedDb, selectedTable, dbOffset, debouncedDbSearch)
    }

    val canAddPref = editorReady && tab == EditorTab.PREFS && selectedPrefs != null &&
        selectedPrefs?.encrypted != true && selectedPrefs?.tooLarge != true
    val canAddRow = editorReady && tab == EditorTab.SQLITE && selectedDb?.validSqlite == true &&
        selectedTable != null && selectedTable?.isView == false

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (canAddPref) {
                ExtendedFloatingActionButton(
                    onClick = { addingPref = true },
                    icon = { Icon(painterResource(R.drawable.ms_add), null) },
                    text = { Text(stringResource(R.string.de_add_key)) },
                    containerColor = Brand.Firouzeh,
                    contentColor = Color.White,
                    shape = CircleShape,
                )
            } else if (canAddRow) {
                ExtendedFloatingActionButton(
                    onClick = { addingRow = true },
                    icon = { Icon(painterResource(R.drawable.ms_add), null) },
                    text = { Text(stringResource(R.string.de_add_row)) },
                    containerColor = Brand.Firouzeh,
                    contentColor = Color.White,
                    shape = CircleShape,
                )
            }
        },
    ) { innerPadding ->
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(0f to glow, 0.35f to c.background))
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                // Header bar
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), onBack)
                    Spacer(Modifier.width(10.dp))
                    AppIcon(clonePackage, 36.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.de_title), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                record?.label ?: clonePackage,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            StatusPill(stringResource(R.string.de_no_root_pill), c.tertiaryContainer, c.onTertiaryContainer)
                        }
                    }
                    if (editorReady) {
                        CircleIconButton(R.drawable.ms_search, stringResource(R.string.search_hint), onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) search = ""
                        })
                        Spacer(Modifier.width(4.dp))
                        CircleIconButton(R.drawable.ms_refresh, stringResource(R.string.action_refresh), onClick = { refreshTick++ })
                        Spacer(Modifier.width(4.dp))
                    }
                    Box {
                        CircleIconButton(R.drawable.ms_more_vert, stringResource(R.string.action_more), onClick = { menuOpen = true })
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.de_menu_launch_clone)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_open_in_new), null) },
                                onClick = { menuOpen = false; LockShortcuts.open(context, record, clonePackage) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.de_menu_backup)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_backup), null) },
                                onClick = { menuOpen = false; onOpenBackup() },
                            )
                        }
                    }
                }

                // Segmented pill tabs
                if (editorReady) {
                    Surface(
                        color = c.surfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    ) {
                        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SegmentPill(
                                text = stringResource(R.string.de_tab_prefs),
                                icon = R.drawable.ms_tune,
                                selected = tab == EditorTab.PREFS,
                                modifier = Modifier.weight(1f),
                                onClick = { tab = EditorTab.PREFS },
                            )
                            SegmentPill(
                                text = stringResource(R.string.de_tab_sqlite),
                                icon = R.drawable.ms_database,
                                selected = tab == EditorTab.SQLITE,
                                modifier = Modifier.weight(1f),
                                onClick = { tab = EditorTab.SQLITE },
                            )
                        }
                    }

                    AnimatedVisibility(visible = searchOpen) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            singleLine = true,
                            placeholder = {
                                Text(stringResource(if (tab == EditorTab.PREFS) R.string.de_search_prefs else R.string.de_search_db))
                            },
                            leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                            trailingIcon = if (search.isNotEmpty()) {
                                {
                                    Box(Modifier.clip(CircleShape).clickable { search = "" }.padding(6.dp)) {
                                        Icon(painterResource(R.drawable.ms_close), null, Modifier.size(18.dp))
                                    }
                                }
                            } else null,
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp),
                        )
                    }

                    if (prefsLoading || dbLoading) {
                        LinearWavyProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(4.dp),
                            color = Brand.Firouzeh,
                        )
                    }
                }

                // Body
                Box(Modifier.weight(1f).navigationBarsPadding()) {
                    when {
                        helperState == HelperState.NOT_INSTALLED -> EditorStateCard(
                            R.drawable.ms_warning,
                            stringResource(R.string.clone_not_installed),
                            clonePackage,
                            isError = true,
                        )
                        helperState == HelperState.OS_TOO_OLD -> EditorStateCard(
                            R.drawable.ms_info,
                            stringResource(R.string.data_os_too_old_title),
                            stringResource(R.string.data_os_too_old),
                        )
                        helperState == HelperState.NEEDS_REBUILD ||
                            (helperState == HelperState.READY && stubVersion != null && stubVersion!! < HostIdentity.LIVE_EDITOR_STUB_VERSION) -> {
                            Box(Modifier.padding(16.dp)) {
                                SectionCard(stringResource(R.string.de_rebuild_title), icon = R.drawable.ms_refresh) {
                                    Text(
                                        stringResource(R.string.de_rebuild_body),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    Button(
                                        onClick = { record?.let(onRebuild) },
                                        enabled = record != null && graph.apps.isInstalled(record.sourcePackage),
                                        shape = CircleShape,
                                    ) {
                                        Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.data_rebuild_button))
                                    }
                                    if (record != null && !graph.apps.isInstalled(record.sourcePackage)) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(stringResource(R.string.clone_original_missing), style = MaterialTheme.typography.bodySmall, color = c.error)
                                    }
                                }
                            }
                        }
                        gateError != null -> EditorStateCard(
                            R.drawable.ms_warning,
                            stringResource(R.string.de_error_title),
                            gateError!!,
                            isError = true,
                        )
                        !editorReady -> Box(Modifier.fillMaxWidth().padding(24.dp)) {
                            LinearWavyProgressIndicator(Modifier.fillMaxWidth().height(6.dp))
                        }
                        tab == EditorTab.PREFS -> PrefsEditorTab(
                            files = prefsFiles,
                            selectedFile = selectedPrefs,
                            data = prefsData,
                            search = search,
                            loading = prefsLoading,
                            error = prefsError,
                            onSelectFile = { selectedPrefs = it },
                            onNewFile = { newPrefsFileOpen = true },
                            onEditEntry = { editingPref = it },
                            onToggleBoolean = { entry, checked ->
                                val f = selectedPrefs ?: return@PrefsEditorTab
                                scope.launch {
                                    val next = entry.copy(value = if (checked) "true" else "false")
                                    client.prefsWrite(f.root, f.name, next, originalKey = entry.key)
                                        .onSuccess {
                                            reloadPrefsData(f)
                                            snackbar.showSnackbar(savedMsg)
                                        }
                                        .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
                                }
                            },
                        )
                        else -> DbEditorTab(
                            dbs = dbs,
                            selectedDb = selectedDb,
                            tables = tables,
                            selectedTable = selectedTable,
                            query = dbQuery,
                            loading = dbLoading,
                            error = dbError,
                            onSelectDb = { selectedDb = it },
                            onSelectTable = { selectedTable = it; dbOffset = 0 },
                            onPageChange = { dbOffset = it },
                            onRowClick = { row ->
                                val db = selectedDb ?: return@DbEditorTab
                                val tbl = selectedTable ?: return@DbEditorTab
                                val rid = row.rowid ?: return@DbEditorTab
                                scope.launch {
                                    client.dbGetRow(db.root, db.name, tbl.name, rid)
                                        .onSuccess { editingRow = it }
                                        .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
                                }
                            },
                            onOpenSql = { sqlResult = null; sqlError = null; sqlOpen = true },
                        )
                    }
                }
            }
        }
    }

    // ---- Dialogs ----------------------------------------------------------------------------------
    if (newPrefsFileOpen) {
        NewPrefsFileDialog(
            onDismiss = { newPrefsFileOpen = false },
            onCreate = { root, fileName ->
                newPrefsFileOpen = false
                val draft = PrefsFileInfo(root, fileName, 0, encrypted = false, tooLarge = false, entryCount = 0)
                if (prefsFiles.none { it.root == root && it.name == fileName }) {
                    prefsFiles = (prefsFiles + draft).sortedBy { it.name.lowercase() }
                }
                selectedPrefs = draft
                addingPref = true
            },
        )
    }

    if (addingPref || editingPref != null) {
        val target = selectedPrefs
        PrefEditDialog(
            initial = editingPref,
            onDismiss = { addingPref = false; editingPref = null },
            onSave = { entry, originalKey ->
                addingPref = false; editingPref = null
                if (target != null) scope.launch {
                    client.prefsWrite(target.root, target.name, entry, originalKey)
                        .onSuccess {
                            reloadPrefsList(keepSelection = true)
                            reloadPrefsData(target)
                            snackbar.showSnackbar(savedMsg)
                        }
                        .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
                }
            },
            onDelete = if (editingPref != null && target != null) { key ->
                editingPref = null
                scope.launch {
                    client.prefsDelete(target.root, target.name, key)
                        .onSuccess {
                            reloadPrefsList(keepSelection = true)
                            reloadPrefsData(target)
                            snackbar.showSnackbar(deletedMsg)
                        }
                        .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
                }
            } else null,
        )
    }

    if (addingRow || editingRow != null) {
        val db = selectedDb
        val tbl = selectedTable
        val row = editingRow
        if (db != null && tbl != null) {
            DbRowEditDialog(
                table = tbl.name,
                rowid = row?.rowid,
                columns = row?.columns ?: tbl.columns,
                cells = row?.cells,
                onDismiss = { addingRow = false; editingRow = null },
                onSave = { edits ->
                    addingRow = false; editingRow = null
                    scope.launch {
                        val res = if (row == null) client.dbInsert(db.root, db.name, tbl.name, edits).map { }
                        else client.dbUpdate(db.root, db.name, tbl.name, row.rowid, edits).map { }
                        res.onSuccess {
                            reloadTables(db, keepSelection = true)
                            reloadQuery(db, tbl, dbOffset, debouncedDbSearch)
                            snackbar.showSnackbar(savedMsg)
                        }.onFailure { snackbar.showSnackbar(it.message ?: "Error") }
                    }
                },
                onDelete = if (row != null) {
                    {
                        editingRow = null
                        scope.launch {
                            client.dbDelete(db.root, db.name, tbl.name, row.rowid)
                                .onSuccess {
                                    reloadTables(db, keepSelection = true)
                                    reloadQuery(db, tbl, dbOffset, debouncedDbSearch)
                                    snackbar.showSnackbar(deletedMsg)
                                }
                                .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
                        }
                    }
                } else null,
            )
        }
    }

    if (sqlOpen) {
        val db = selectedDb
        SqlQueryDialog(
            tableName = selectedTable?.name,
            running = sqlRunning,
            result = sqlResult,
            error = sqlError,
            onDismiss = { sqlOpen = false },
            onRun = { sql ->
                if (db != null) scope.launch {
                    sqlRunning = true; sqlError = null
                    client.dbExec(db.root, db.name, sql)
                        .onSuccess {
                            sqlResult = it
                            if (it.mode == "exec") {
                                reloadTables(db, keepSelection = true)
                                reloadQuery(db, selectedTable, dbOffset, debouncedDbSearch)
                            }
                        }
                        .onFailure { sqlError = it.message ?: it.javaClass.simpleName }
                    sqlRunning = false
                }
            },
        )
    }
}

@Composable
private fun SegmentPill(
    text: String,
    icon: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) Brand.Lapis else Color.Transparent, spring(stiffness = 500f), label = "segBg")
    val fg by animateColorAsState(if (selected) Color.White else c.onSurfaceVariant, spring(stiffness = 500f), label = "segFg")
    Row(
        modifier.clip(CircleShape).background(bg).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
