package com.milad.micloner.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.engine.PermissionCatalog
import com.milad.micloner.engine.PermissionCatalog.Group
import com.milad.micloner.engine.PermissionCatalog.Risk
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.LtrText

/** v1.4.0: friendly name + icon per permission group. */
private data class GroupLook(val title: Int, val icon: Int, val tint: Color)

@Composable
private fun groupLook(g: Group): GroupLook {
    val c = MaterialTheme.colorScheme
    return when (g) {
        Group.CAMERA -> GroupLook(R.string.pg_camera, R.drawable.ms_photo_camera, Color(0xFF7C4DFF))
        Group.LOCATION -> GroupLook(R.string.pg_location, R.drawable.ms_location_on, Color(0xFF00B686))
        Group.MICROPHONE -> GroupLook(R.string.pg_microphone, R.drawable.ms_mic, Color(0xFFFF5C8A))
        Group.CONTACTS -> GroupLook(R.string.pg_contacts, R.drawable.ms_contacts, Color(0xFF2F80ED))
        Group.SMS -> GroupLook(R.string.pg_sms, R.drawable.ms_sms, Color(0xFF00A3FF))
        Group.PHONE -> GroupLook(R.string.pg_phone, R.drawable.ms_call, Color(0xFF34C759))
        Group.MEDIA -> GroupLook(R.string.pg_media, R.drawable.ms_perm_media, Color(0xFFFF9F0A))
        Group.CALENDAR -> GroupLook(R.string.pg_calendar, R.drawable.ms_calendar_month, Color(0xFFE5484D))
        Group.SENSORS -> GroupLook(R.string.pg_sensors, R.drawable.ms_sensors, Color(0xFFBF5AF2))
        Group.NEARBY -> GroupLook(R.string.pg_nearby, R.drawable.ms_bluetooth, Color(0xFF0A84FF))
        Group.NOTIFICATIONS -> GroupLook(R.string.pg_notifications, R.drawable.ms_notifications, Color(0xFFFFB300))
        Group.NETWORK -> GroupLook(R.string.pg_network, R.drawable.ms_public, Color(0xFF14B8A6))
        Group.OVERLAY -> GroupLook(R.string.pg_overlay, R.drawable.ms_layers, Color(0xFFEC4899))
        Group.ACCOUNTS -> GroupLook(R.string.pg_accounts, R.drawable.ms_account_circle, Color(0xFF6366F1))
        Group.BACKGROUND -> GroupLook(R.string.pg_background, R.drawable.ms_schedule, c.onSurfaceVariant)
        Group.OTHER -> GroupLook(R.string.pg_other, R.drawable.ms_more_horiz, c.outline)
    }
}

/** Per permission: Keep, Remove (from the manifest) or Revoke (runtime, through Shizuku — manifest untouched). */
enum class PermChoice { KEEP, REMOVE, REVOKE }

@Composable
fun PermissionsCard(
    perms: List<String>,
    removed: Set<String>,
    revoked: Set<String>,
    shizukuReady: Boolean,
    onChoice: (String, PermChoice) -> Unit,
    changedExtra: Boolean = false,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val groups = remember(perms) {
        perms.distinct().groupBy { PermissionCatalog.group(it) }.toSortedMap(compareBy { it.ordinal })
    }
    val changed = removed.isNotEmpty() || revoked.isNotEmpty() || changedExtra
    val summary = buildList {
        if (removed.isNotEmpty()) add(stringResource(R.string.permissions_removed, removed.size))
        if (revoked.isNotEmpty()) add(stringResource(R.string.perm_revoked_n, revoked.size))
    }.joinToString(" · ").ifEmpty { null }
    CollapsibleSection("perms", stringResource(R.string.section_permissions), R.drawable.ms_key, changed = changed, summary = summary) {
        if (groups.isEmpty()) {
            Text(stringResource(R.string.permissions_none), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            extra(); return@CollapsibleSection
        }
        Text(stringResource(R.string.perm_hint_v14), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            groups.forEach { (g, list) ->
                PermGroupCard(g, list, removed, revoked, shizukuReady, onChoice) { p -> graph.apps.permissionLabel(p) }
            }
        }
        // Warnings for what is about to be removed.
        val offline = removed.any { PermissionCatalog.risk(it) == Risk.OFFLINE }
        val crash = removed.filter { PermissionCatalog.risk(it) == Risk.MAY_CRASH }
        if (offline || crash.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.errorContainer.copy(alpha = 0.55f)).padding(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(painterResource(R.drawable.ms_warning), null, tint = c.onErrorContainer, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    if (offline) Text(stringResource(R.string.perm_warn_offline), style = MaterialTheme.typography.bodySmall, color = c.onErrorContainer)
                    if (crash.isNotEmpty()) Text(
                        stringResource(R.string.perm_warn_crash, crash.joinToString { it.substringAfterLast('.') }),
                        style = MaterialTheme.typography.bodySmall, color = c.onErrorContainer,
                    )
                }
            }
        }
        extra()
    }
}

@Composable
private fun PermGroupCard(
    g: Group,
    list: List<String>,
    removed: Set<String>,
    revoked: Set<String>,
    shizukuReady: Boolean,
    onChoice: (String, PermChoice) -> Unit,
    label: (String) -> String?,
) {
    val c = MaterialTheme.colorScheme
    val look = groupLook(g)
    var open by rememberSaveable(g) { mutableStateOf(false) }
    val keptCount = list.count { it !in removed }
    val state = when (keptCount) { list.size -> ToggleableState.On; 0 -> ToggleableState.Off; else -> ToggleableState.Indeterminate }
    val bg by animateColorAsState(if (keptCount < list.size) c.secondaryContainer.copy(alpha = 0.6f) else c.surfaceContainerHigh, spring(stiffness = 700f), label = "pg")
    val chevron by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "chev")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(bg)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(look.tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(look.icon), null, tint = look.tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(look.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.perm_group_kept, keptCount, list.size), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            Icon(painterResource(R.drawable.ms_arrow_down), null, modifier = Modifier.graphicsLayer { rotationZ = chevron }, tint = c.onSurfaceVariant)
            TriStateCheckbox(
                state = state,
                onClick = {
                    val keepAll = state != ToggleableState.On
                    list.forEach { onChoice(it, if (keepAll) PermChoice.KEEP else PermChoice.REMOVE) }
                },
                modifier = Modifier.semantics { contentDescription = "group" },
            )
        }
        AnimatedVisibility(open, enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                list.sorted().forEach { p -> PermRow(p, label(p), removed, revoked, shizukuReady, onChoice) }
            }
        }
    }
}

@Composable
private fun PermRow(p: String, label: String?, removed: Set<String>, revoked: Set<String>, shizukuReady: Boolean, onChoice: (String, PermChoice) -> Unit) {
    val c = MaterialTheme.colorScheme
    val risk = PermissionCatalog.risk(p)
    val runtime = PermissionCatalog.isRuntime(p)
    val choice = when (p) { in removed -> PermChoice.REMOVE; in revoked -> PermChoice.REVOKE; else -> PermChoice.KEEP }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerLowest).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label?.replaceFirstChar { it.uppercase() } ?: p.substringAfterLast('.'), style = MaterialTheme.typography.bodyMedium)
                LtrText(p)
            }
            val (rt, rc) = when (risk) {
                Risk.DENIED -> R.string.perm_risk_denied to c.tertiary
                Risk.OFFLINE -> R.string.perm_risk_offline to c.error
                Risk.MAY_CRASH -> R.string.perm_risk_crash to c.error
                Risk.LOW -> R.string.perm_risk_low to c.onSurfaceVariant
            }
            Text(
                stringResource(rt), style = MaterialTheme.typography.labelSmall, color = rc,
                modifier = Modifier.clip(CircleShape).background(rc.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        val options = buildList { add(PermChoice.KEEP); add(PermChoice.REMOVE); if (runtime) add(PermChoice.REVOKE) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().heightIn(min = 40.dp)) {
            options.forEachIndexed { i, o ->
                SegmentedButton(
                    selected = choice == o,
                    onClick = { onChoice(p, o) },
                    enabled = o != PermChoice.REVOKE || shizukuReady || choice == PermChoice.REVOKE,
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {},
                ) {
                    Text(
                        stringResource(when (o) { PermChoice.KEEP -> R.string.perm_keep; PermChoice.REMOVE -> R.string.perm_remove; PermChoice.REVOKE -> R.string.perm_revoke }),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    )
                }
            }
        }
        if (runtime && !shizukuReady && choice != PermChoice.REVOKE) {
            Text(stringResource(R.string.perm_revoke_needs_shizuku), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}
