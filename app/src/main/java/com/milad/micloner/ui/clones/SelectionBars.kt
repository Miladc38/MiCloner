package com.milad.micloner.ui.clones

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.components.CircleIconButton
import com.milad.micloner.ui.editor.toLocalDigits

/**
 * v1.7.6 #2: the selection bars shared by the Clones tab and the folder page, so both look and work the same:
 * the top bar (Cancel, the count, Select all / None) and the bottom action bar (Move to folder, Add to group,
 * Remove from folder, Delete).
 */
@Composable
internal fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    canSelectAll: Boolean,
    onCancel: () -> Unit,
    onToggleAll: () -> Unit,
    title: String? = null,
) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.surfaceContainer, shadowElevation = 6.dp, shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)) {
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(R.drawable.ms_close, stringResource(R.string.cancel), onCancel)
            Spacer(Modifier.width(12.dp))
            AnimatedContent(
                targetState = count,
                transitionSpec = {
                    val up = targetState > initialState
                    (slideInVertically(spring(dampingRatio = 0.7f, stiffness = 700f)) { if (up) it else -it } + fadeIn())
                        .togetherWith(slideOutVertically(spring(stiffness = 700f)) { if (up) -it else it } + fadeOut())
                },
                modifier = Modifier.weight(1f), label = "count",
            ) { n ->
                Column {
                    Text(if (n == 0) stringResource(R.string.cl_select_title) else pluralStringResource(R.plurals.selected_count, n, n),
                        style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (title != null) Text(title, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            OutlinedButton(onClick = onToggleAll, enabled = canSelectAll, shape = CircleShape, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Icon(painterResource(R.drawable.ms_select_all), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(if (allSelected) R.string.cl_select_none else R.string.select_all), maxLines = 1)
            }
        }
    }
}

@Composable
internal fun SelectionActionBar(
    hasSelection: Boolean,
    canMove: Boolean,
    canUnfolder: Boolean,
    onMove: () -> Unit,
    onGroup: () -> Unit,
    onUnfolder: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 14.dp).fillMaxWidth()
            .clip(RoundedCornerShape(28.dp)).background(c.surfaceContainerHighest).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarAction(R.drawable.ms_create_new_folder, stringResource(R.string.cl_sel_move), enabled = hasSelection && canMove, modifier = Modifier.weight(1f), onClick = onMove)
        BarAction(R.drawable.ms_group_add, stringResource(R.string.cl_sel_group), enabled = hasSelection, modifier = Modifier.weight(1f), onClick = onGroup)
        BarAction(R.drawable.ms_folder_off, stringResource(R.string.cl_sel_unfolder), enabled = hasSelection && canUnfolder, modifier = Modifier.weight(1f), onClick = onUnfolder)
        BarAction(R.drawable.ms_delete, stringResource(R.string.action_delete), enabled = hasSelection, danger = true, modifier = Modifier.weight(1f), onClick = onDelete)
    }
}

@Composable
internal fun BarAction(icon: Int, label: String, enabled: Boolean, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val fg = when { !enabled -> c.onSurface.copy(alpha = 0.38f); danger -> c.error; else -> c.onSurface }
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).clickable(enabled = enabled, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

/** "Delete N clones?" — nothing is uninstalled until Delete is pressed. */
@Composable
internal fun DeleteClonesDialog(records: List<CloneRecord>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_delete), null) },
        title = { Text(pluralStringResource(R.plurals.cl_sel_delete_title, records.size, toLocalDigits(records.size))) },
        text = { Text(stringResource(R.string.cl_sel_delete_body), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(onClick = onConfirm, shape = CircleShape, colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) {
                Text(stringResource(R.string.action_delete))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
