package com.milad.micloner.ui.data

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.data.DbFileInfo
import com.milad.micloner.core.data.DbQueryResult
import com.milad.micloner.core.data.DbRow
import com.milad.micloner.core.data.DbTableInfo
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras

@Composable
fun DbEditorTab(
    dbs: List<DbFileInfo>,
    selectedDb: DbFileInfo?,
    tables: List<DbTableInfo>,
    selectedTable: DbTableInfo?,
    query: DbQueryResult?,
    loading: Boolean,
    error: String?,
    onSelectDb: (DbFileInfo) -> Unit,
    onSelectTable: (DbTableInfo) -> Unit,
    onPageChange: (newOffset: Int) -> Unit,
    onRowClick: (DbRow) -> Unit,
    onOpenSql: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var showSystem by remember { mutableStateOf(false) }
    val visibleTables = remember(tables, showSystem) {
        if (showSystem) tables else tables.filter { !it.system }
    }
    val hasSystem = remember(tables) { tables.any { it.system } }
    val hScroll = rememberScrollState()

    Column(Modifier.fillMaxSize()) {
        // DB file chips
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            dbs.forEach { db ->
                val selected = selectedDb?.root == db.root && selectedDb.name == db.name
                FilterChip(
                    selected = selected,
                    onClick = { onSelectDb(db) },
                    leadingIcon = if (db.encrypted) {
                        { Icon(painterResource(R.drawable.ms_lock), null, Modifier.size(16.dp), tint = LocalMiExtras.current.saffron) }
                    } else null,
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                db.name,
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                                maxLines = 1,
                            )
                            Text(
                                Formatter.formatShortFileSize(ctx, db.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
                            )
                            if (db.hasWal) {
                                Text("WAL", style = MaterialTheme.typography.labelSmall, color = LocalMiExtras.current.saffron)
                            }
                            if (db.root == "de") {
                                Text("DE", style = MaterialTheme.typography.labelSmall, color = c.primary)
                            }
                        }
                    },
                )
            }
            if (selectedDb != null && selectedDb.validSqlite) {
                OutlinedButton(
                    onClick = onOpenSql,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(painterResource(R.drawable.ms_terminal), null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("SQL", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Table selector chips
        if (selectedDb != null && selectedDb.validSqlite && (visibleTables.isNotEmpty() || hasSystem)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visibleTables.forEach { t ->
                    val selected = selectedTable?.name == t.name
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTable(t) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    t.name,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                    maxLines = 1,
                                )
                                if (t.isView) {
                                    Text("VIEW", style = MaterialTheme.typography.labelSmall, color = Brand.Firouzeh)
                                } else if (t.rowCount >= 0) {
                                    Text(
                                        t.rowCount.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                    )
                }
                if (hasSystem) {
                    FilterChip(
                        selected = showSystem,
                        onClick = { showSystem = !showSystem },
                        label = { Text(stringResource(R.string.de_show_system_tables), style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        }

        when {
            !error.isNullOrBlank() -> EditorStateCard(R.drawable.ms_warning, stringResource(R.string.de_error_title), error, isError = true)
            selectedDb == null && dbs.isEmpty() && !loading -> EditorStateCard(
                R.drawable.ms_database,
                stringResource(R.string.de_no_dbs_title),
                stringResource(R.string.de_no_dbs_body),
            )
            selectedDb?.encrypted == true -> EditorStateCard(
                R.drawable.ms_encrypted,
                stringResource(R.string.de_encrypted_title),
                stringResource(R.string.de_encrypted_db_body),
            )
            selectedDb != null && !selectedDb.validSqlite -> EditorStateCard(
                R.drawable.ms_warning,
                stringResource(R.string.de_invalid_db_title),
                stringResource(R.string.de_invalid_db_body),
            )
            selectedTable == null && !loading -> EditorStateCard(
                R.drawable.ms_database,
                stringResource(R.string.de_no_tables_title),
                stringResource(R.string.de_no_tables_body),
            )
            query != null -> {
                // Pagination + info bar
                val start = if (query.totalRows == 0L) 0 else query.offset + 1
                val end = (query.offset + query.rows.size).coerceAtMost(query.totalRows.toInt())
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.de_rows_range, start, end, query.totalRows) +
                            if (query.truncated) " · ${stringResource(R.string.de_truncated_hint)}" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            enabled = query.offset > 0 && !loading,
                            onClick = { onPageChange((query.offset - query.limit).coerceAtLeast(0)) },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp),
                        ) { Text(stringResource(R.string.de_prev), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(
                            enabled = query.offset + query.rows.size < query.totalRows && !loading,
                            onClick = { onPageChange(query.offset + query.limit) },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp),
                        ) { Text(stringResource(R.string.de_next), style = MaterialTheme.typography.labelSmall) }
                    }
                }

                if (query.rows.isEmpty() && !loading) {
                    EditorStateCard(
                        R.drawable.ms_database,
                        stringResource(R.string.de_empty_table_title),
                        stringResource(R.string.de_empty_table_body),
                    )
                } else {
                    // Spreadsheet table
                    val colWidth = 148.dp
                    val idxWidth = 56.dp
                    val tableWidth = idxWidth + (colWidth * query.columns.size.coerceAtLeast(1)) + 16.dp
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Surface(
                            color = c.surfaceContainerLow,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp).padding(bottom = 84.dp),
                        ) {
                            Column(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
                                // Header row
                                Row(
                                    Modifier.width(tableWidth).background(c.surfaceContainerHighest).padding(vertical = 10.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "#",
                                        modifier = Modifier.width(idxWidth).padding(horizontal = 4.dp),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                                        color = c.onSurfaceVariant,
                                    )
                                    query.columns.forEach { col ->
                                        Column(Modifier.width(colWidth).padding(horizontal = 6.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(
                                                    col.name,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                                                    color = c.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (col.pk) {
                                                    Text("PK", style = MaterialTheme.typography.labelSmall, color = LocalMiExtras.current.saffron)
                                                }
                                            }
                                            if (col.type.isNotBlank()) {
                                                Text(
                                                    col.type,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                    color = c.onSurfaceVariant.copy(alpha = 0.7f),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(Modifier.width(tableWidth), color = c.outlineVariant.copy(alpha = 0.45f))
                                LazyColumn(Modifier.width(tableWidth).weight(1f)) {
                                    itemsIndexed(query.rows, key = { i, r -> "${r.rowid ?: i}_$i" }) { i, row ->
                                        val bg = if (i % 2 == 0) c.surfaceContainerLow else c.surfaceContainer.copy(alpha = 0.55f)
                                        val editable = !query.isView && query.hasRowid && row.rowid != null
                                        Row(
                                            Modifier.width(tableWidth).background(bg)
                                                .clickable(enabled = editable) { onRowClick(row) }
                                                .padding(vertical = 10.dp, horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                (row.rowid ?: (query.offset + i + 1L)).toString(),
                                                modifier = Modifier.width(idxWidth).padding(horizontal = 4.dp),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = c.primary.copy(alpha = 0.85f),
                                                maxLines = 1,
                                            )
                                            row.cells.forEach { cell ->
                                                Box(Modifier.width(colWidth).padding(horizontal = 6.dp)) {
                                                    when (cell.type) {
                                                        "null" -> Text(
                                                            "NULL",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontStyle = FontStyle.Italic),
                                                            color = c.onSurfaceVariant.copy(alpha = 0.55f),
                                                        )
                                                        "blob" -> Text(
                                                            cell.value ?: "<BLOB>",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                            color = LocalMiExtras.current.saffron,
                                                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(LocalMiExtras.current.saffron.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp),
                                                        )
                                                        "int", "real" -> Text(
                                                            cell.value ?: "",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                                            color = Brand.Firouzeh,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        else -> Text(
                                                            cell.value ?: "",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                                            color = c.onSurface,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        HorizontalDivider(Modifier.width(tableWidth), color = c.outlineVariant.copy(alpha = 0.22f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
