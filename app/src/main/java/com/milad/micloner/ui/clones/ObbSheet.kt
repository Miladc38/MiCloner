package com.milad.micloner.ui.clones

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.ObbCopier
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.installer.ShizukuBridge
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.LtrText

/**
 * v1.4.1 #31 — "Game files (OBB)": copies the original's Android/obb folder (or the OBB inside an .xapk) to the clone,
 * renamed for the clone package, through Shizuku. Without Shizuku it explains why and how to do it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObbSheet(record: CloneRecord, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val shizuku by com.milad.micloner.installer.Privileged.status.collectAsState()
    val state by ObbCopier.state.collectAsState()
    val mine = state?.let {
        when (it) {
            is ObbCopier.State.Copying -> it.clonePackage; is ObbCopier.State.Done -> it.clonePackage; is ObbCopier.State.Failed -> it.clonePackage
        } == record.clonePackage
    } == true
    var found by remember { mutableStateOf<ObbCopier.Found?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanTick by remember { mutableIntStateOf(0) }
    val xapk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ObbCopier.startFromXapk(graph, context, uri, record.sourcePackage, record.clonePackage)
    }
    LaunchedEffect(Unit) { ShizukuBridge.refresh() }
    LaunchedEffect(shizuku, scanTick) {
        if (shizuku == ShizukuBridge.Status.READY) {
            found = null; scanError = null
            runCatching { ObbCopier.scan(record.sourcePackage, record.clonePackage) }
                .onSuccess { found = it }.onFailure { scanError = it.message ?: it.javaClass.simpleName }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (state !is ObbCopier.State.Copying) ObbCopier.dismiss(); onDismiss() }) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_sports_esports), null, tint = c.onPrimaryContainer)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.obb_title), style = MaterialTheme.typography.titleLarge)
                    Text(record.label, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(stringResource(R.string.obb_intro), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)

            val s = state
            when {
                mine && s is ObbCopier.State.Copying -> {
                    val frac = if (s.total > 0) (s.bytes.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                    Text(stringResource(R.string.obb_copying, s.index + 1, s.count), style = MaterialTheme.typography.titleMedium)
                    if (s.name.isNotEmpty()) LtrText(s.name)
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
                    Text(Formatter.formatShortFileSize(context, s.bytes) + " / " + Formatter.formatShortFileSize(context, s.total),
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    Text(stringResource(R.string.obb_keep_open), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    OutlinedButton(onClick = { ObbCopier.cancel() }, shape = CircleShape) { Text(stringResource(R.string.cancel)) }
                }
                mine && s is ObbCopier.State.Done -> {
                    Surface(color = c.tertiaryContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ms_check), null, tint = c.onTertiaryContainer)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.obb_done, s.files, Formatter.formatShortFileSize(context, s.bytes)),
                                style = MaterialTheme.typography.bodyMedium, color = c.onTertiaryContainer)
                        }
                    }
                    FilledTonalButton(onClick = { ObbCopier.dismiss(); onDismiss() }, shape = CircleShape) { Text(stringResource(R.string.done)) }
                }
                shizuku != ShizukuBridge.Status.READY -> NoShizukuGuide(shizuku)
                else -> {
                    if (mine && s is ObbCopier.State.Failed) Surface(color = c.errorContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(obbError(s.code) + (s.detail?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: ""),
                            Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = c.onErrorContainer, maxLines = 6)
                    }
                    val f = found
                    when {
                        scanError != null -> Text(scanError!!, color = c.error, style = MaterialTheme.typography.bodySmall)
                        f == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        f.items.isEmpty() -> Text(stringResource(R.string.obb_none, record.sourceLabel), style = MaterialTheme.typography.bodyMedium)
                        else -> {
                            Text(stringResource(R.string.obb_found, f.items.size, Formatter.formatShortFileSize(context, f.totalBytes)), style = MaterialTheme.typography.titleSmall)
                            f.items.forEach { it ->
                                Surface(color = c.surfaceContainerHigh, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        LtrText(it.sourceName, color = c.onSurfaceVariant)
                                        if (it.renamed) LtrText("→ " + it.targetName, color = c.primary)
                                        Text(Formatter.formatShortFileSize(context, it.size), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                                    }
                                }
                            }
                            Button(
                                onClick = { ObbCopier.startFromOriginal(graph, record.sourcePackage, record.clonePackage, f) },
                                enabled = !ObbCopier.busy, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp),
                            ) {
                                Icon(painterResource(R.drawable.ms_content_copy), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.obb_copy))
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { xapk.launch(arrayOf("application/xapk-package-archive", "application/zip", "application/octet-stream", "*/*")) },
                        enabled = !ObbCopier.busy, shape = CircleShape, modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(painterResource(R.drawable.ms_folder_open), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.obb_from_xapk))
                    }
                    Text(stringResource(R.string.obb_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NoShizukuGuide(status: ShizukuBridge.Status) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    Surface(color = c.secondaryContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.obb_need_shizuku_title), style = MaterialTheme.typography.titleSmall, color = c.onSecondaryContainer)
            Text(stringResource(R.string.obb_need_shizuku_body), style = MaterialTheme.typography.bodySmall, color = c.onSecondaryContainer)
            Text(stringResource(R.string.obb_manual), style = MaterialTheme.typography.bodySmall, color = c.onSecondaryContainer)
        }
    }
    when (status) {
        ShizukuBridge.Status.NO_PERMISSION -> Button(onClick = { ShizukuBridge.requestPermission() }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.obb_grant))
        }
        ShizukuBridge.Status.NOT_RUNNING, ShizukuBridge.Status.UNSUPPORTED -> Button(onClick = { ShizukuBridge.openManager(context) }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.obb_open_shizuku))
        }
        else -> OutlinedButton(onClick = {
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://shizuku.rikka.app/download/")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.obb_get_shizuku)) }
    }
}

@Composable
private fun obbError(code: String): String = stringResource(
    when (code) {
        "no_space" -> R.string.obb_err_space
        "verify", "size" -> R.string.obb_err_verify
        "no_obb_in_file" -> R.string.obb_err_no_obb_file
        "cancelled" -> R.string.obb_err_cancelled
        else -> R.string.obb_err_io
    }
)
