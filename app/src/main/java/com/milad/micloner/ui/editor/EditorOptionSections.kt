package com.milad.micloner.ui.editor

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.core.PostInstall
import com.milad.micloner.engine.ManifestScan
import com.milad.micloner.installer.ShizukuBridge

/** Collapsible editor section: icon, title, one-line summary, a "changed" dot, spring expand. */
@Composable
fun CollapsibleSection(
    key: String,
    title: String,
    icon: Int,
    changed: Boolean = false,
    summary: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var open by rememberSaveable(key) { mutableStateOf(initiallyExpanded) }
    val rot by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "chev")
    // v1.5.0 #71: the editor search opens + scrolls to this section
    val anchor = rememberSectionAnchor(key) { open = true }
    Surface(shape = MaterialTheme.shapes.large, color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth().then(anchor)) {
        Column(Modifier.animateContentSize(spring(dampingRatio = 0.9f, stiffness = 500f))) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), null, tint = c.onSecondaryContainer, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        if (changed) {
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.size(8.dp).clip(CircleShape).background(c.tertiary))
                        }
                    }
                    if (summary != null && !open) Text(summary, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Icon(painterResource(R.drawable.ms_arrow_down), null, tint = c.onSurfaceVariant, modifier = Modifier.graphicsLayer { rotationZ = rot })
            }
            AnimatedVisibility(open, enter = expandVertically(spring(dampingRatio = 0.9f, stiffness = 420f)) + fadeIn(), exit = shrinkVertically(spring(stiffness = 600f)) + fadeOut()) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) { content() }
            }
        }
    }
}

@Composable
fun SmallChip(text: String, warn: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Text(
        text, style = MaterialTheme.typography.labelSmall, maxLines = if (warn) 4 else 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        color = if (warn) c.onErrorContainer else c.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
            .clip(if (warn) RoundedCornerShape(10.dp) else CircleShape)
            .background(if (warn) c.errorContainer else c.surfaceContainerHighest)
            .padding(horizontal = 8.dp, vertical = if (warn) 4.dp else 2.dp),
    )
}

/** Switch row with optional status chip; [blocked] = reason it can't be used (row disabled). */
@Composable
fun OptRow(title: Int, desc: Int?, checked: Boolean, onChange: (Boolean) -> Unit, blocked: String? = null, chip: String? = null, warn: String? = null) {
    val c = MaterialTheme.colorScheme
    val enabled = blocked == null
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge, color = if (enabled) c.onSurface else c.onSurfaceVariant)
            if (desc != null) Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            (blocked ?: chip)?.let { SmallChip(it) }
            warn?.let { SmallChip(it, warn = true) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked && enabled, onCheckedChange = onChange, enabled = enabled)
    }
}

// ---- presets ----------------------------------------------------------------------------------------------------

enum class EditorPreset(val label: Int) { RECOMMENDED(R.string.preset_recommended), HARDENED(R.string.preset_hardened), QUIET(R.string.preset_quiet) }

class PresetResult(val options: CloneOptions, val addRemoved: Set<String>, val disableBackup: Boolean?, val ownKey: Boolean?)

fun applyPreset(p: EditorPreset, o: CloneOptions, perms: List<String>): PresetResult {
    val privacyPerms = (listOf(AD_ID) + PRIVACY_PHONE).filter { it in perms }.toSet()
    return when (p) {
        EditorPreset.RECOMMENDED -> PresetResult(o.copy(analyticsOff = true, hideOtherApps = true), privacyPerms, null, null)
        EditorPreset.HARDENED -> PresetResult(
            o.copy(analyticsOff = true, hideOtherApps = true, privateComponents = true, noSharedStorage = true, noBootStart = true),
            privacyPerms, true, true,
        )
        EditorPreset.QUIET -> PresetResult(
            o.copy(shareMenu = false, textMenu = false, appShortcuts = false, widgets = false, qsTiles = false, battery = "restricted"),
            emptySet(), null, null,
        )
    }
}

fun presetActive(p: EditorPreset, o: CloneOptions, removed: Set<String>, perms: List<String>, disableBackup: Boolean): Boolean {
    val r = applyPreset(p, o, perms)
    return r.options == o && removed.containsAll(r.addRemoved) && (r.disableBackup == null || r.disableBackup == disableBackup)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OptionPresetRow(active: (EditorPreset) -> Boolean, onApply: (EditorPreset) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column {
        Text(stringResource(R.string.presets_title), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorPreset.entries.forEach { p ->
                val on = active(p)
                FilterChip(
                    selected = on, onClick = { onApply(p) }, shape = CircleShape,
                    label = { Text(stringResource(p.label)) },
                    leadingIcon = { Icon(painterResource(if (on) R.drawable.ms_check else R.drawable.ms_shield), null, Modifier.size(18.dp)) },
                )
            }
        }
    }
}

// ---- sections -----------------------------------------------------------------------------------------------------

private val sdk get() = Build.VERSION.SDK_INT

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeMenusSection(
    o: CloneOptions, set: (CloneOptions) -> Unit, scan: ManifestScan?, deep: Boolean,
    recents: Boolean, onRecents: (Boolean) -> Unit, linkMode: Int, onLinkMode: (Int) -> Unit,
) {
    val d = CloneOptions.NEW
    val changed = o.hideIcon || o.pinShortcut || !o.shareMenu || !o.textMenu || !o.appShortcuts || !o.widgets || !o.qsTiles || o.autoRemoveRecents || recents || o.showWhenLocked || o.tvMode
    val noEffect = stringResource(R.string.chip_no_effect)
    CollapsibleSection("home", stringResource(R.string.sec_home), R.drawable.ms_apps, changed) {
        OptRow(R.string.opt_hide_icon, R.string.opt_hide_icon_desc, o.hideIcon, { set(o.copy(hideIcon = it)) })
        OptRow(R.string.opt_pin_shortcut, R.string.opt_pin_shortcut_desc, o.pinShortcut, { set(o.copy(pinShortcut = it)) })
        OptRow(R.string.opt_share_menu, R.string.opt_share_menu_desc, o.shareMenu, { set(o.copy(shareMenu = it)) }, blocked = noEffect.takeIf { scan != null && !scan.hasShare })
        OptRow(R.string.opt_text_menu, R.string.opt_text_menu_desc, o.textMenu, { set(o.copy(textMenu = it)) }, blocked = noEffect.takeIf { scan != null && !scan.hasProcessText })
        OptRow(R.string.opt_app_shortcuts, R.string.opt_app_shortcuts_desc, o.appShortcuts, { set(o.copy(appShortcuts = it)) },
            blocked = noEffect.takeIf { scan != null && !scan.hasShortcuts })
        OptRow(R.string.opt_widgets, R.string.opt_widgets_desc, o.widgets, { set(o.copy(widgets = it)) }, blocked = noEffect.takeIf { scan != null && !scan.hasWidgets })
        OptRow(R.string.opt_qs_tiles, R.string.opt_qs_tiles_desc, o.qsTiles, { set(o.copy(qsTiles = it)) }, blocked = noEffect.takeIf { scan != null && !scan.hasTiles })
        OptRow(R.string.opt_recents, R.string.opt_recents_desc, recents, onRecents)
        OptRow(R.string.opt_auto_remove_recents, R.string.opt_auto_remove_recents_desc, o.autoRemoveRecents, { set(o.copy(autoRemoveRecents = it)) })
        OptRow(R.string.opt_show_when_locked, R.string.opt_show_when_locked_desc, o.showWhenLocked, { set(o.copy(showWhenLocked = it)) })
        OptRow(R.string.opt_tv_mode, R.string.opt_tv_mode_desc, o.tvMode, { set(o.copy(tvMode = it)) })
        Spacer(Modifier.height(8.dp))
        // v1.4.0: link handling moved to the Network section.
        if (d == o) Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkModeRow(linkMode: Int, onLinkMode: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Text(stringResource(R.string.links_title), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    val links = listOf(com.milad.micloner.engine.ManifestTweaks.LINKS_KEEP to R.string.links_keep,
        com.milad.micloner.engine.ManifestTweaks.LINKS_STRIP_VERIFIED to R.string.links_verified,
        com.milad.micloner.engine.ManifestTweaks.LINKS_STRIP_ALL to R.string.links_all)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        links.forEachIndexed { i, (v, res) ->
            SegmentedButton(selected = linkMode == v, onClick = { onLinkMode(v) }, shape = SegmentedButtonDefaults.itemShape(i, links.size), icon = {}) {
                Text(stringResource(res), maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    Text(
        stringResource(when (linkMode) {
            com.milad.micloner.engine.ManifestTweaks.LINKS_KEEP -> R.string.links_keep_desc
            com.milad.micloner.engine.ManifestTweaks.LINKS_STRIP_ALL -> R.string.links_all_desc
            else -> R.string.links_verified_desc
        }),
        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
fun PrivacySection(
    o: CloneOptions, set: (CloneOptions) -> Unit, scan: ManifestScan?, perms: List<String>, removed: Set<String>,
    onToggleGroup: (List<String>, Boolean) -> Unit,
    top: @Composable ColumnScope.() -> Unit = {},
) {
    val privacyChanged = (listOf(AD_ID) + PRIVACY_PHONE + PRIVACY_LOCATION + PRIVACY_WIFI).any { it in removed }
    val changed = privacyChanged || o.hideOtherApps || o.analyticsOff || o.noScreenshots || o.privateComponents || o.noSharedStorage ||
        o.allowScreenshots || o.hideRecentsPreview || o.noAutofill || o.privateClipboard || o.spoofAndroidId || o.fakeLocation
    CollapsibleSection("privacy", stringResource(R.string.section_privacy), R.drawable.ms_shield, changed) {
        Text(stringResource(R.string.privacy_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        top()
        val groups = listOf(
            Triple(listOf(AD_ID), R.string.privacy_adid, R.string.privacy_adid_desc),
            Triple(PRIVACY_PHONE, R.string.privacy_phone, R.string.privacy_phone_desc),
            Triple(PRIVACY_LOCATION, R.string.privacy_location, R.string.privacy_location_desc),
        )
        val notReq = stringResource(R.string.privacy_not_requested)
        for ((g, title, desc) in groups) {
            val req = g.filter { it in perms }
            OptRow(title, desc, req.isNotEmpty() && req.all { it in removed }, { onToggleGroup(g, it) }, blocked = notReq.takeIf { req.isEmpty() })
        }
        OptRow(R.string.opt_hide_other_apps, R.string.opt_hide_other_apps_desc, o.hideOtherApps, { set(o.copy(hideOtherApps = it)) },
            chip = stringResource(R.string.chip_old_target).takeIf { scan != null && scan.targetSdk in 1..29 })
        OptRow(R.string.opt_analytics_off, R.string.opt_analytics_off_desc, o.analyticsOff, { set(o.copy(analyticsOff = it)) })
        OptRow(R.string.opt_no_screenshots, R.string.opt_no_screenshots_desc, o.noScreenshots, { set(o.copy(noScreenshots = it, allowScreenshots = if (it) false else o.allowScreenshots)) },
            blocked = stringResource(R.string.chip_android9).takeIf { sdk < 28 })
        OptRow(R.string.opt_private_components, R.string.opt_private_components_desc, o.privateComponents, { set(o.copy(privateComponents = it)) })
        OptRow(R.string.opt_no_shared_storage, R.string.opt_no_shared_storage_desc, o.noSharedStorage, { set(o.copy(noSharedStorage = it)) })
        OptRow(R.string.opt_private_clipboard, R.string.opt_private_clipboard_desc, o.privateClipboard, { set(o.copy(privateClipboard = it)) },
            blocked = stringResource(R.string.chip_manifest_only).takeIf { o.manifestOnly },
            warn = stringResource(R.string.opt_private_clipboard_warn).takeIf { o.privateClipboard && !o.manifestOnly })
        OptRow(R.string.opt_spoof_android_id, R.string.opt_spoof_android_id_desc, o.spoofAndroidId, { set(o.copy(spoofAndroidId = it)) },
            blocked = stringResource(R.string.chip_manifest_only).takeIf { o.manifestOnly },
            warn = stringResource(R.string.opt_spoof_android_id_warn).takeIf { o.spoofAndroidId && !o.manifestOnly })
        var showLocPicker by remember { mutableStateOf(false) }
        val locBlocked = stringResource(R.string.chip_manifest_only).takeIf { o.manifestOnly }
        val locEnabled = locBlocked == null
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                .clickable(enabled = locEnabled) { showLocPicker = true }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.opt_fake_location), style = MaterialTheme.typography.bodyLarge,
                    color = if (locEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (o.fakeLocation && locEnabled) "${formatCoord(o.fakeLat)}, ${formatCoord(o.fakeLng)}"
                    else stringResource(R.string.opt_fake_location_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (o.fakeLocation && locEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                locBlocked?.let { SmallChip(it) }
                if (o.fakeLocation && locEnabled) SmallChip(stringResource(R.string.opt_fake_location_warn), warn = true)
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(if (o.fakeLocation && locEnabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ms_location_on), null,
                    tint = if (o.fakeLocation && locEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
            }
        }
        if (showLocPicker) {
            LocationPickerDialog(
                current = if (o.fakeLocation) (o.fakeLat to o.fakeLng) else null,
                onDismiss = { showLocPicker = false },
                onOk = { picked ->
                    showLocPicker = false
                    if (picked == null) set(o.copy(fakeLocation = false))
                    else set(o.copy(fakeLocation = true, fakeLat = picked.first, fakeLng = picked.second))
                },
            )
        }
        PrivacyV150Rows(o, set)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkSection(
    o: CloneOptions, set: (CloneOptions) -> Unit, scan: ManifestScan?,
    linkMode: Int = -1, onLinkMode: ((Int) -> Unit)? = null,
    perms: List<String> = emptyList(), removed: Set<String> = emptySet(), onToggleGroup: ((List<String>, Boolean) -> Unit)? = null,
) {
    // v1.4.0: everything network-related on one page — internet, cleartext, links, Wi-Fi info and network permissions.
    val wifiOff = PRIVACY_WIFI.filter { it in perms }.let { it.isNotEmpty() && it.all { p -> p in removed } }
    val netPerms = listOf("android.permission.ACCESS_NETWORK_STATE", "android.permission.CHANGE_NETWORK_STATE", "android.permission.CHANGE_WIFI_STATE")
    val proxyOn = o.proxyHost.isNotBlank() && o.proxyPort in 1..65535
    val netChanged = o.noInternet || o.blockCleartext || wifiOff || o.userAgent.isNotBlank() || proxyOn
    val netNeeds9 = stubBlocked(o)
    CollapsibleSection("network", stringResource(R.string.sec_network), R.drawable.ms_public, netChanged) {
        OptRow(R.string.opt_no_internet, R.string.opt_no_internet_desc, o.noInternet, { set(o.copy(noInternet = it)) })
        OptRow(R.string.opt_block_cleartext, R.string.opt_block_cleartext_desc, o.blockCleartext, { set(o.copy(blockCleartext = it)) },
            blocked = stringResource(R.string.chip_own_rules).takeIf { scan?.hasNetworkSecurityConfig == true })
        if (onToggleGroup != null) {
            val req = PRIVACY_WIFI.filter { it in perms }
            OptRow(R.string.privacy_wifi, R.string.privacy_wifi_desc, wifiOff, { onToggleGroup(PRIVACY_WIFI, it) },
                blocked = stringResource(R.string.privacy_not_requested).takeIf { req.isEmpty() })
            val reqNet = netPerms.filter { it in perms }
            OptRow(R.string.net_state_off, R.string.net_state_off_desc, reqNet.isNotEmpty() && reqNet.all { it in removed }, { onToggleGroup(netPerms, it) },
                blocked = stringResource(R.string.privacy_not_requested).takeIf { reqNet.isEmpty() },
                warn = stringResource(R.string.perm_risk_crash))
        }
        if (onLinkMode != null) LinkModeRow(linkMode, onLinkMode)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.opt_user_agent), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.opt_user_agent_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        netNeeds9?.let { SmallChip(it) }
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.OutlinedTextField(
            value = o.userAgent,
            onValueChange = { set(o.copy(userAgent = it)) },
            enabled = netNeeds9 == null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            placeholder = { Text(stringResource(R.string.opt_user_agent_placeholder)) },
        )
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.opt_proxy_title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.opt_proxy_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        netNeeds9?.let { SmallChip(it) }
        Spacer(Modifier.height(6.dp))
        val proxyModes = listOf("", "http", "socks")
        var proxyMode by remember {
            mutableStateOf(if (o.proxyHost.isNotBlank() || o.proxyPort > 0) o.proxyType.ifEmpty { "http" } else "")
        }
        LaunchedEffect(o.proxyHost, o.proxyPort, o.proxyType) {
            if (o.proxyHost.isNotBlank() || o.proxyPort > 0) proxyMode = o.proxyType.ifEmpty { "http" }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            proxyModes.forEachIndexed { i, v ->
                val label = when (v) { "" -> stringResource(R.string.opt_proxy_off); "socks" -> "SOCKS"; else -> "HTTP" }
                SegmentedButton(
                    selected = proxyMode == v,
                    enabled = netNeeds9 == null,
                    onClick = {
                        proxyMode = v
                        if (v.isEmpty()) set(o.copy(proxyHost = "", proxyPort = 0))
                        else set(o.copy(proxyType = v))
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, proxyModes.size), icon = {},
                ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
        AnimatedVisibility(proxyMode.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = o.proxyHost,
                    onValueChange = { set(o.copy(proxyHost = it.trim(), proxyType = proxyMode.ifEmpty { "http" })) },
                    enabled = netNeeds9 == null,
                    singleLine = true,
                    label = { Text(stringResource(R.string.opt_proxy_host)) },
                    modifier = Modifier.weight(2f),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                )
                androidx.compose.material3.OutlinedTextField(
                    value = if (o.proxyPort > 0) o.proxyPort.toString() else "",
                    onValueChange = { s ->
                        val p = s.filter { it.isDigit() }.take(5).toIntOrNull() ?: 0
                        set(o.copy(proxyPort = p.coerceIn(0, 65535), proxyType = proxyMode.ifEmpty { "http" }))
                    },
                    enabled = netNeeds9 == null,
                    singleLine = true,
                    label = { Text(stringResource(R.string.opt_proxy_port)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DisplaySection(
    o: CloneOptions, set: (CloneOptions) -> Unit, scan: ManifestScan?,
    orientation: Int?, onOrientation: (Int?) -> Unit, resizeable: Boolean, onResizeable: (Boolean) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val changed = o.fullscreen || o.keepScreenOn || o.allowScreenSleep || o.locale.isNotEmpty() || o.timeZone.isNotEmpty() || orientation != null || resizeable ||
        o.pictureInPicture || o.maxBrightness || o.forceDark || o.fontScale > 0f || o.softInputMode.isNotEmpty()
    val needs9 = stubBlocked(o)
    CollapsibleSection("display", stringResource(R.string.sec_display), R.drawable.ms_open_in_full, changed) {
        Text(stringResource(R.string.opt_orientation), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        val opts = listOf<Pair<Int?, Int>>(null to R.string.orient_keep, 1 to R.string.orient_portrait, 0 to R.string.orient_landscape, 4 to R.string.orient_sensor)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            opts.forEachIndexed { i, (v, res) ->
                SegmentedButton(selected = orientation == v, onClick = { onOrientation(v) }, shape = SegmentedButtonDefaults.itemShape(i, opts.size), icon = {}) {
                    Text(stringResource(res), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        OptRow(R.string.opt_resizeable, R.string.opt_resizeable_desc, resizeable, onResizeable)
        OptRow(R.string.opt_pip, R.string.opt_pip_desc, o.pictureInPicture, { set(o.copy(pictureInPicture = it)) })
        OptRow(R.string.opt_fullscreen, R.string.opt_fullscreen_desc, o.fullscreen, { set(o.copy(fullscreen = it)) }, blocked = needs9)
        AnimatedVisibility(o.fullscreen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            OptRow(R.string.opt_cutout, null, o.cutout, { set(o.copy(cutout = it)) }, blocked = needs9)
        }
        OptRow(
            R.string.opt_keep_screen_on, R.string.opt_keep_screen_on_desc, o.keepScreenOn,
            { set(o.copy(keepScreenOn = it, allowScreenSleep = if (it) false else o.allowScreenSleep)) },
            blocked = needs9,
        )
        OptRow(
            R.string.opt_allow_screen_sleep, R.string.opt_allow_screen_sleep_desc, o.allowScreenSleep,
            { set(o.copy(allowScreenSleep = it, keepScreenOn = if (it) false else o.keepScreenOn)) },
            blocked = needs9,
        )
        OptRow(R.string.opt_max_brightness, R.string.opt_max_brightness_desc, o.maxBrightness, { set(o.copy(maxBrightness = it)) }, blocked = needs9)
        OptRow(R.string.opt_force_dark, R.string.opt_force_dark_desc, o.forceDark, { set(o.copy(forceDark = it)) },
            blocked = stringResource(R.string.chip_android10).takeIf { sdk < 29 } ?: needs9)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.opt_font_scale), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.opt_font_scale_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        needs9?.let { SmallChip(it) }
        Spacer(Modifier.height(6.dp))
        val scales = listOf(0f to stringResource(R.string.opt_font_keep), 0.8f to "0.8×", 0.9f to "0.9×", 1.15f to "1.15×", 1.3f to "1.3×", 1.5f to "1.5×")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            scales.forEach { (sc, label) ->
                FilterChip(
                    selected = kotlin.math.abs(o.fontScale - sc) < 0.01f,
                    enabled = needs9 == null,
                    onClick = { set(o.copy(fontScale = sc)) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    shape = CircleShape,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.opt_soft_input), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.opt_soft_input_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        val kbModes = listOf("" to R.string.opt_soft_keep, "resize" to R.string.opt_soft_resize, "pan" to R.string.opt_soft_pan, "hidden" to R.string.opt_soft_hidden)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            kbModes.forEachIndexed { i, (v, res) ->
                SegmentedButton(selected = o.softInputMode == v, onClick = { set(o.copy(softInputMode = v)) }, shape = SegmentedButtonDefaults.itemShape(i, kbModes.size), icon = {}) {
                    Text(stringResource(res), maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        // language
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.opt_language), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.opt_language_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        if (sdk < 33) SmallChip(stringResource(R.string.chip_android13))
        else {
            val langs = scan?.locales.orEmpty()
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = o.locale.isEmpty(), onClick = { set(o.copy(locale = "")) }, label = { Text(stringResource(R.string.lang_system)) }, shape = CircleShape)
                langs.forEach { tag ->
                    val name = remember(tag) { java.util.Locale.forLanguageTag(tag).let { it.getDisplayName(it).replaceFirstChar { ch -> ch.uppercase() } } }
                    FilterChip(selected = o.locale == tag, onClick = { set(o.copy(locale = tag)) }, shape = CircleShape,
                        label = { Text(name, style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Content)) })
                }
            }
        }
        // timezone
        Spacer(Modifier.height(10.dp))
        var showTzPicker by remember { mutableStateOf(false) }
        Text(stringResource(R.string.opt_timezone), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.opt_timezone_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        needs9?.let { SmallChip(it) }
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = o.timeZone.isEmpty(),
                enabled = needs9 == null,
                onClick = { set(o.copy(timeZone = "")) },
                label = { Text(stringResource(R.string.opt_tz_keep), style = MaterialTheme.typography.labelMedium) },
                shape = CircleShape,
            )
            if (o.timeZone.isNotEmpty() && o.timeZone !in CURATED_TIMEZONES) {
                FilterChip(
                    selected = true,
                    enabled = needs9 == null,
                    onClick = { showTzPicker = true },
                    label = { Text(o.timeZone, style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr)) },
                    shape = CircleShape,
                )
            }
            CURATED_TIMEZONES.forEach { tz ->
                FilterChip(
                    selected = o.timeZone == tz,
                    enabled = needs9 == null,
                    onClick = { set(o.copy(timeZone = tz)) },
                    label = { Text(tz.substringAfterLast('/'), style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr)) },
                    shape = CircleShape,
                )
            }
            FilterChip(
                selected = false,
                enabled = needs9 == null,
                onClick = { showTzPicker = true },
                label = { Text(stringResource(R.string.opt_tz_more), style = MaterialTheme.typography.labelMedium) },
                shape = CircleShape,
            )
        }
        if (showTzPicker) {
            TimeZonePickerDialog(
                selected = o.timeZone,
                onSelect = { set(o.copy(timeZone = it)) },
                onDismiss = { showTzPicker = false },
            )
        }
    }
}

@Composable
fun StorageSection(
    o: CloneOptions, set: (CloneOptions) -> Unit,
    dataHelper: Boolean, dataHelperSupported: Boolean, onDataHelper: (Boolean) -> Unit,
    disableBackup: Boolean, onDisableBackup: (Boolean) -> Unit,
) {
    val changed = !o.keepDataOnUninstall || o.clearCache || o.clearCacheOnExit || disableBackup || !dataHelper || o.incognito
    CollapsibleSection("storage", stringResource(R.string.sec_storage), R.drawable.ms_database, changed) {
        if (dataHelperSupported) OptRow(R.string.opt_data_helper, R.string.opt_data_helper_desc, dataHelper, onDataHelper)
        else OptRow(R.string.opt_data_helper, R.string.data_os_too_old, false, {}, blocked = stringResource(R.string.chip_android9))
        OptRow(R.string.opt_keep_data, R.string.opt_keep_data_desc, o.keepDataOnUninstall, { set(o.copy(keepDataOnUninstall = it)) },
            chip = stringResource(R.string.chip_android10).takeIf { sdk < 29 })
        OptRow(R.string.opt_clear_cache, R.string.opt_clear_cache_desc, o.clearCache, { set(o.copy(clearCache = it)) },
            blocked = stubBlocked(o) ?: stringResource(R.string.opt_incognito).takeIf { o.incognito })
        OptRow(R.string.opt_clear_cache_exit, R.string.opt_clear_cache_exit_desc, o.clearCacheOnExit, { set(o.copy(clearCacheOnExit = it)) },
            blocked = stubBlocked(o) ?: stringResource(R.string.opt_incognito).takeIf { o.incognito })
        IncognitoRow(o, set)
        OptRow(R.string.opt_backup_off, R.string.opt_backup_off_desc, disableBackup, onDisableBackup)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatterySection(o: CloneOptions, set: (CloneOptions) -> Unit, scan: ManifestScan?, clonePackage: String?) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val shizuku by com.milad.micloner.installer.Privileged.status.collectAsState()
    val ready = shizuku == ShizukuBridge.Status.READY
    CollapsibleSection("battery", stringResource(R.string.sec_battery), R.drawable.ms_bolt, o.battery.isNotEmpty() || o.noBootStart || o.askBatteryUnrestricted || o.blockWakeLocks) {
        Text(stringResource(R.string.battery_title), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        val modes = listOf("" to R.string.battery_keep, "unrestricted" to R.string.battery_unrestricted, "optimized" to R.string.battery_optimized, "restricted" to R.string.battery_restricted)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { i, (v, res) ->
                SegmentedButton(selected = o.battery == v, enabled = ready || v.isEmpty(), onClick = { set(o.copy(battery = v)) },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size), icon = {}) {
                    Text(stringResource(res), maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text(stringResource(R.string.battery_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        if (!ready) SmallChip(stringResource(R.string.chip_shizuku))
        if (clonePackage != null) TextButton(onClick = {
            runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$clonePackage")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }) { Text(stringResource(R.string.battery_open)) }
        OptRow(R.string.opt_ask_battery, R.string.opt_ask_battery_desc, o.askBatteryUnrestricted, { set(o.copy(askBatteryUnrestricted = it)) }, blocked = stubBlocked(o))
        OptRow(R.string.opt_block_wakelocks, R.string.opt_block_wakelocks_desc, o.blockWakeLocks, { set(o.copy(blockWakeLocks = it)) },
            blocked = stringResource(R.string.chip_manifest_only).takeIf { o.manifestOnly },
            warn = stringResource(R.string.opt_block_wakelocks_warn).takeIf { o.blockWakeLocks && !o.manifestOnly })
        OptRow(R.string.opt_no_boot, R.string.opt_no_boot_desc, o.noBootStart, { set(o.copy(noBootStart = it)) },
            blocked = stringResource(R.string.chip_no_effect).takeIf { scan != null && !scan.hasBootReceiver })
    }
}

/** Shizuku-based permission extras + notification/special-access shortcuts for an installed clone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PermissionExtras(o: CloneOptions, set: (CloneOptions) -> Unit, clonePackage: String?, cloneDeclares: (String) -> Boolean) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val shizuku by com.milad.micloner.installer.Privileged.status.collectAsState()
    val ready = shizuku == ShizukuBridge.Status.READY
    val needs = stringResource(R.string.chip_shizuku).takeIf { !ready }
    Spacer(Modifier.height(10.dp))
    OptRow(R.string.opt_same_perms, R.string.opt_same_perms_desc, o.samePermissions, { set(o.copy(samePermissions = it)) }, blocked = needs)
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.deny_title), style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(R.string.deny_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    needs?.let { SmallChip(it) }
    Spacer(Modifier.height(6.dp))
    val labels = mapOf("contacts" to R.string.deny_contacts, "calendar" to R.string.deny_calendar, "calllog" to R.string.deny_calllog,
        "sms" to R.string.deny_sms, "camera" to R.string.deny_camera, "mic" to R.string.deny_mic, "location" to R.string.deny_location,
        "clipboard" to R.string.deny_clipboard, "vibrate" to R.string.deny_vibrate)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CloneOptions.DENY_GROUPS.keys.forEach { k ->
            val on = k in o.denyOps
            FilterChip(selected = on, enabled = ready, shape = CircleShape, onClick = { set(o.copy(denyOps = if (on) o.denyOps - k else o.denyOps + k)) },
                label = { Text(stringResource(labels.getValue(k))) })
        }
    }
    if (clonePackage != null) {
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.special_title), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        fun open(i: Intent) = runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(shape = CircleShape, onClick = {
                open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, clonePackage))
            }) { Text(stringResource(R.string.special_notifications)) }
            if (ready && sdk >= 33) OutlinedButton(shape = CircleShape, onClick = {
                val ok = PostInstall.notificationsOff(clonePackage)
                Toast.makeText(context, if (ok) R.string.reapply_done else R.string.err_install_failure, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.special_notifications_off)) }
            if (sdk >= 30 && cloneDeclares("android.permission.MANAGE_EXTERNAL_STORAGE")) OutlinedButton(shape = CircleShape, onClick = {
                if (ready) PostInstall.allowOp(clonePackage, "MANAGE_EXTERNAL_STORAGE")
                else open(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$clonePackage")))
            }) { Text(stringResource(R.string.special_files)) }
            if (cloneDeclares("android.permission.REQUEST_INSTALL_PACKAGES")) OutlinedButton(shape = CircleShape, onClick = {
                if (ready) PostInstall.allowOp(clonePackage, "REQUEST_INSTALL_PACKAGES")
                else open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$clonePackage")))
            }) { Text(stringResource(R.string.special_install)) }
            if (cloneDeclares("android.permission.SYSTEM_ALERT_WINDOW")) OutlinedButton(shape = CircleShape, onClick = {
                if (ready) PostInstall.allowOp(clonePackage, "SYSTEM_ALERT_WINDOW")
                else open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$clonePackage")))
            }) { Text(stringResource(R.string.special_overlay)) }
        }
    }
}

// ---- v1.7.5 #8: two sections side by side ------------------------------------------------------------------------

/** One half of [SectionPair]: what its card shows and the content it opens. */
class PairPart(
    val key: String,
    val title: String,
    val icon: Int,
    val changed: Boolean,
    val summary: String?,
    val content: @Composable ColumnScope.() -> Unit,
)

/**
 * Two equal-width cards in one row (Compatibility | Compatibility & sign-in). Tapping a card opens its section in
 * full width under the row (one at a time; tapping it again closes it). The editor search still opens either one.
 */
@Composable
fun SectionPair(a: PairPart, b: PairPart) {
    val c = MaterialTheme.colorScheme
    var open by rememberSaveable("pair_" + a.key + "_" + b.key) { mutableStateOf<String?>(null) }
    val anchorA = rememberSectionAnchor(a.key) { open = a.key }
    val anchorB = rememberSectionAnchor(b.key) { open = b.key }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PairCard(a, open == a.key, Modifier.weight(1f).fillMaxHeight().then(anchorA)) { open = if (open == a.key) null else a.key }
            PairCard(b, open == b.key, Modifier.weight(1f).fillMaxHeight().then(anchorB)) { open = if (open == b.key) null else b.key }
        }
        val shown = listOf(a, b).firstOrNull { it.key == open }
        var last by remember { mutableStateOf<PairPart?>(null) }
        if (shown != null) last = shown
        AnimatedVisibility(shown != null, enter = expandVertically(spring(dampingRatio = 0.9f, stiffness = 420f)) + fadeIn(),
            exit = shrinkVertically(spring(stiffness = 600f)) + fadeOut()) {
            val p = last ?: return@AnimatedVisibility
            Surface(shape = MaterialTheme.shapes.large, color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                androidx.compose.animation.AnimatedContent(p, label = "pair",
                    transitionSpec = { fadeIn(spring(stiffness = 700f)).togetherWith(fadeOut(spring(stiffness = 1200f))) }) { part ->
                    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(part.icon), null, tint = c.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(part.title, style = MaterialTheme.typography.titleSmall, color = c.primary, modifier = Modifier.weight(1f))
                            androidx.compose.material3.IconButton(onClick = { open = null }, modifier = Modifier.size(36.dp)) {
                                Icon(painterResource(R.drawable.ms_arrow_up), stringResource(R.string.pair_close), tint = c.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        part.content(this)
                    }
                }
            }
        }
    }
}

@Composable
private fun PairCard(p: PairPart, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val bg by androidx.compose.animation.animateColorAsState(if (selected) c.secondaryContainer else c.surfaceContainerLow, spring(stiffness = 700f), label = "pc")
    val rot by animateFloatAsState(if (selected) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "pr")
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = bg, modifier = modifier) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) c.surface.copy(alpha = 0.6f) else c.secondaryContainer),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(p.icon), null, tint = c.onSecondaryContainer, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.weight(1f))
                if (p.changed) { Box(Modifier.size(8.dp).clip(CircleShape).background(c.tertiary)); Spacer(Modifier.width(8.dp)) }
                Icon(painterResource(R.drawable.ms_arrow_down), null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rot })
            }
            Spacer(Modifier.height(10.dp))
            Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, minLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (p.summary != null) {
                Spacer(Modifier.height(2.dp))
                Text(p.summary, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}
