package com.milad.micloner.ui.data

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.data.PrefEntry
import com.milad.micloner.core.data.PrefType
import com.milad.micloner.core.data.PrefsFileData
import com.milad.micloner.core.data.PrefsFileInfo
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras

@Composable
fun PrefsEditorTab(
    files: List<PrefsFileInfo>,
    selectedFile: PrefsFileInfo?,
    data: PrefsFileData?,
    search: String,
    loading: Boolean,
    error: String?,
    onSelectFile: (PrefsFileInfo) -> Unit,
    onNewFile: () -> Unit,
    onEditEntry: (PrefEntry) -> Unit,
    onToggleBoolean: (PrefEntry, Boolean) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val filtered = remember(data, search) {
        val entries = data?.entries ?: emptyList()
        if (search.isBlank()) entries
        else {
            val q = search.trim()
            entries.filter {
                it.key.contains(q, ignoreCase = true) ||
                    it.preview.contains(q, ignoreCase = true) ||
                    it.type.badge.contains(q, ignoreCase = true)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // File selector chips
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            files.forEach { file ->
                val selected = selectedFile?.root == file.root && selectedFile.name == file.name
                FilterChip(
                    selected = selected,
                    onClick = { onSelectFile(file) },
                    leadingIcon = if (file.encrypted) {
                        { Icon(painterResource(R.drawable.ms_lock), null, Modifier.size(16.dp), tint = LocalMiExtras.current.saffron) }
                    } else null,
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                file.displayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                            )
                            if (file.root == "de") {
                                Text("DE", style = MaterialTheme.typography.labelSmall, color = c.primary)
                            } else if (file.entryCount >= 0) {
                                Text(
                                    file.entryCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
                                )
                            }
                        }
                    },
                )
            }
            OutlinedButton(onClick = onNewFile, shape = CircleShape, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Icon(painterResource(R.drawable.ms_add), null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.de_new_file_short), style = MaterialTheme.typography.labelMedium)
            }
        }

        when {
            !error.isNullOrBlank() -> EditorStateCard(R.drawable.ms_warning, stringResource(R.string.de_error_title), error, isError = true)
            selectedFile == null && files.isEmpty() && !loading -> EditorStateCard(
                R.drawable.ms_settings,
                stringResource(R.string.de_no_prefs_title),
                stringResource(R.string.de_no_prefs_body),
            )
            data?.encrypted == true || selectedFile?.encrypted == true -> EditorStateCard(
                R.drawable.ms_encrypted,
                stringResource(R.string.de_encrypted_title),
                stringResource(R.string.de_encrypted_prefs_body),
            )
            selectedFile?.tooLarge == true -> EditorStateCard(
                R.drawable.ms_warning,
                stringResource(R.string.de_too_large_title),
                stringResource(R.string.de_too_large_body),
            )
            filtered.isEmpty() && !loading -> EditorStateCard(
                R.drawable.ms_search,
                stringResource(if (search.isBlank()) R.string.de_empty_prefs_title else R.string.de_no_matches_title),
                stringResource(if (search.isBlank()) R.string.de_empty_prefs_body else R.string.de_no_matches_body),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.key }) { entry ->
                    PrefEntryCard(
                        entry = entry,
                        onClick = { onEditEntry(entry) },
                        onToggleBoolean = { checked -> onToggleBoolean(entry, checked) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PrefEntryCard(
    entry: PrefEntry,
    onClick: () -> Unit,
    onToggleBoolean: (Boolean) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val badgeColor = typeBadgeColor(entry.type)
    Surface(
        color = c.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            entry.key,
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                            color = c.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Box(
                            Modifier.clip(RoundedCornerShape(6.dp)).background(badgeColor.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                entry.type.badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium),
                                color = badgeColor,
                            )
                        }
                    }
                    if (entry.type == PrefType.BOOLEAN) {
                        Text(
                            if (entry.value.equals("true", true)) "true" else "false",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (entry.value.equals("true", true)) c.tertiary else c.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            entry.preview.ifEmpty { "\"\"" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = if (entry.preview.isEmpty()) c.onSurfaceVariant.copy(alpha = 0.6f) else c.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (entry.type == PrefType.BOOLEAN) {
                    Switch(
                        checked = entry.value.equals("true", true),
                        onCheckedChange = onToggleBoolean,
                        colors = SwitchDefaults.colors(checkedTrackColor = Brand.Firouzeh),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ms_edit),
                        contentDescription = null,
                        tint = c.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun typeBadgeColor(type: PrefType): Color {
    val c = MaterialTheme.colorScheme
    return when (type) {
        PrefType.STRING -> Brand.Firouzeh
        PrefType.BOOLEAN -> c.tertiary
        PrefType.INT -> Color(0xFF60A5FA)
        PrefType.LONG -> Color(0xFF818CF8)
        PrefType.FLOAT -> Brand.Saffron
        PrefType.STRING_SET -> Color(0xFFF472B6)
    }
}

@Composable
internal fun EditorStateCard(
    icon: Int,
    title: String,
    body: String,
    isError: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(16.dp)) {
        Surface(
            color = if (isError) c.errorContainer else c.surfaceContainerLow,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painterResource(icon),
                    null,
                    tint = if (isError) c.onErrorContainer else c.primary,
                    modifier = Modifier.size(34.dp),
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isError) c.onErrorContainer else c.onSurface,
                )
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) c.onErrorContainer.copy(alpha = 0.85f) else c.onSurfaceVariant,
                )
            }
        }
    }
}
