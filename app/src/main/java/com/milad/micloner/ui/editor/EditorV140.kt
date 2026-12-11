package com.milad.micloner.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.core.TrackerScan
import com.milad.micloner.engine.CloneOptionsPatcher
import com.milad.micloner.ui.components.LtrText

/** A radio choice row: title + description, whole row clickable (48dp+ target). */
@Composable
fun RadioChoice(selected: Boolean, title: Int, desc: Int?, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (selected) c.secondaryContainer.copy(alpha = 0.55f) else c.surfaceContainerLow)
            .clickable(onClick = onClick).semantics { role = Role.RadioButton }.padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            desc?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
        }
    }
}

/**
 * v1.4.0 research/11: the two Lucky Patcher rebuild strategies + its "Change sharedUserId" option, adapted.
 * "Full" = Mi Cloner's engine (manifest + arsc + classified dex/res-xml rewrite + helper). "Manifest only" = rename in the
 * manifest only — a fallback for apps the deep rewrite upsets (no data export, no device profile, no in-clone options).
 */
@Composable
fun CloneMethodSection(o: CloneOptions, set: (CloneOptions) -> Unit) {
    CollapsibleSection("method", stringResource(R.string.sec_method), R.drawable.ms_science, changed = o.manifestOnly || o.sharedUser != "remove",
        summary = if (o.manifestOnly) stringResource(R.string.method_manifest_only) else null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RadioChoice(!o.manifestOnly, R.string.method_full, R.string.method_full_desc) { set(o.copy(manifestOnly = false)) }
            RadioChoice(o.manifestOnly, R.string.method_manifest_only, R.string.method_manifest_only_desc) { set(o.copy(manifestOnly = true)) }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.shared_user_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            RadioChoice(o.sharedUser == "remove", R.string.shared_user_remove, R.string.shared_user_remove_desc) { set(o.copy(sharedUser = "remove")) }
            RadioChoice(o.sharedUser == "rename", R.string.shared_user_rename, R.string.shared_user_rename_desc) { set(o.copy(sharedUser = "rename")) }
            RadioChoice(o.sharedUser == "keep", R.string.shared_user_keep, R.string.shared_user_keep_desc) { set(o.copy(sharedUser = "keep")) }
        }
    }
}

/**
 * v1.4.0 #26 component editor + #8 tracker/library scan. Lists the original's components (read-only scan of the
 * installed app); the user can disable them at build time. Trackers found by the scan can be disabled in one tap.
 */
@Composable
fun ComponentsSection(sourcePackage: String?, sourceApk: String?, o: CloneOptions, set: (CloneOptions) -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scan by androidx.compose.runtime.produceState<TrackerScan.Result?>(null, sourcePackage, sourceApk) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { TrackerScan.scan(ctx, sourcePackage, sourceApk) }.getOrNull() }
    }
    var showAll by remember { mutableStateOf(false) }
    CollapsibleSection("components", stringResource(R.string.sec_components), R.drawable.ms_extension, changed = o.disabledComponents.isNotEmpty(),
        summary = if (o.disabledComponents.isNotEmpty()) stringResource(R.string.components_disabled_n, o.disabledComponents.size) else null) {
        val scan = scan
        if (scan == null) { Text(stringResource(R.string.components_none), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall); return@CollapsibleSection }
        // trackers / libraries
        Text(stringResource(R.string.trackers_title), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        if (scan.libraries.isEmpty()) Text(stringResource(R.string.trackers_none), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        scan.libraries.forEach { lib ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (lib.tracker) c.error else c.tertiary))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(lib.name, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(if (lib.tracker) R.string.lib_kind_tracker else R.string.lib_kind_library) +
                        if (lib.components.isNotEmpty()) " · " + stringResource(R.string.lib_components_n, lib.components.size) else "",
                        style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                }
                if (lib.components.isNotEmpty()) {
                    val allOff = lib.components.all { it in o.disabledComponents }
                    TextButton(onClick = {
                        set(o.copy(disabledComponents = if (allOff) o.disabledComponents - lib.components.toSet() else o.disabledComponents + lib.components))
                    }) { Text(stringResource(if (allOff) R.string.lib_enable else R.string.lib_disable)) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.components_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        val list = scan.components.filterNot { CloneOptionsPatcher.isProtectedComponent(it.name) }
        val shown = if (showAll) list else list.take(12)
        shown.forEach { comp ->
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable {
                set(o.copy(disabledComponents = if (comp.name in o.disabledComponents) o.disabledComponents - comp.name else o.disabledComponents + comp.name))
            }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = comp.name !in o.disabledComponents, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(comp.name.substringAfterLast('.') + "  ·  " + stringResource(comp.kindLabel), style = MaterialTheme.typography.bodyMedium)
                    LtrText(comp.name)
                }
                if (comp.launcher) Icon(painterResource(R.drawable.ms_apps), stringResource(R.string.comp_launcher), tint = c.primary, modifier = Modifier.size(18.dp))
            }
        }
        if (!showAll && list.size > 12) TextButton(onClick = { showAll = true }) { Text(stringResource(R.string.permissions_show_all, list.size)) }
        if (o.disabledComponents.any { n -> scan.components.any { it.name == n && it.launcher } }) {
            Text(stringResource(R.string.components_warn_launcher), style = MaterialTheme.typography.bodySmall, color = c.error)
        }
    }
}
