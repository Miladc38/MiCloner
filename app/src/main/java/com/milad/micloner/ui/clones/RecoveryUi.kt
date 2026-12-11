package com.milad.micloner.ui.clones

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.ActivityLog
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** v1.3.2: after "Clear data" / a reinstall the clones came back by themselves — say so once. */
@Composable
fun RecoveryOfferDialog() {
    val graph = LocalGraph.current
    val offer by graph.recovery.offer.collectAsState()
    val o = offer ?: return
    AlertDialog(
        onDismissRequest = { graph.recovery.dismissOffer() },
        icon = { Icon(painterResource(R.drawable.ms_backup), null) },
        title = { Text(stringResource(R.string.rec_offer_title)) },
        text = {
            Column {
                Text(LocalContext.current.resources.getQuantityString(R.plurals.rec_found_new, o.restored, o.restored))
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.rec_offer_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (o.oldKeys > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.rec_keys_missing_n, o.oldKeys), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { Button(onClick = { graph.recovery.dismissOffer() }, shape = CircleShape) { Text(stringResource(R.string.ok)) } },
    )
}

/** "Find my clones": scans the phone now. */
@Composable
fun FindClonesButton(modifier: Modifier = Modifier, tonal: Boolean = true) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by graph.recovery.status.collectAsState()
    val onClick: () -> Unit = {
        scope.launch {
            val r = graph.recovery.discover("button")
            val msg = if (r.created > 0) context.resources.getQuantityString(R.plurals.rec_found_new, r.created, r.created)
                else context.resources.getQuantityString(R.plurals.rec_found_all, r.found, r.found)
            val old = r.keysMissing + r.oldKeys
            Toast.makeText(context, msg + if (old > 0) "\n" + context.getString(R.string.rec_keys_missing_n, old) else "", Toast.LENGTH_LONG).show()
        }
    }
    val content: @Composable () -> Unit = {
        if (st.scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else Icon(painterResource(R.drawable.ms_search), null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (st.scanning) R.string.rec_scanning else R.string.rec_find))
    }
    if (tonal) FilledTonalButton(onClick = onClick, enabled = !st.scanning, shape = CircleShape, modifier = modifier) { content() }
    else OutlinedButton(onClick = onClick, enabled = !st.scanning, shape = CircleShape, modifier = modifier) { content() }
}

/** Guided path for a clone whose signing key is gone: export data → rebuild with a new key → import data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyMissingSheet(record: CloneRecord, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val ui = LocalCloneUi.current
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    var confirm by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(record.clonePackage, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.key_missing_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(record.label, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.key_missing_body), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.key_missing_try), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Step(1, stringResource(R.string.key_step_export), stringResource(R.string.key_step_export_desc)) {
                FilledTonalButton(onClick = { onDismiss(); ui.openData(record) }, shape = CircleShape) { Text(stringResource(R.string.key_step_export_btn)) }
            }
            Step(2, stringResource(R.string.key_step_rebuild), stringResource(R.string.key_step_rebuild_desc)) {
                FilledTonalButton(onClick = { confirm = true }, shape = CircleShape, enabled = graph.apps.isInstalled(record.sourcePackage)) { Text(stringResource(R.string.key_step_rebuild_btn)) }
            }
            Step(3, stringResource(R.string.key_step_import), stringResource(R.string.key_step_import_desc)) {
                FilledTonalButton(onClick = { onDismiss(); ui.openData(record) }, shape = CircleShape) { Text(stringResource(R.string.key_step_import_btn)) }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        icon = { Icon(painterResource(R.drawable.ms_warning), null) },
        title = { Text(stringResource(R.string.key_rebuild_confirm_title)) },
        text = { Text(stringResource(R.string.key_rebuild_confirm_body)) },
        confirmButton = { Button(onClick = { confirm = false; onDismiss(); ui.rekey(record) }, shape = CircleShape) { Text(stringResource(R.string.key_step_rebuild_btn)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Step(n: Int, title: String, desc: String, action: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Surface(color = c.primary, shape = CircleShape, modifier = Modifier.size(28.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text(String.format(java.util.Locale.getDefault(), "%d", n), color = c.onPrimary, style = MaterialTheme.typography.labelLarge) }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(desc, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                action()
            }
        }
    }
}

/** S14 Recently deleted (30 days): restore = rebuild with the same package + key, or delete for good. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentlyDeletedSheet(records: List<CloneRecord>, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val ui = LocalCloneUi.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.deleted_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() })
            Text(stringResource(R.string.deleted_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            Spacer(Modifier.height(8.dp))
            if (records.isEmpty()) Text(stringResource(R.string.deleted_empty), modifier = Modifier.padding(8.dp), color = c.onSurfaceVariant)
            records.forEach { r ->
                Surface(color = c.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(r.sourcePackage, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val days = ((r.deletedAt ?: 0) + 30L * 86_400_000L - System.currentTimeMillis()).coerceAtLeast(0) / 86_400_000L
                            Text(stringResource(R.string.deleted_days_left, days), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        TextButton(onClick = { ui.restoreDeleted(r) }, enabled = graph.apps.isInstalled(r.sourcePackage)) { Text(stringResource(R.string.deleted_restore)) }
                        TextButton(onClick = { scope.launch { graph.clones.remove(r.clonePackage) } }) { Text(stringResource(R.string.deleted_forever), color = c.error) }
                    }
                }
            }
        }
    }
}

/** S14 activity history (created / rebuilt / deleted / restored / rolled back / data). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivitySheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val list by produceState(emptyList<ActivityLog.Entry>()) { value = withContext(Dispatchers.IO) { ActivityLog.read(context) } }
    var filter by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.activity_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() })
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(null to R.string.group_all, "created" to R.string.act_created, "rebuilt" to R.string.act_rebuilt, "deleted" to R.string.act_deleted).forEach { (k, l) ->
                    androidx.compose.material3.FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(stringResource(l)) })
                }
            }
            val shown = list.filter { filter == null || it.kind == filter }.take(200)
            if (shown.isEmpty()) Text(stringResource(R.string.activity_empty), color = c.onSurfaceVariant, modifier = Modifier.padding(8.dp))
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                items(shown.size) { i ->
                    val e = shown[i]
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.label.ifEmpty { e.pkg } + " · " + actLabel(e.kind), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            LtrText(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.at)) + "  " + e.pkg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun activityKindLabel(k: String): String = actLabel(k)

@Composable
private fun actLabel(k: String): String = stringResource(when (k) {
    "created" -> R.string.act_created
    "rebuilt" -> R.string.act_rebuilt
    "deleted" -> R.string.act_deleted
    "restored" -> R.string.act_restored
    "rollback" -> R.string.act_rollback
    "recovered" -> R.string.act_recovered
    "created_from_data" -> R.string.act_created_from_data
    "create_rolled_back" -> R.string.act_create_rolled_back
    else -> R.string.act_other
})
