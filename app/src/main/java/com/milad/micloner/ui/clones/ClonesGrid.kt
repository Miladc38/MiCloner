package com.milad.micloner.ui.clones

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.BitmapIcon
import com.milad.micloner.ui.editor.toLocalDigits
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * v1.7.2 #6 Clones tab as a launcher grid: the same icon + label cell as Apps → All; clones of one source app share a
 * phone-style folder; since v1.7.3 a folder opens as a full-screen page in the same grid style ([FolderPage]); since
 * v1.7.4 folders can be renamed, coloured, pinned, edited and ungrouped ([FolderStore]) and Apps → Cloned uses the same grid.
 */
internal data class CloneCell(
    val record: CloneRecord,
    val installed: Boolean,
    val sourceInstalled: Boolean,
    val outdated: Boolean,
    val frozen: Boolean,
) {
    val hidden: Boolean get() = record.hidden
}


/** One grid entry: a single clone, or a folder ([FolderStore]: per source app by default, or one of the user's own). */
internal sealed interface GridEntry {
    val key: String
    data class Single(val cell: CloneCell) : GridEntry { override val key get() = "c_" + cell.record.clonePackage }
    data class Folder(
        val id: String,
        /** The source app when every clone in the folder is of one app (New clone goes there), else null. */
        val sourcePackage: String?,
        val label: String,
        val cells: List<CloneCell>,
        val color: Int? = null,
        val pinned: Boolean = false,
        val sort: String = FolderStore.SORT_LIST,
        val renamed: Boolean = false,
    ) : GridEntry {
        override val key get() = "f_$id"
    }
}

@Composable
internal fun CloneIconImage(cell: CloneCell, size: Dp) {
    val r = cell.record
    if (cell.installed) AppIcon(r.clonePackage, size)
    else {
        val bmp by produceState<android.graphics.Bitmap?>(null, r.iconFile) {
            value = withContext(Dispatchers.IO) { r.iconFile?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() } }
        }
        Box(Modifier.alpha(0.45f)) { if (bmp != null) BitmapIcon(bmp, size) else AppIcon(r.sourcePackage, size) }
    }
}

/** Status of a clone as one small badge on its icon (most important first). */
@Composable
private fun StatusBadge(cell: CloneCell, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val saffron = LocalMiExtras.current.saffron
    val onSaffron = com.milad.micloner.ui.theme.onAccentColor(saffron)
    val (bg, fg, icon) = when {
        !cell.installed -> Triple(c.error, c.onError, R.drawable.ms_download)
        cell.record.keyMissing -> Triple(saffron, onSaffron, R.drawable.ms_key)
        cell.frozen -> Triple(c.secondary, c.onSecondary, R.drawable.ms_ac_unit)
        cell.outdated -> Triple(saffron, onSaffron, R.drawable.ms_refresh)
        cell.record.locked -> Triple(c.primary, c.onPrimary, R.drawable.ms_lock)
        else -> return
    }
    Box(
        modifier.size(20.dp).clip(CircleShape).background(c.surface).padding(2.dp).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(11.dp)) }
}

@Composable
private fun statusText(cell: CloneCell): String = when {
    !cell.installed -> stringResource(R.string.clone_not_installed)
    cell.record.keyMissing -> stringResource(R.string.key_missing_pill)
    cell.frozen -> stringResource(R.string.clone_frozen)
    cell.outdated -> stringResource(R.string.clone_update_available)
    cell.record.locked -> stringResource(R.string.lock_locked)
    else -> stringResource(R.string.clone_installed)
}

/** Shared cell frame: press-scale spring, tap / long-press with haptics, label under the icon (2 lines like Apps). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCell(
    label: String,
    description: String,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    dim: Boolean = false,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    icon: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 800f), label = "s")
    Column(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress() },
                onClick = onTap,
            )
            .semantics { contentDescription = description }
            .padding(top = 10.dp, bottom = 8.dp, start = 4.dp, end = 4.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (dim) 0.55f else 1f },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon()
        Spacer(Modifier.height(8.dp))
        Text(
            label, style = MaterialTheme.typography.labelMedium, color = labelColor,
            maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}


internal val ICON_SIZE = 58.dp

/**
 * One clone on the grid. [selected] non-null shows the selection check (Apps → Cloned while selecting);
 * [removable] shows the red "take out" badge of the folder page in edit mode.
 */
@Composable
internal fun CloneTile(
    cell: CloneCell, onTap: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier,
    selected: Boolean? = null, removable: Boolean = false,
) {
    val status = statusText(cell)
    val c = MaterialTheme.colorScheme
    GridCell(
        label = cell.record.label,
        description = cell.record.label + " · " + status,
        onTap = onTap, onLongPress = onLongPress, modifier = modifier, dim = cell.hidden,
        labelColor = if (cell.installed) c.onSurface else c.onSurfaceVariant,
    ) {
        Box {
            val wiggle = if (removable) {
                val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "w")
                t.animateFloat(-1.6f, 1.6f, androidx.compose.animation.core.infiniteRepeatable(
                    androidx.compose.animation.core.tween(170, easing = androidx.compose.animation.core.LinearEasing),
                    androidx.compose.animation.core.RepeatMode.Reverse,
                ), label = "wr").value
            } else 0f
            Box(Modifier.graphicsLayer { rotationZ = wiggle }) { CloneIconImage(cell, ICON_SIZE) }
            if (!removable) StatusBadge(cell, Modifier.align(Alignment.BottomEnd).offset(x = 2.dp, y = 2.dp))
            androidx.compose.animation.AnimatedVisibility(
                visible = removable, modifier = Modifier.align(Alignment.TopStart).offset(x = (-6).dp, y = (-6).dp),
                enter = androidx.compose.animation.scaleIn(spring(dampingRatio = 0.5f, stiffness = 700f)),
                exit = androidx.compose.animation.scaleOut(spring(stiffness = 900f)),
            ) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(c.surface).padding(2.dp).clip(CircleShape).background(c.error),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_remove), null, tint = c.onError, modifier = Modifier.size(14.dp))
                }
            }
            if (selected != null) {
                val s by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "sel")
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(24.dp).clip(CircleShape)
                        .background(c.surface).padding(2.dp).clip(CircleShape)
                        .background(if (selected) c.primary else c.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimary, modifier = Modifier.size(14.dp).graphicsLayer { scaleX = s; scaleY = s }) }
            }
        }
    }
}

// ---- folder preview ----------------------------------------------------------------------------------------------
/**
 * Where the mini icons of a folder preview go, as fractions of the preview: (left, top, size).
 *
 * Follows AOSP Launcher3's folder preview (Apache-2.0, © The Android Open Source Project): `FolderGridOrganizer`
 * takes the first items in reading order and `ClippedFolderIconLayoutRule` puts four of them on the corners of a
 * square (two side by side, three as a triangle). The icons here are larger and sit on an even 2×2 grid with a
 * fixed gutter, so they never touch the rounded edge; a folder with more than four clones shows three icons and
 * a "+N" chip in the fourth cell. Mirrored for right-to-left.
 */
internal object FolderPreviewRule {
    const val MAX_ITEMS = 4
    const val ITEM = 0.38f
    const val GAP = 0.07f
    private const val SINGLE = 0.52f

    /** Number of icons drawn (the rest is summed up in the "+N" chip). */
    fun shown(count: Int) = if (count > MAX_ITEMS) MAX_ITEMS - 1 else count.coerceAtMost(MAX_ITEMS)

    fun slots(count: Int, rtl: Boolean): List<Triple<Float, Float, Float>> {
        val cells = count.coerceIn(1, MAX_ITEMS)
        if (cells == 1) return listOf(Triple(0.5f - SINGLE / 2, 0.5f - SINGLE / 2, SINGLE))
        val block = ITEM * 2 + GAP
        val m = (1f - block) / 2
        val a = m; val b = m + ITEM + GAP
        val mid = 0.5f - ITEM / 2
        val ltr = when (cells) {
            2 -> listOf(a to mid, b to mid)
            3 -> listOf(a to a, b to a, mid to b)
            else -> listOf(a to a, b to a, a to b, b to b)
        }
        return ltr.map { (x, y) -> Triple(if (rtl) 1f - x - ITEM else x, y, ITEM) }
    }
}

/** Folder fill and rim, from its colour (null = the theme's own, a soft tint of primary), for light and dark. */
@Composable
internal fun folderColors(color: Int?): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    val dark = c.background.luminance() < 0.5f
    val base = c.surfaceContainerHighest
    val tint = color?.let { Color(it) } ?: c.primary
    val bg = tint.copy(alpha = if (color != null) (if (dark) 0.40f else 0.28f) else (if (dark) 0.14f else 0.10f)).compositeOver(base)
    val rim = tint.copy(alpha = if (color != null) (if (dark) 0.60f else 0.45f) else (if (dark) 0.30f else 0.22f)).compositeOver(base)
    return bg to rim
}

/**
 * The folder icon: a soft squircle in the folder's colour (a light top edge and a 1 dp rim, like Launcher3's
 * `PreviewBackground`), with up to four mini icons on [FolderPreviewRule] and a "+N" chip for the rest.
 */
@Composable
internal fun FolderIcon(cells: List<CloneCell>, size: Dp, modifier: Modifier = Modifier, color: Int? = null) {
    val c = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val (bg, rim) = folderColors(color)
    val animBg by androidx.compose.animation.animateColorAsState(bg, spring(stiffness = 500f), label = "fbg")
    val animRim by androidx.compose.animation.animateColorAsState(rim, spring(stiffness = 500f), label = "frim")
    val n = FolderPreviewRule.shown(cells.size)
    val more = cells.size - n
    val slots = FolderPreviewRule.slots(if (more > 0) FolderPreviewRule.MAX_ITEMS else n, rtl)
    val shape = RoundedCornerShape(size * 0.32f)
    val highlight = Color.White.copy(alpha = if (c.background.luminance() < 0.5f) 0.07f else 0.35f)
    // icons are placed with absolute offsets, so the preview itself is laid out left-to-right; the rule mirrors it
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier.size(size).clip(shape)
                .background(animBg)
                .background(Brush.verticalGradient(0f to highlight, 0.55f to Color.Transparent))
                .border(1.dp, animRim, shape),
        ) {
            cells.take(n).forEachIndexed { i, cell ->
                val (x, y, s) = slots[i]
                Box(Modifier.offset(x = size * x, y = size * y)) { CloneIconImage(cell, size * s) }
            }
            if (more > 0) {
                val (x, y, s) = slots[FolderPreviewRule.MAX_ITEMS - 1]
                Box(
                    Modifier.offset(x = size * x, y = size * y).size(size * s).clip(CircleShape).background(animRim),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+" + toLocalDigits(more), color = c.onSurface, maxLines = 1,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = (size.value * s * 0.42f).sp, fontWeight = FontWeight.SemiBold, lineHeight = (size.value * s * 0.5f).sp))
                }
            }
        }
    }
}

@Composable
internal fun FolderTile(
    folder: GridEntry.Folder, onTap: () -> Unit, modifier: Modifier = Modifier,
    onLongPress: () -> Unit = onTap, selected: Boolean? = null, partial: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    val count = folder.cells.size
    val countText = pluralStringResource(R.plurals.cl_folder_count, count, toLocalDigits(count))
    val attention = folder.cells.any { it.outdated || !it.installed }
    GridCell(
        label = folder.label, description = folder.label + " · " + countText,
        onTap = onTap, onLongPress = onLongPress, modifier = modifier,
    ) {
        Box {
            FolderIcon(folder.cells, ICON_SIZE, color = folderColorOf(folder))
            // pinned folder: a small pin on the bottom edge; needs attention (update / not installed): a saffron dot
            if (folder.pinned) Box(
                Modifier.align(Alignment.BottomStart).offset(x = (-3).dp, y = 3.dp).size(18.dp).clip(CircleShape)
                    .background(c.surface).padding(2.dp).clip(CircleShape).background(c.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ms_push_pin), null, tint = c.onSecondaryContainer, modifier = Modifier.size(10.dp)) }
            if (attention) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(14.dp).clip(CircleShape)
                    .background(c.surface).padding(2.dp).clip(CircleShape).background(LocalMiExtras.current.saffron),
            )
            if (selected != null) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(24.dp).clip(CircleShape)
                    .background(c.surface).padding(2.dp).clip(CircleShape)
                    .background(if (selected) c.primary else c.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                // v1.7.5 #4: ticked = every clone inside is selected, a dash = some of them
                if (selected) Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimary, modifier = Modifier.size(14.dp))
                else if (partial) Box(Modifier.size(width = 10.dp, height = 2.dp).clip(CircleShape).background(c.primary))
            }
        }
    }
}

/** What the folder page can ask its screen to do. */
internal class FolderPageActions(
    val back: () -> Unit,
    val tap: (CloneCell) -> Unit,
    val longPress: (CloneCell) -> Unit,
    val newClone: () -> Unit,
    val options: () -> Unit,
    val rename: () -> Unit,
    val color: () -> Unit,
    val pin: (Boolean) -> Unit,
    val add: () -> Unit,
    val remove: (CloneCell) -> Unit,
    val ungroup: () -> Unit,
    /** v1.7.6 #1: the "Select" button of the top bar. */
    val select: () -> Unit = {},
)

/** v1.7.6 #2: the folder page's own selection — scoped to this page, never the Clones tab's. */
internal class FolderSelection(
    val active: Boolean,
    val selected: Set<String>,
    val toggle: (String) -> Unit,
    val exit: () -> Unit,
)

/**
 * v1.7.3 #4 / v1.7.4 #4: the opened folder as a full-screen page in the same grid style as the Clones tab, with a
 * back button, the folder's own icon and name, and Edit folder: take clones out (red badge), add clones, rename,
 * colour, pin and ungroup — all in place.
 */
@Composable
internal fun FolderPage(
    folder: GridEntry.Folder,
    editing: Boolean,
    onEditing: (Boolean) -> Unit,
    a: FolderPageActions,
    modifier: Modifier = Modifier,
    selection: FolderSelection = FolderSelection(false, emptySet(), {}, {}),
) {
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    // v1.7.6 #2: Back leaves selection first, then edit mode, then the folder
    androidx.activity.compose.BackHandler { when { selection.active -> selection.exit(); editing -> onEditing(false); else -> a.back() } }
    val placement = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.8f, stiffness = 380f)
    val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> androidx.compose.foundation.lazy.grid.GridItemSpan) =
        { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
    val tint = Color(folderColorOf(folder))
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(com.milad.micloner.ui.theme.LocalMiLayout.current.gridCell),
        modifier = modifier.fillMaxSize().background(c.background)
            .background(Brush.verticalGradient(0f to tint.copy(alpha = if (c.background.luminance() < 0.5f) 0.20f else 0.16f), 0.38f to c.background)),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = com.milad.micloner.ui.components.navClearance()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "folder_header", span = full) {
            Column(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp, bottom = 8.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                val narrow = maxWidth < 352.dp
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // v1.7.6 #4: round top-bar buttons (back / close, ⋮)
                    com.milad.micloner.ui.components.CircleIconButton(
                        if (editing) R.drawable.ms_close else R.drawable.ms_arrow_back,
                        stringResource(if (editing) R.string.fo_done else R.string.back),
                        { if (editing) onEditing(false) else a.back() },
                    )
                    // v2.3.5 the buttons fill the bar next to Back instead of leaving a gap
                    Spacer(Modifier.width(8.dp))
                    androidx.compose.animation.AnimatedContent(editing, label = "edit", modifier = Modifier.weight(1f),
                        transitionSpec = { (fadeIn(spring(stiffness = 700f)) + androidx.compose.animation.scaleIn(spring(dampingRatio = 0.7f, stiffness = 700f), 0.9f))
                            .togetherWith(fadeOut(spring(stiffness = 900f))) }) { ed ->
                        if (ed) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { androidx.compose.material3.Button(onClick = { onEditing(false) }, shape = CircleShape) {
                            Icon(painterResource(R.drawable.ms_check), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.fo_done), maxLines = 1)
                        } } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // v1.7.6 #1: "Select" next to "Edit folder", the same tonal pill as the Clones tab's Select
                            if (folder.cells.isNotEmpty()) {
                                if (narrow) com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_check, stringResource(R.string.cl_select), a.select)
                                else FilledTonalButton(onClick = a.select, shape = CircleShape, contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                                    Icon(painterResource(R.drawable.ms_check), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.cl_select), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            FilledTonalButton(onClick = { onEditing(true) }, shape = CircleShape, contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                                Icon(painterResource(R.drawable.ms_edit), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.fo_edit), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_more_vert, stringResource(R.string.fo_options), a.options)
                        }
                    }
                }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FolderIcon(folder.cells, 52.dp, color = folderColorOf(folder))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).then(if (editing) Modifier.clickable(onClick = a.rename) else Modifier)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(folder.label, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false))
                            if (editing) { Spacer(Modifier.width(6.dp)); Icon(painterResource(R.drawable.ms_edit), null, tint = c.primary, modifier = Modifier.size(20.dp)) }
                            if (folder.pinned && !editing) { Spacer(Modifier.width(6.dp)); Icon(painterResource(R.drawable.ms_push_pin), stringResource(R.string.fo_pinned), tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                        }
                        Text(pluralStringResource(R.plurals.cl_folder_count, folder.cells.size, toLocalDigits(folder.cells.size)),
                            style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, maxLines = 1)
                    }
                }
                // v1.7.5 #6: "New clone" as a labelled button (it replaces the bare "+" of the top bar, which had no room for a label)
                val canNew = folder.sourcePackage != null && folder.cells.any { it.sourceInstalled }
                AnimatedVisibility(canNew && !editing && !selection.active, enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 500f)) + fadeIn(),
                    exit = shrinkVertically(spring(stiffness = 700f)) + fadeOut()) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 14.dp)) {
                        androidx.compose.material3.Button(onClick = a.newClone, shape = CircleShape,
                            contentPadding = PaddingValues(start = 16.dp, end = 20.dp), modifier = Modifier.heightIn(min = 44.dp)) {
                            Icon(painterResource(R.drawable.ms_add), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.fo_new_clone), maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                AnimatedVisibility(editing, enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 500f)) + fadeIn(),
                    exit = shrinkVertically(spring(stiffness = 700f)) + fadeOut()) {
                    Column(Modifier.padding(top = 14.dp)) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EditPill(R.drawable.ms_add, stringResource(R.string.fo_add), primary = true, onClick = a.add)
                            EditPill(R.drawable.ms_edit, stringResource(R.string.fo_rename), onClick = a.rename)
                            EditPill(R.drawable.ms_palette, stringResource(R.string.fo_color), onClick = a.color, dot = Color(folderColorOf(folder)))
                            EditPill(R.drawable.ms_push_pin, stringResource(if (folder.pinned) R.string.fo_unpin else R.string.fo_pin), onClick = { a.pin(!folder.pinned) })
                            EditPill(R.drawable.ms_folder_off, stringResource(R.string.fo_ungroup), onClick = a.ungroup)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh)
                            .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ms_info), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.fo_edit_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        items(folder.cells.size, key = { "fc_" + folder.cells[it].record.clonePackage }) { i ->
            val cell = folder.cells[i]
            val pkg = cell.record.clonePackage
            CloneTile(cell,
                onTap = { when { selection.active -> selection.toggle(pkg); editing -> a.remove(cell); else -> a.tap(cell) } },
                onLongPress = { when { selection.active -> selection.toggle(pkg); editing -> a.remove(cell); else -> a.longPress(cell) } },
                modifier = Modifier.animateItem(fadeInSpec = spring(stiffness = 600f), fadeOutSpec = spring(stiffness = 900f), placementSpec = placement),
                removable = editing && !selection.active,
                selected = if (selection.active) pkg in selection.selected else null)
        }
        if (editing) item(key = "fc_add") { AddTile(a.add, Modifier.animateItem(placementSpec = placement)) }
    }
}

@Composable
private fun EditPill(icon: Int, label: String, onClick: () -> Unit, primary: Boolean = false, dot: Color? = null) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clip(CircleShape).background(if (primary) c.primary else c.surfaceContainerHigh).clickable(onClick = onClick)
            .heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) Box(Modifier.size(16.dp).clip(CircleShape).background(dot))
        else Icon(painterResource(icon), null, tint = if (primary) c.onPrimary else c.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (primary) c.onPrimary else c.onSurface, maxLines = 1)
    }
}

/** "Add" cell at the end of a folder in edit mode: a dashed squircle with a plus, same size as an icon. */
@Composable
private fun AddTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    GridCell(stringResource(R.string.fo_add), stringResource(R.string.fo_add), onTap = onClick, onLongPress = onClick, modifier = modifier,
        labelColor = c.primary) {
        androidx.compose.foundation.Canvas(Modifier.size(ICON_SIZE)) {
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
            val r = size.minDimension * 0.32f
            drawRoundRect(c.primary.copy(alpha = 0.08f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
            drawRoundRect(c.primary, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r), style = stroke)
            val l = size.minDimension * 0.18f; val w = 2.dp.toPx(); val cx = size.width / 2; val cy = size.height / 2
            drawLine(c.primary, androidx.compose.ui.geometry.Offset(cx - l, cy), androidx.compose.ui.geometry.Offset(cx + l, cy), w, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(c.primary, androidx.compose.ui.geometry.Offset(cx, cy - l), androidx.compose.ui.geometry.Offset(cx, cy + l), w, androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

internal val DefaultSpring = spring<Float>(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
