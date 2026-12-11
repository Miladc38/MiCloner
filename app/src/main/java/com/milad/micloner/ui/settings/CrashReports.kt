package com.milad.micloner.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.micloner.R
import com.milad.micloner.core.data.HelperClient
import com.milad.micloner.core.data.HelperState
import com.milad.micloner.engine.CrashClassifier
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One clone's crash files as read through its helper (stub ≥ 3). */
private data class CloneCrashes(val clonePackage: String, val label: String, val text: String?, val state: HelperState, val hint: CrashClassifier.Hint)

private fun hintRes(h: CrashClassifier.Hint): Int = when (h) {
    CrashClassifier.Hint.SIGNATURE -> R.string.tl_hint_signature
    CrashClassifier.Hint.MISSING_SPLIT -> R.string.tl_hint_split
    CrashClassifier.Hint.NATIVE_LIBS -> R.string.tl_hint_native
    CrashClassifier.Hint.AUTHORITY -> R.string.tl_hint_authority
    CrashClassifier.Hint.PERMISSION_REMOVED -> R.string.tl_hint_permission
    CrashClassifier.Hint.OUT_OF_MEMORY -> R.string.tl_hint_memory
    CrashClassifier.Hint.NONE -> R.string.tl_hint_none
}

/**
 * v1.4.0 S10: "Clone crash reports" in Diagnostics. Reads the crash files each clone records inside itself
 * (noBackupFilesDir/micloner/crash, last 5) through the clone's signature-protected helper, classifies them
 * into a plain next step, and lets the user copy or clear them. Nothing leaves the phone.
 */
@Composable
fun CloneCrashReportsCard() {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val records by graph.clones.clones.collectAsState(emptyList())
    var loaded by remember { mutableStateOf<List<CloneCrashes>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme

    suspend fun load() {
        busy = true
        loaded = withContext(Dispatchers.IO) {
            records.map { r ->
                val st = runCatching { HelperClient.state(context, r.clonePackage) }.getOrDefault(HelperState.NOT_INSTALLED)
                val text = if (st == HelperState.READY) runCatching { HelperClient(context, r.clonePackage).use { it.crashes() } }.getOrNull() else null
                CloneCrashes(r.clonePackage, r.label, text?.takeIf { it.isNotBlank() }, st, CrashClassifier.classify(text).hint)
            }.filter { it.state != HelperState.NOT_INSTALLED }
                .sortedWith(compareBy({ if (it.text != null) 0 else 1 }, { it.label }))
        }
        busy = false
    }

    SectionCard(stringResource(R.string.crash_title), icon = R.drawable.ms_bug_report) {
        Text(stringResource(R.string.crash_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        val list = loaded
        if (list == null) {
            FilledTonalButton(enabled = !busy && records.isNotEmpty(), shape = CircleShape, onClick = { scope.launch { load() } }) {
                Text(stringResource(if (busy) R.string.crash_loading else R.string.crash_load))
            }
            if (records.isEmpty()) Text(stringResource(R.string.diag_none), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            return@SectionCard
        }
        val withCrashes = list.count { it.text != null }
        Text(
            if (withCrashes == 0) stringResource(R.string.crash_none) else stringResource(R.string.crash_count, withCrashes),
            style = MaterialTheme.typography.labelLarge, color = if (withCrashes == 0) c.primary else c.error,
        )
        list.forEach { cc ->
            Spacer(Modifier.height(10.dp))
            Text(cc.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(cc.clonePackage, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            when {
                cc.state == HelperState.NEEDS_REBUILD || cc.state == HelperState.OS_TOO_OLD ->
                    Text(stringResource(R.string.crash_needs_rebuild), style = MaterialTheme.typography.bodySmall, color = c.tertiary)
                cc.text == null -> Text(stringResource(R.string.crash_clean), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                else -> {
                    Text(stringResource(hintRes(cc.hint)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                    Surface(color = c.surfaceContainerHighest, shape = RoundedCornerShape(14.dp)) {
                        Text(
                            cc.text.take(20_000),
                            modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(10.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr, fontSize = 11.sp, lineHeight = 15.sp),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { copy(context, cc.label, cc.text) }) { Text(stringResource(R.string.crash_copy)) }
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { HelperClient(context, cc.clonePackage).use { it.clearCrashes() } } }
                                load()
                            }
                        }) { Text(stringResource(R.string.crash_clear)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(enabled = !busy, onClick = { scope.launch { load() } }) { Text(stringResource(R.string.crash_reload)) }
    }
}

private fun copy(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("$label crash", text))
    Toast.makeText(context, R.string.crash_copied, Toast.LENGTH_SHORT).show()
}
