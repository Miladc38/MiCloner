package com.milad.micloner.ui.clones

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.engine.CloneTags

/** v1.4.1: tag filter chips above the clones list (AND filter; tap again to clear one). */
@Composable
fun TagFilterRow(all: List<String>, selected: List<String>, onToggle: (String) -> Unit, onClear: () -> Unit) {
    if (all.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.ms_sell), null, Modifier.padding(top = 14.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (selected.isNotEmpty()) AssistChip(onClick = onClear, label = { Text(stringResource(R.string.tags_clear)) })
        all.forEach { t ->
            val on = selected.any { it.equals(t, true) }
            FilterChip(selected = on, onClick = { onToggle(t) }, label = { Text("#$t") })
        }
    }
}

/** Small "#tag" line on a clone card. */
@Composable
fun TagLine(tags: List<String>) {
    if (tags.isEmpty()) return
    Text(tags.joinToString("  ") { "#$it" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsDialog(label: String, current: List<String>, suggestions: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val tags = remember { mutableStateListOf<String>().also { it.addAll(current) } }
    var text by remember { mutableStateOf("") }
    fun addFromText() {
        val add = CloneTags.parse(text)
        if (add.isNotEmpty()) { val merged = CloneTags.clean(tags + add); tags.clear(); tags.addAll(merged) }
        text = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_sell), null) },
        title = { Text(stringResource(R.string.tags_title, label)) },
        text = {
            Column {
                Text(stringResource(R.string.tags_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.toList().forEach { t ->
                        InputChip(selected = true, onClick = { tags.remove(t) }, label = { Text("#$t") },
                            trailingIcon = { Icon(painterResource(R.drawable.ms_close), stringResource(R.string.tags_remove), Modifier.size(16.dp)) })
                    }
                }
                OutlinedTextField(
                    value = text, onValueChange = { v -> if (v.endsWith(",") || v.endsWith("،")) { text = v; addFromText() } else text = v },
                    singleLine = true, enabled = tags.size < CloneTags.MAX_TAGS,
                    label = { Text(stringResource(R.string.tags_add_hint)) },
                    trailingIcon = { TextButton(onClick = { addFromText() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.tags_add)) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                val rest = suggestions.filter { s -> tags.none { it.equals(s, true) } }
                if (rest.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rest.take(12).forEach { s ->
                            AssistChip(onClick = { if (tags.size < CloneTags.MAX_TAGS) tags.add(s) }, label = { Text("#$s") })
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(CloneTags.clean(tags + CloneTags.parse(text))) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
