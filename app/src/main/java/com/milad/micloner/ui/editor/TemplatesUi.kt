package com.milad.micloner.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.data.CloneTemplate
import com.milad.micloner.ui.LocalGraph
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.4.0 S3: clone templates. A template keeps the clone-menu options, the icon style and the build flags
 * (removed permissions, backup, debuggable, recents, orientation, resizeable, data helper) — never a name, key or identity.
 */
data class TemplateFlags(
    val removed: Set<String>, val disableBackup: Boolean, val stripDebug: Boolean, val recents: Boolean,
    val orientation: Int?, val resizeable: Boolean, val dataHelper: Boolean,
) {
    fun toJson(): String = JSONObject().put("removed", JSONArray(removed.toList())).put("backup", disableBackup).put("debug", stripDebug)
        .put("recents", recents).put("orientation", orientation ?: JSONObject.NULL).put("resizeable", resizeable).put("helper", dataHelper).toString()

    companion object {
        fun fromJson(s: String?): TemplateFlags? = runCatching {
            val o = JSONObject(s ?: return null)
            val a = o.optJSONArray("removed")
            TemplateFlags(
                removed = if (a == null) emptySet() else List(a.length()) { a.getString(it) }.toSet(),
                disableBackup = o.optBoolean("backup"), stripDebug = o.optBoolean("debug", true), recents = o.optBoolean("recents"),
                orientation = if (o.isNull("orientation") || !o.has("orientation")) null else o.optInt("orientation"),
                resizeable = o.optBoolean("resizeable"), dataHelper = o.optBoolean("helper", true),
            )
        }.getOrNull()
    }
}

/** Chip row under the editor header: "Templates" opens the sheet (apply / save / delete / default). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesChip(
    snapshot: () -> CloneTemplate,
    onApply: (CloneTemplate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val templates by graph.templates.templates.collectAsState(emptyList())
    val settings by graph.settings.settings.collectAsState(null)
    var open by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    AssistChip(
        modifier = modifier,
        onClick = { open = true },
        label = { Text(if (templates.isEmpty()) stringResource(R.string.tpl_chip) else stringResource(R.string.tpl_chip_n, templates.size)) },
        leadingIcon = { Icon(painterResource(R.drawable.ms_category), null, Modifier.size(18.dp)) },
    )
    if (open) ModalBottomSheet(onDismissRequest = { open = false }) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text(stringResource(R.string.tpl_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.tpl_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            if (templates.isEmpty()) Text(stringResource(R.string.tpl_empty), style = MaterialTheme.typography.bodyMedium)
            templates.forEach { t ->
                val isDefault = settings?.defaultTemplate == t.id
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, style = MaterialTheme.typography.bodyLarge)
                        if (isDefault) Text(stringResource(R.string.tpl_is_default), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    TextButton(onClick = { onApply(t); open = false }) { Text(stringResource(R.string.tpl_apply)) }
                    IconButton(onClick = { scope.launch { graph.settings.setDefaultTemplate(if (isDefault) null else t.id) } }) {
                        Icon(painterResource(R.drawable.ms_star), stringResource(R.string.tpl_make_default),
                            tint = if (isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            graph.templates.remove(t.id)
                            if (isDefault) graph.settings.setDefaultTemplate(null)
                        }
                    }) { Icon(painterResource(R.drawable.ms_delete), stringResource(R.string.tpl_delete)) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                Button(shape = CircleShape, onClick = { naming = true }) {
                    Icon(painterResource(R.drawable.ms_add), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tpl_save_current))
                }
            }
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.tpl_save_current)) },
            text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true, label = { Text(stringResource(R.string.tpl_name)) }) },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val t = snapshot().copy(name = name.trim())
                    scope.launch { graph.templates.save(t) }
                    naming = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
