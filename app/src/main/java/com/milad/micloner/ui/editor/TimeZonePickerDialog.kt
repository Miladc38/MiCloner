package com.milad.micloner.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import java.util.Locale
import java.util.TimeZone

internal val CURATED_TIMEZONES: List<String> = listOf(
    "UTC",
    "Asia/Tehran",
    "Asia/Dubai",
    "Europe/Istanbul",
    "Europe/London",
    "Europe/Berlin",
    "America/New_York",
    "America/Los_Angeles",
    "Asia/Tokyo",
)

private fun formatOffset(tz: TimeZone): String {
    val ms = tz.getOffset(System.currentTimeMillis())
    val sign = if (ms >= 0) "+" else "-"
    val totalMin = kotlin.math.abs(ms) / 60_000
    return String.format(Locale.US, "UTC%s%02d:%02d", sign, totalMin / 60, totalMin % 60)
}

@Composable
internal fun TimeZonePickerDialog(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val allZones = remember {
        TimeZone.getAvailableIDs()
            .filter { it.contains('/') || it == "UTC" || it == "GMT" }
            .distinct()
            .sorted()
            .map { id -> id to formatOffset(TimeZone.getTimeZone(id)) }
    }
    val filtered = remember(query, allZones) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) allZones
        else allZones.filter { (id, off) -> id.lowercase(Locale.ROOT).contains(q) || off.lowercase(Locale.ROOT).contains(q) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.opt_timezone)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.opt_tz_search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(filtered, key = { it.first }) { (id, offset) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(id); onDismiss() }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == id, onClick = { onSelect(id); onDismiss() })
                            Spacer(Modifier.width(8.dp))
                            Text(
                                id,
                                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                offset,
                                style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (selected.isNotEmpty()) {
                TextButton(onClick = { onSelect(""); onDismiss() }) { Text(stringResource(R.string.opt_tz_keep)) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
