package com.milad.micloner.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.clones.ClonesSheet
import com.milad.micloner.ui.clones.LockDot
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.InstalledApp
import com.milad.micloner.data.AppSettings
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.IconPlaceholder
import com.milad.micloner.ui.components.TwinBadge
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

enum class AppFilter(val label: Int) { ALL(R.string.filter_all), USER(R.string.filter_user), SYSTEM(R.string.filter_system), CLONED(R.string.filter_cloned) }

private val GridSaver = LazyGridState.Saver

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppsScreen(settings: AppSettings, onPickApk: () -> Unit, onSelectionMode: (Boolean) -> Unit) {
    val graph = LocalGraph.current
    val ui = LocalCloneUi.current
    val apps by graph.apps.apps.collectAsState()
    val records by graph.clones.clones.collectAsState(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { graph.apps.refreshIfLocaleChanged() }

    val recordByClone = remember(records) { records.associateBy { it.clonePackage } }
    val clonesBySource = remember(records, apps) {
        val installed = apps?.mapTo(HashSet()) { it.packageName } ?: emptySet<String>()
        records.filter { it.clonePackage in installed }.groupingBy { it.sourcePackage }.eachCount()
    }
    val pages = AppFilter.entries
    // All filtering happens here, once per change — never inside the grid item lambdas.
    val sortMode = remember(settings.appSort) { com.milad.micloner.engine.ListSorting.parse(settings.appSort) }
    val lists: List<List<InstalledApp>>? = remember(apps, query, recordByClone, clonesBySource, sortMode, settings.pinnedApps, settings.appSortDesc, settings.appFilters) {
        val all0 = apps ?: return@remember null
        // v1.3.1 S1: pinned apps first, then the chosen order (size is a stat per APK, only computed when asked for)
        val sizes = if (sortMode == com.milad.micloner.engine.ListSorting.Mode.SIZE) all0.associate { it.packageName to it.sizeBytes } else emptyMap()
        val all = com.milad.micloner.engine.ListSorting.sort(all0, sortMode, settings.pinnedApps, { it.packageName }, { it.label },
            updated = { it.lastUpdateTime }, size = { sizes[it.packageName] ?: 0L },
            installed = { it.firstInstallTime }, targetSdk = { it.targetSdk }, descending = settings.appSortDesc)
        val q = query.trim().lowercase()
        fun match(a: InstalledApp) = q.isEmpty() || a.label.lowercase().contains(q) || a.packageName.contains(q)
        val f = settings.appFilters
        // v1.4.0 filter sheet: every chip that is on must match (user/system together = either)
        fun passes(a: InstalledApp): Boolean {
            if ("user" in f && "system" !in f && a.isSystem) return false
            if ("system" in f && "user" !in f && !a.isSystem) return false
            if ("clones" in f && (clonesBySource[a.packageName] ?: 0) == 0) return false
            if ("split" in f && !a.isSplit) return false
            if ("pinned" in f && a.packageName !in settings.pinnedApps) return false
            if ("risk" in f && a.targetSdk >= 26 && com.milad.micloner.engine.CompatScanner.scanPackageName(a.packageName, a.label).isEmpty()) return false
            return true
        }
        val base = all.filter { it.packageName !in recordByClone && match(it) && passes(it) }
        pages.map { f ->
            when (f) {
                AppFilter.ALL -> base
                AppFilter.USER -> base.filter { !it.isSystem }
                AppFilter.SYSTEM -> base.filter { it.isSystem }
                // The clones themselves (v1.7.4: drawn as the Clones-tab grid; this list feeds the count and Select all).
                AppFilter.CLONED -> all.filter { a -> recordByClone[a.packageName]?.let { !it.hidden && !it.isDeleted } == true && (match(a) || recordByClone[a.packageName]!!.let { r -> r.sourceLabel.lowercase().contains(q) }) }
            }
        }
    }
    // Always opens on "All"; afterwards the pager position is saved like any other UI state.
    val pager = rememberPagerState(initialPage = 0) { pages.size }
    // One grid state per tab, saved across navigation (editor, sheets) and configuration changes.
    val gridStates = pages.map { f -> rememberSaveable(f, saver = GridSaver) { LazyGridState() } }
    var settledSaved by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { settledSaved = it } }
    // Switching tabs (tap or swipe) shows the new tab from its top; coming back from the editor does not.
    LaunchedEffect(pager) {
        snapshotFlow { pager.targetPage }.collect { p -> if (p != settledSaved) runCatching { gridStates[p].scrollToItem(0) } }
    }
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    val context = androidx.compose.ui.platform.LocalContext.current

    // ---- v1.7.4 #1: Apps → Cloned is the Clones-tab launcher (same grid, folders, folder page and actions sheet) ----
    val launcher = com.milad.micloner.ui.clones.rememberCloneLauncherState()
    val outdated by graph.updates.outdated.collectAsState()
    var cellsTick by remember { mutableIntStateOf(0) }
    val resumeTick = com.milad.micloner.ui.clones.rememberResumeTick()
    val cloneCells by androidx.compose.runtime.produceState<List<com.milad.micloner.ui.clones.CloneCell>?>(null, records, apps, outdated, cellsTick, resumeTick) {
        val installed = apps?.mapTo(HashSet()) { it.packageName } ?: return@produceState
        val out = outdated.mapTo(HashSet()) { it.record.clonePackage }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            records.filter { !it.isDeleted && it.clonePackage in installed }.map { r ->
                com.milad.micloner.ui.clones.CloneCell(r, true, r.sourcePackage in installed, r.clonePackage in out,
                    frozen = runCatching { !context.packageManager.getApplicationInfo(r.clonePackage, android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS).enabled }.getOrDefault(false))
            }
        }
    }
    val clonedVisible = remember(cloneCells, query, settings.cloneSort) {
        val all = cloneCells ?: return@remember null
        val mode = com.milad.micloner.engine.ListSorting.parse(settings.cloneSort)
        com.milad.micloner.engine.ListSorting.sort(
            all.filter { !it.hidden && com.milad.micloner.engine.ListSorting.matches(query, it.record.label, it.record.clonePackage, it.record.sourceLabel, it.record.note, it.record.tags.joinToString(" ")) },
            mode, emptySet(), { it.record.clonePackage }, { it.record.label },
            updated = { if (mode == com.milad.micloner.engine.ListSorting.Mode.CREATED) it.record.createdAt else it.record.updatedAt },
        )
    }

    // ---- selection mode ------------------------------------------------------------------------
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var sheetFor by remember { mutableStateOf<Pair<String, String?>?>(null) }
    val selecting = selection.isNotEmpty()
    // v1.7.6 #2: an opened folder page that is selecting also needs the room of the bottom nav
    LaunchedEffect(selecting, launcher.folderSelecting) { onSelectionMode(selecting || launcher.folderSelecting) }
    DisposableEffect(Unit) { onDispose { onSelectionMode(false) } }
    BackHandler(enabled = selecting) { selection = emptySet() }
    fun toggle(pkg: String) { selection = if (pkg in selection) selection - pkg else selection + pkg }
    val selectedClones = remember(selection, recordByClone) { selection.mapNotNull { recordByClone[it] } }
    val selectedOriginals = remember(selection, recordByClone) { selection.filter { it !in recordByClone } }

    // Collapsing title: scrolling a grid up first folds the title away; search + tabs stay pinned.
    var headerHeight by remember { mutableIntStateOf(0) }
    var headerOffset by rememberSaveable { mutableFloatStateOf(0f) }
    val collapse = remember {
        object : NestedScrollConnection {
            fun consume(dy: Float): Offset {
                val new = (headerOffset + dy).coerceIn(-headerHeight.toFloat(), 0f)
                val used = new - headerOffset
                headerOffset = new
                return Offset(0f, used)
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                if (available.y < 0) consume(available.y) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (available.y > 0) consume(available.y) else Offset.Zero
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to glow, 0.35f to c.background))
            .windowInsetsPadding(WindowInsets.statusBars)
            .nestedScroll(collapse),
    ) {
        Box(
            Modifier.fillMaxWidth().clipToBounds()
                .layout { m, cons ->
                    val p = m.measure(cons.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    if (headerHeight != p.height) headerHeight = p.height
                    val h = (p.height + headerOffset).roundToInt().coerceIn(0, p.height)
                    layout(p.width, h) { p.placeRelative(0, h - p.height) }
                }
                .graphicsLayer { alpha = if (headerHeight == 0) 1f else (1f + 1.6f * headerOffset / headerHeight).coerceIn(0f, 1f) },
        ) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 18.dp)) {
                Text(stringResource(R.string.apps_title), style = MaterialTheme.typography.displaySmall, color = c.onBackground)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.apps_subtitle), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                // v1.4.0: first-launch notification card (once; Settings → Notifications offers it again)
                com.milad.micloner.ui.NotificationOnboardingCard(graph, Modifier.padding(top = 16.dp))
                com.milad.micloner.ui.components.FirstRunHint("apps", R.string.hint_apps, Modifier.padding(top = 12.dp))
            }
        }

        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(painterResource(R.drawable.ms_close), stringResource(R.string.cancel)) }
                    else Box {
                        var sortOpen by remember { mutableStateOf(false) }
                        val nFilters = settings.appFilters.size + (if (settings.appSort != "NAME" || settings.appSortDesc) 1 else 0)
                        androidx.compose.material3.BadgedBox(badge = { if (nFilters > 0) androidx.compose.material3.Badge { Text("$nFilters") } }) {
                            IconButton({ sortOpen = true }) { Icon(painterResource(R.drawable.ms_tune), stringResource(R.string.sort_filter_title)) }
                        }
                        if (sortOpen) SortFilterSheet(settings) { sortOpen = false }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = c.surfaceContainerHigh,
                    unfocusedContainerColor = c.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            Spacer(Modifier.width(10.dp))
            // "From APK file" lives here now: always reachable, never competing with the filter tabs.
            FilledTonalIconButton(
                onClick = onPickApk,
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(20.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = c.tertiaryContainer, contentColor = c.onTertiaryContainer),
            ) { Icon(painterResource(R.drawable.ms_upload_file), contentDescription = stringResource(R.string.pick_apk)) }
        }

        Spacer(Modifier.height(12.dp))
        FolderTabs(
            pager = pager,
            titles = pages.map { stringResource(it.label) },
            counts = pages.indices.map { lists?.get(it)?.size },
            onSelect = { i -> scope.launch { pager.animateScrollToPage(i, animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)) } },
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(6.dp))

        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            key = { pages[it].name },
            beyondViewportPageCount = 1,
        ) { page ->
            if (pages[page] == AppFilter.CLONED) com.milad.micloner.ui.clones.ClonedLauncherGrid(
                cells = clonedVisible,
                state = gridStates[page],
                st = launcher,
                selection = selection,
                onToggle = { pkgs -> selection = if (pkgs.all { it in selection }) selection - pkgs.toSet() else selection + pkgs },
                emptyText = R.string.apps_empty_cloned,
            ) else AppGrid(
                list = lists?.get(page),
                state = gridStates[page],
                clonesBySource = clonesBySource,
                recordByClone = recordByClone,
                selection = selection,
                pinned = settings.pinnedApps,
                emptyText = if (pages[page] == AppFilter.CLONED) R.string.apps_empty_cloned else R.string.apps_empty,
                onTap = { app ->
                    when {
                        selecting -> toggle(app.packageName)
                        app.packageName in recordByClone -> sheetFor = recordByClone[app.packageName]!!.sourcePackage to app.packageName
                        (clonesBySource[app.packageName] ?: 0) > 0 -> sheetFor = app.packageName to null
                        else -> ui.newClone(app.packageName)
                    }
                },
                onLongPress = { app -> toggle(app.packageName) },
            )
        }
    }

    // ---- contextual top bar (selection) ---------------------------------------------------------
    AnimatedVisibility(
        visible = selecting,
        modifier = Modifier.align(Alignment.TopCenter),
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 500f)) { -it } + fadeIn(spring(stiffness = 800f)),
        exit = slideOutVertically(spring(stiffness = 700f)) { -it } + fadeOut(spring(stiffness = 1200f)),
    ) {
        val pageList = lists?.getOrNull(pager.currentPage).orEmpty()
        val allSelected = pageList.isNotEmpty() && pageList.all { it.packageName in selection }
        Surface(color = c.surfaceContainer, shadowElevation = 6.dp, shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_close, stringResource(R.string.cancel), { selection = emptySet() })
                Spacer(Modifier.width(8.dp))
                AnimatedContent(
                    targetState = selection.size,
                    transitionSpec = {
                        val up = targetState > initialState
                        (slideInVertically(spring(dampingRatio = 0.7f, stiffness = 700f)) { if (up) it else -it } + fadeIn())
                            .togetherWith(slideOutVertically(spring(stiffness = 700f)) { if (up) -it else it } + fadeOut())
                    },
                    modifier = Modifier.weight(1f),
                    label = "count",
                ) { n ->
                    Text(pluralStringResource(R.plurals.selected_count, n, n), style = MaterialTheme.typography.titleLarge)
                }
                FilledTonalIconButton(onClick = {
                    selection = if (allSelected) selection - pageList.map { it.packageName }.toSet() else selection + pageList.map { it.packageName }
                }) {
                    Icon(painterResource(R.drawable.ms_select_all), stringResource(R.string.select_all))
                }
            }
        }
    }

    // ---- bottom action bar (replaces the floating nav while selecting) ------------------------------
    AnimatedVisibility(
        visible = selecting,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = 500f)) { it } + fadeIn(),
        exit = slideOutVertically(spring(stiffness = 700f)) { it } + fadeOut(),
    ) {
        Row(
            Modifier.navigationBarsPadding().padding(bottom = 14.dp).clip(CircleShape)
                .background(c.surfaceContainerHighest).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectedOriginals.isNotEmpty()) SelectionAction(R.drawable.ms_content_copy, stringResource(R.string.action_clone), primary = true) {
                val pkgs = selectedOriginals; selection = emptySet(); ui.cloneMany(pkgs)
            }
            if (selectedOriginals.isNotEmpty() && selectedClones.isEmpty()) {
                val allPinned = selectedOriginals.all { it in settings.pinnedApps }
                SelectionAction(if (allPinned) R.drawable.ms_arrow_down else R.drawable.ms_arrow_up,
                    stringResource(if (allPinned) R.string.action_unpin else R.string.action_pin)) {
                    val pkgs = selectedOriginals; selection = emptySet(); scope.launch { graph.settings.setPinned(pkgs, !allPinned) }
                }
            }
            if (selectedClones.size == 1 && selectedOriginals.isEmpty()) SelectionAction(R.drawable.ms_edit, stringResource(R.string.action_edit)) {
                val r = selectedClones.first(); selection = emptySet(); ui.edit(r)
            }
            if (selectedClones.isNotEmpty()) {
                // Icons only when many actions compete for the width of a phone (delete keeps its label when there is room).
                val compact = selectedOriginals.isNotEmpty() || selectedClones.size == 1
                // v1.7.3 #3: update/reinstall is a plain icon button like its neighbours (no filled circle)
                SelectionAction(R.drawable.ms_refresh, stringResource(R.string.action_update), compact = true) {
                    val rs = selectedClones; selection = emptySet(); ui.update(rs)
                }
                SelectionAction(R.drawable.ms_select_all, stringResource(R.string.am_action), compact = true) {
                    val rs = selectedClones; selection = emptySet(); ui.applyMany(rs)
                }
                SelectionAction(R.drawable.ms_database, stringResource(R.string.action_export_data), compact = true) {
                    val rs = selectedClones; selection = emptySet(); ui.exportData(rs)
                }
                SelectionAction(R.drawable.ms_delete, stringResource(R.string.action_delete), danger = true, compact = compact) {
                    val rs = selectedClones; selection = emptySet(); ui.delete(rs)
                }
            }
        }
    }

    com.milad.micloner.ui.clones.CloneLauncherLayers(
        st = launcher,
        pool = { clonedVisible.orEmpty() },
        cells = cloneCells.orEmpty(),
        onChanged = { cellsTick++ },
        onSelect = { cell -> toggle(cell.record.clonePackage) },
    )
    }

    sheetFor?.let { (src, focus) -> ClonesSheet(src, focus, onDismiss = { sheetFor = null }) }
}

@Composable
private fun SelectionAction(icon: Int, label: String, primary: Boolean = false, danger: Boolean = false, compact: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val bg = when { primary -> c.primary; danger -> c.errorContainer; else -> Color.Transparent }
    val fg = when { primary -> c.onPrimary; danger -> c.onErrorContainer; else -> c.onSurface }
    Row(
        Modifier.clip(CircleShape).background(bg).clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = if (compact) 13.dp else 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = if (compact) label else null, tint = fg, modifier = Modifier.size(20.dp))
        if (!compact) {
            Spacer(Modifier.width(8.dp))
            Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * Telegram-style folder tabs: one rounded bar, tabs that share the width when they fit and scroll when they
 * don't, and a pill that tracks the pager position continuously (follows the finger while swiping, springs
 * on tap). Position and colours are read in the draw phase, so swiping never recomposes the bar.
 */
@Composable
private fun FolderTabs(
    pager: PagerState,
    titles: List<String>,
    counts: List<Int?>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val n = titles.size
    val lefts = remember(n) { FloatArray(n) }
    val widths = remember(n) { FloatArray(n) }
    var measuredVersion by remember { mutableIntStateOf(0) }
    val requesters = remember(n) { List(n) { BringIntoViewRequester() } }
    LaunchedEffect(pager.targetPage) { runCatching { requesters[pager.targetPage].bringIntoView() } }
    val position = { (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, (n - 1).toFloat()) }
    val weightOf = { i: Int -> (1f - abs(position() - i)).coerceIn(0f, 1f) }

    BoxWithConstraints(
        modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(c.surfaceContainerHigh),
    ) {
        val viewport = constraints.maxWidth
        Layout(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(4.dp)
                .drawBehind {
                    @Suppress("UNUSED_EXPRESSION") measuredVersion
                    val pos = position()
                    val i = floor(pos).toInt().coerceIn(0, n - 1)
                    val j = (i + 1).coerceAtMost(n - 1)
                    val t = pos - i
                    val w = widths[i] + (widths[j] - widths[i]) * t
                    val start = lefts[i] + (lefts[j] - lefts[i]) * t
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - start - w else start
                    drawRoundRect(c.primary, Offset(x, 0f), Size(w, size.height), CornerRadius(size.height / 2))
                },
            content = {
                titles.forEachIndexed { i, title ->
                    Row(
                        Modifier
                            .bringIntoViewRequester(requesters[i])
                            .clip(CircleShape)
                            .semantics { role = Role.Tab; selected = pager.targetPage == i }
                            .clickable { onSelect(i) },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            color = { lerp(c.onSurfaceVariant, c.onPrimary, weightOf(i)) },
                        )
                        val count = counts[i]
                        if (count != null) {
                            Spacer(Modifier.width(4.dp))
                            BasicText(
                                "%d".format(count),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                color = { lerp(c.onSurfaceVariant, c.onPrimary, weightOf(i)) },
                                modifier = Modifier
                                    .drawBehind {
                                        val bg = lerp(c.surfaceContainerHighest, c.onPrimary.copy(alpha = 0.22f), weightOf(i))
                                        drawRoundRect(bg, cornerRadius = CornerRadius(size.height / 2))
                                    }
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            },
        ) { measurables, _ ->
            val pad = 4.dp.roundToPx()
            val h = 40.dp.roundToPx()
            val inner = viewport - 2 * pad
            // Content widths without padding; the horizontal padding shrinks (16dp -> 6dp) until all tabs fit,
            // and only scrolls when even the tightest padding can't fit (huge font scale).
            val content = measurables.map { it.maxIntrinsicWidth(h) }
            val sum = content.sum()
            val maxPad = 16.dp.roundToPx(); val minPad = 6.dp.roundToPx()
            val tabPad = ((inner - sum) / (2 * n)).coerceIn(minPad, maxPad)
            val natural = content.map { it + 2 * tabPad }
            val total = natural.sum()
            val extra = if (total < inner) (inner - total) / n else 0
            val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixed(natural[i] + extra, h)) }
            var x = 0
            placeables.forEachIndexed { i, p -> lefts[i] = x.toFloat(); widths[i] = p.width.toFloat(); x += p.width }
            measuredVersion++
            layout(x, h) {
                var px = 0
                placeables.forEach { it.placeRelative(px, 0); px += it.width }
            }
        }
    }
}

@Composable
private fun AppGrid(
    list: List<InstalledApp>?,
    state: LazyGridState,
    clonesBySource: Map<String, Int>,
    recordByClone: Map<String, CloneRecord>,
    selection: Set<String>,
    pinned: Set<String> = emptySet(),
    emptyText: Int,
    onTap: (InstalledApp) -> Unit,
    onLongPress: (InstalledApp) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    LazyVerticalGrid(
        columns = GridCells.Adaptive(84.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = com.milad.micloner.ui.components.navClearance()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        when {
            list == null -> items(24, contentType = { "placeholder" }) { LoadingTile() }
            list.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                Text(
                    stringResource(emptyText), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp, horizontal = 24.dp),
                    color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                )
            }
            else -> items(list, key = { it.packageName }, contentType = { "app" }) { app ->
                val record = recordByClone[app.packageName]
                AppTile(
                    app = app,
                    cloneCount = clonesBySource[app.packageName] ?: 0,
                    isClone = record != null,
                    locked = record?.locked == true,
                    selectionMode = selection.isNotEmpty(),
                    selected = app.packageName in selection,
                    pinned = app.packageName in pinned,
                    onTap = onTap,
                    onLongPress = onLongPress,
                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f)),
                )
            }
        }
    }
}

@Composable
private fun LoadingTile() {
    Column(Modifier.padding(vertical = 10.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        IconPlaceholder(60.dp)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.width(52.dp).height(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(
    app: InstalledApp,
    cloneCount: Int,
    isClone: Boolean,
    locked: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onTap: (InstalledApp) -> Unit,
    onLongPress: (InstalledApp) -> Unit,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 800f), label = "s")
    val iconScale by animateFloatAsState(if (selected) 0.84f else 1f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "i")
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) c.secondaryContainer else Color.Transparent, spring(stiffness = 900f), label = "bg")
    Column(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .combinedClickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress(app) },
                onClick = { onTap(app) },
            )
            .padding(top = 10.dp, bottom = 8.dp, start = 4.dp, end = 4.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Box(Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                AppIcon(app.packageName, 58.dp)
                // Subtle split-APK badge on the icon (was a noisy "• Split" text row under the label).
                if (app.isSplit) SplitBadge(Modifier.align(Alignment.BottomStart).offset(x = (-2).dp, y = 2.dp))
                if (cloneCount > 0) TwinBadge(Modifier.align(Alignment.BottomEnd).padding(end = 4.dp))
                if (locked) LockDot(Modifier.align(Alignment.BottomEnd).offset(x = 2.dp, y = 2.dp))
                // v1.3.1 S1: small saffron dot = pinned to top
                if (pinned) Box(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(10.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface).padding(2.dp).clip(CircleShape).background(LocalMiExtras.current.saffron))
            }
            // Checkbox overlay while selecting.
            androidx.compose.animation.AnimatedVisibility(
                visible = selectionMode,
                modifier = Modifier.align(Alignment.TopStart).offset(x = (-6).dp, y = (-6).dp),
                enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 700f)) + fadeIn(),
                exit = scaleOut(spring(stiffness = 900f)) + fadeOut(),
            ) { SelectCheck(selected) }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            app.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isClone) c.primary else c.onSurface,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SelectCheck(selected: Boolean) {
    val c = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) c.primary else c.surface, spring(stiffness = 1200f), label = "f")
    val checkScale by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 800f), label = "c")
    Box(
        Modifier.size(24.dp).clip(CircleShape).background(fill)
            .border(2.dp, if (selected) c.primary else c.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ms_check), null, tint = c.onPrimary,
            modifier = Modifier.size(16.dp).graphicsLayer { scaleX = checkScale; scaleY = checkScale },
        )
    }
}

@Composable
private fun SplitBadge(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.size(20.dp).clip(CircleShape).background(c.surface).padding(2.dp)
            .clip(CircleShape).background(c.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ms_layers), contentDescription = stringResource(R.string.badge_split),
            tint = c.onSecondaryContainer, modifier = Modifier.size(11.dp),
        )
    }
}


/** v1.4.0: Sort (5 orders + reverse) and filter chips; both are saved in settings. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SortFilterSheet(settings: AppSettings, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    // v1.4.3: opens fully expanded right away (no half-height step); content scrolls on small screens / large fonts
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp).padding(bottom = 28.dp)
        ) {
            Text(stringResource(R.string.sort_filter_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.sort_title), style = MaterialTheme.typography.labelLarge, color = c.primary)
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "NAME" to R.string.sort_name, "INSTALLED" to R.string.sort_installed, "UPDATED" to R.string.sort_updated,
                    "SIZE" to R.string.sort_size, "TARGET_SDK" to R.string.sort_target,
                ).forEach { (k, l) ->
                    androidx.compose.material3.FilterChip(
                        selected = settings.appSort == k,
                        onClick = { scope.launch { graph.settings.setAppSort(k) } },
                        label = { Text(stringResource(l)) },
                        leadingIcon = { if (settings.appSort == k) Icon(painterResource(R.drawable.ms_check), null, Modifier.size(18.dp)) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_swap_vert), null, tint = c.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sort_reverse), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.sort_dir_natural), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(checked = settings.appSortDesc, onCheckedChange = { v -> scope.launch { graph.settings.setAppSortDesc(v) } })
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.filter_title), style = MaterialTheme.typography.labelLarge, color = c.primary, modifier = Modifier.weight(1f))
                if (settings.appFilters.isNotEmpty()) androidx.compose.material3.TextButton(onClick = { scope.launch { graph.settings.setAppFilters(emptySet()) } }) {
                    Text(stringResource(R.string.filter_reset))
                }
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "user" to R.string.filter_user_apps, "system" to R.string.filter_system_apps, "clones" to R.string.filter_has_clones,
                    "split" to R.string.filter_split, "risk" to R.string.filter_risk, "pinned" to R.string.filter_pinned,
                ).forEach { (k, l) ->
                    val on = k in settings.appFilters
                    androidx.compose.material3.FilterChip(
                        selected = on,
                        onClick = { scope.launch { graph.settings.setAppFilters(if (on) settings.appFilters - k else settings.appFilters + k) } },
                        label = { Text(stringResource(l)) },
                        leadingIcon = { if (on) Icon(painterResource(R.drawable.ms_check), null, Modifier.size(18.dp)) },
                    )
                }
            }
        }
    }
}
