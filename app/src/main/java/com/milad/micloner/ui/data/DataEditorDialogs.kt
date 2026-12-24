package com.milad.micloner.ui.data

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.data.DataEditorClient
import com.milad.micloner.core.data.DbCell
import com.milad.micloner.core.data.DbColumn
import com.milad.micloner.core.data.DbColumnEdit
import com.milad.micloner.core.data.DbExecResult
import com.milad.micloner.core.data.PrefEntry
import com.milad.micloner.core.data.PrefType
import com.milad.micloner.ui.theme.LocalMiExtras

/** Add or edit a single SharedPreferences entry with type validation and string-set editing. */
@Composable
fun PrefEditDialog(
    initial: PrefEntry?,
    onDismiss: () -> Unit,
    onSave: (entry: PrefEntry, originalKey: String?) -> Unit,
    onDelete: ((key: String) -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    val isNew = initial == null
    var key by remember(initial) { mutableStateOf(initial?.key ?: "") }
    var type by remember(initial) { mutableStateOf(initial?.type ?: PrefType.STRING) }
    var value by remember(initial) { mutableStateOf(initial?.value ?: if (type == PrefType.BOOLEAN) "false" else "") }
    val setItems = remember(initial) { mutableStateListOf<String>().apply { addAll(initial?.setValues ?: emptyList()) } }
    var newSetItem by remember { mutableStateOf("") }
    var askDelete by remember { mutableStateOf(false) }

    val validationError = remember(key, type, value) {
        when {
            key.isBlank() -> "empty_key"
            type == PrefType.INT -> value.trim().toIntOrNull()?.let { null } ?: "bad_int"
            type == PrefType.LONG -> value.trim().toLongOrNull()?.let { null } ?: "bad_long"
            type == PrefType.FLOAT -> {
                val f = value.trim().toFloatOrNull()
                if (f == null || f.isNaN() || f.isInfinite()) "bad_float" else null
            }
            type == PrefType.BOOLEAN -> if (value.equals("true", true) || value.equals("false", true)) null else "bad_bool"
            else -> null
        }
    }

    if (askDelete && initial != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            icon = { Icon(painterResource(R.drawable.ms_delete), null, tint = c.error) },
            title = { Text(stringResource(R.string.de_delete_key_title)) },
            text = { Text(stringResource(R.string.de_delete_key_confirm, initial.key)) },
            confirmButton = {
                Button(
                    onClick = { askDelete = false; onDelete(initial.key) },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton({ askDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(if (isNew) R.drawable.ms_add else R.drawable.ms_edit), null, tint = c.primary) },
        title = { Text(stringResource(if (isNew) R.string.de_add_key else R.string.de_edit_key)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.de_key_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    )
                }
                Text(stringResource(R.string.de_type_label), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrefType.entries.forEach { pt ->
                        FilterChip(
                            selected = type == pt,
                            onClick = {
                                if (type != pt) {
                                    type = pt
                                    value = when (pt) {
                                        PrefType.BOOLEAN -> "false"
                                        PrefType.INT, PrefType.LONG -> value.trim().toLongOrNull()?.toString() ?: "0"
                                        PrefType.FLOAT -> value.trim().toFloatOrNull()?.toString() ?: "0.0"
                                        else -> value
                                    }
                                }
                            },
                            label = { Text(pt.badge, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                when (type) {
                    PrefType.BOOLEAN -> {
                        val checked = value.equals("true", true)
                        Surface(color = c.surfaceContainerHigh, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    if (checked) "true" else "false",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                                    color = if (checked) c.tertiary else c.onSurfaceVariant,
                                )
                                Switch(checked = checked, onCheckedChange = { value = if (it) "true" else "false" })
                            }
                        }
                    }
                    PrefType.STRING_SET -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            setItems.forEachIndexed { idx, item ->
                                Surface(color = c.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            item,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        )
                                        IconButton(onClick = { setItems.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                                            Icon(painterResource(R.drawable.ms_close), null, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = newSetItem,
                                    onValueChange = { newSetItem = it },
                                    singleLine = true,
                                    placeholder = { Text(stringResource(R.string.de_set_item_hint)) },
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = {
                                        if (newSetItem.isNotEmpty()) {
                                            setItems.add(newSetItem)
                                            newSetItem = ""
                                        }
                                    },
                                    shape = CircleShape,
                                ) { Text(stringResource(R.string.de_add_item)) }
                            }
                        }
                    }
                    else -> {
                        val kbType = when (type) {
                            PrefType.INT, PrefType.LONG -> KeyboardType.Number
                            PrefType.FLOAT -> KeyboardType.Decimal
                            else -> KeyboardType.Text
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = value,
                                onValueChange = { value = it },
                                label = { Text(stringResource(R.string.de_value_label)) },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = if (type == PrefType.STRING) 2 else 1,
                                maxLines = if (type == PrefType.STRING) 6 else 1,
                                singleLine = type != PrefType.STRING,
                                isError = validationError != null && validationError != "empty_key",
                                supportingText = if (validationError != null && validationError != "empty_key") {
                                    { Text(stringResource(R.string.de_invalid_number, type.badge), color = c.error) }
                                } else null,
                                keyboardOptions = KeyboardOptions(keyboardType = kbType),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                    }
                }
                if (!isNew && onDelete != null) {
                    OutlinedButton(
                        onClick = { askDelete = true },
                        shape = CircleShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(painterResource(R.drawable.ms_delete), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_delete))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = validationError == null,
                onClick = {
                    val entry = PrefEntry(
                        key = key.trim(),
                        type = type,
                        value = if (type == PrefType.STRING_SET) "" else value,
                        setValues = if (type == PrefType.STRING_SET) setItems.toList() else emptyList(),
                    )
                    onSave(entry, initial?.key)
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Create a new shared_prefs XML file name. */
@Composable
fun NewPrefsFileDialog(onDismiss: () -> Unit, onCreate: (root: String, fileName: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var root by remember { mutableStateOf("ce") }
    val normalized = remember(name) {
        val t = name.trim()
        if (t.isEmpty()) "" else if (t.endsWith(".xml")) t else "$t.xml"
    }
    val valid = normalized.length > 4 && !normalized.contains('/') && !normalized.contains('\\') && !normalized.contains("..")
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_create_new_folder), null) },
        title = { Text(stringResource(R.string.de_new_prefs_file)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.de_prefs_filename_hint)) },
                        supportingText = if (normalized.isNotEmpty()) { { Text(normalized) } } else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = root == "ce", onClick = { root = "ce" }, label = { Text("CE (internal)") })
                    FilterChip(selected = root == "de", onClick = { root = "de" }, label = { Text("DE (device)") })
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = { onCreate(root, normalized) }) { Text(stringResource(R.string.action_create)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private class EditableColState(
    val column: DbColumn,
    initialCell: DbCell?,
    isNew: Boolean,
) {
    var isNull by mutableStateOf(if (isNew) !column.notNull else initialCell?.type == "null")
    var value by mutableStateOf(if (isNew) (column.defaultValue ?: "") else (initialCell?.value ?: ""))
    val isBlob: Boolean = initialCell?.type == "blob"
    var type by mutableStateOf(
        when {
            isNew -> guessAffinity(column.type)
            initialCell?.type == "int" -> "int"
            initialCell?.type == "real" -> "real"
            initialCell?.type == "blob" -> "blob"
            else -> "text"
        }
    )

    private fun guessAffinity(declared: String): String {
        val u = declared.uppercase()
        return when {
            u.contains("INT") -> "int"
            u.contains("REAL") || u.contains("FLOA") || u.contains("DOUB") -> "real"
            else -> "text"
        }
    }

    fun valid(): Boolean {
        if (isBlob || isNull) return true
        return when (type) {
            "int" -> value.trim().toLongOrNull() != null
            "real" -> value.trim().toDoubleOrNull()?.let { !it.isNaN() && !it.isInfinite() } == true
            else -> true
        }
    }

    fun toEdit(): DbColumnEdit = when {
        isBlob -> DbColumnEdit(column.name, "skip")
        isNull -> DbColumnEdit(column.name, "null")
        else -> DbColumnEdit(column.name, type, value)
    }
}

/** Full row editor dialog (supports INSERT when [rowid] is null, or UPDATE/DELETE when set). */
@Composable
fun DbRowEditDialog(
    table: String,
    rowid: Long?,
    columns: List<DbColumn>,
    cells: List<DbCell>?,
    onDismiss: () -> Unit,
    onSave: (edits: List<DbColumnEdit>) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    val isNew = rowid == null
    val states = remember(table, rowid, columns, cells) {
        columns.mapIndexed { idx, col -> EditableColState(col, cells?.getOrNull(idx), isNew) }
    }
    var askDelete by remember { mutableStateOf(false) }
    val allValid = states.all { it.valid() }

    if (askDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            icon = { Icon(painterResource(R.drawable.ms_delete), null, tint = c.error) },
            title = { Text(stringResource(R.string.de_delete_row_title)) },
            text = { Text(stringResource(R.string.de_delete_row_confirm, rowid ?: 0L)) },
            confirmButton = {
                Button(
                    onClick = { askDelete = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton({ askDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(if (isNew) R.drawable.ms_add else R.drawable.ms_database), null, tint = c.primary) },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(if (isNew) R.string.de_add_row else R.string.de_edit_row))
                Text(
                    if (isNew) table else "$table · #$rowid",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = c.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                states.forEach { st ->
                    Surface(color = c.surfaceContainerHigh, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    st.column.name,
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (st.column.pk) {
                                    Text(
                                        "PK",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LocalMiExtras.current.saffron,
                                        modifier = Modifier.clip(CircleShape).background(LocalMiExtras.current.saffron.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                if (st.column.type.isNotBlank()) {
                                    Text(
                                        st.column.type,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = c.onSurfaceVariant,
                                    )
                                }
                            }
                            if (st.isBlob) {
                                Text(
                                    stringResource(R.string.de_blob_readonly),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.onSurfaceVariant,
                                )
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("text", "int", "real").forEach { t ->
                                        FilterChip(
                                            selected = !st.isNull && st.type == t,
                                            onClick = { st.isNull = false; st.type = t },
                                            label = { Text(t, style = MaterialTheme.typography.labelSmall) },
                                        )
                                    }
                                    FilterChip(
                                        selected = st.isNull,
                                        onClick = { st.isNull = !st.isNull },
                                        label = { Text("NULL", style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                                if (!st.isNull) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        OutlinedTextField(
                                            value = st.value,
                                            onValueChange = { st.value = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            minLines = 1,
                                            maxLines = 4,
                                            isError = !st.valid(),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = when (st.type) {
                                                    "int" -> KeyboardType.Number
                                                    "real" -> KeyboardType.Decimal
                                                    else -> KeyboardType.Text
                                                },
                                            ),
                                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (!isNew && onDelete != null) {
                    OutlinedButton(
                        onClick = { askDelete = true },
                        shape = CircleShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(painterResource(R.drawable.ms_delete), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_delete))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = allValid,
                onClick = {
                    // For INSERT, omit empty PK auto-increment columns marked null only if they have PK + int affinity
                    val edits = states.map { st ->
                        if (isNew && st.column.pk && st.isNull) DbColumnEdit(st.column.name, "skip")
                        else st.toEdit()
                    }
                    onSave(edits)
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Raw SQL query runner dialog with confirmation before write statements. */
@Composable
fun SqlQueryDialog(
    tableName: String?,
    running: Boolean,
    result: DbExecResult?,
    error: String?,
    onDismiss: () -> Unit,
    onRun: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var sql by remember(tableName) {
        mutableStateOf(if (tableName != null) "SELECT * FROM \"$tableName\" LIMIT 25;" else "SELECT name, type FROM sqlite_master ORDER BY name;")
    }
    var confirmWrite by remember { mutableStateOf(false) }

    if (confirmWrite) {
        AlertDialog(
            onDismissRequest = { confirmWrite = false },
            icon = { Icon(painterResource(R.drawable.ms_warning), null, tint = LocalMiExtras.current.saffron) },
            title = { Text(stringResource(R.string.de_sql_write_warn_title)) },
            text = { Text(stringResource(R.string.de_sql_write_warn_body)) },
            confirmButton = {
                Button(
                    onClick = { confirmWrite = false; onRun(sql) },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError),
                ) { Text(stringResource(R.string.de_sql_run)) }
            },
            dismissButton = { TextButton({ confirmWrite = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ms_terminal), null, tint = c.primary) },
        title = { Text(stringResource(R.string.de_sql_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tableName != null) {
                        FilterChip(
                            selected = false,
                            onClick = { sql = "SELECT * FROM \"$tableName\" LIMIT 25;" },
                            label = { Text("SELECT", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = false,
                            onClick = { sql = "SELECT COUNT(*) AS count FROM \"$tableName\";" },
                            label = { Text("COUNT", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = false,
                            onClick = { sql = "PRAGMA table_info(\"$tableName\");" },
                            label = { Text("SCHEMA", style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = { sql = "SELECT name, type FROM sqlite_master ORDER BY name;" },
                        label = { Text("TABLES", style = MaterialTheme.typography.labelSmall) },
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = sql,
                        onValueChange = { sql = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
                if (!error.isNullOrBlank()) {
                    Surface(color = c.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(error, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = c.onErrorContainer)
                    }
                }
                if (result != null) {
                    if (result.mode == "exec") {
                        Surface(color = c.tertiaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(R.string.de_sql_affected, result.affected.coerceAtLeast(0)),
                                Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.onTertiaryContainer,
                            )
                        }
                    } else {
                        Text(
                            stringResource(R.string.de_sql_rows, result.rows.size) + if (result.truncated) " (truncated)" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.tertiary,
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerHigh).horizontalScroll(rememberScrollState()),
                            ) {
                                Row(Modifier.background(c.surfaceContainerHighest).padding(horizontal = 8.dp, vertical = 6.dp)) {
                                    result.columns.forEach { col ->
                                        Text(
                                            col.name,
                                            modifier = Modifier.width(110.dp).padding(end = 8.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                result.rows.take(50).forEach { row ->
                                    Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                                        row.cells.forEach { cell ->
                                            Text(
                                                if (cell.type == "null") "NULL" else (cell.value ?: ""),
                                                modifier = Modifier.width(110.dp).padding(end = 8.dp),
                                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                                color = if (cell.type == "null") c.onSurfaceVariant.copy(alpha = 0.6f) else c.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !running && sql.isNotBlank(),
                onClick = {
                    if (DataEditorClient.isReadOnlySql(sql)) onRun(sql) else confirmWrite = true
                },
            ) {
                Text(stringResource(if (running) R.string.de_loading else R.string.de_sql_run))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
