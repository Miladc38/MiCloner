package com.milad.micloner.ui.clones

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.CloneLeftovers
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.editor.toLocalDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** v1.7.1 #5: removing a clone that is no longer installed, with its leftovers (and, on request, its backups). */
@Composable
fun RemoveCloneDialog(record: CloneRecord, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by graph.clones.clones.collectAsState(emptyList())
    val plan by produceState<CloneLeftovers.Plan?>(null, record) {
        value = withContext(Dispatchers.IO) { runCatching { CloneLeftovers.plan(context, record, all) }.getOrNull() }
    }
    var withBackups by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(painterResource(R.drawable.ms_delete), null) },
        title = { Text(stringResource(R.string.cl_remove_title, record.label)) },
        text = {
            Column {
                val p = plan
                Text(
                    when {
                        p == null -> stringResource(R.string.cl_remove_scanning)
                        p.files.isEmpty() -> stringResource(R.string.cl_remove_nothing)
                        else -> stringResource(R.string.cl_remove_body, Formatter.formatShortFileSize(context, p.bytes))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (p != null && p.backups.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(c.surfaceContainerHigh)
                            .clickable { withBackups = !withBackups }.padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(withBackups, { withBackups = it })
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.cl_remove_backups, toLocalDigits(p.backups.size)), style = MaterialTheme.typography.bodyMedium)
                            Text(Formatter.formatShortFileSize(context, p.backupBytes), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = plan != null && !busy, shape = CircleShape, onClick = {
                val p = plan ?: return@Button
                busy = true
                scope.launch {
                    val freed = withContext(Dispatchers.IO) {
                        val n = runCatching { CloneLeftovers.delete(context, p, record, withBackups) }.getOrDefault(0L)
                        n
                    }
                    graph.clones.remove(record.clonePackage)
                    Toast.makeText(context, context.getString(R.string.cl_removed_freed, Formatter.formatShortFileSize(context, freed)), Toast.LENGTH_LONG).show()
                    busy = false
                    onDismiss()
                }
            }) { Text(stringResource(R.string.cl_remove)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}
