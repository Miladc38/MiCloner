package com.milad.micloner.ui.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.engine.DeviceIdentity
import com.milad.micloner.engine.ManifestTweaks
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.SwitchRow

const val AD_ID = "com.google.android.gms.permission.AD_ID"
val PRIVACY_PHONE = listOf("android.permission.READ_PHONE_STATE", "android.permission.READ_PHONE_NUMBERS")
val PRIVACY_LOCATION = listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION")
val PRIVACY_WIFI = listOf("android.permission.ACCESS_WIFI_STATE")

@Composable
private fun ExperimentalTag() {
    val c = MaterialTheme.colorScheme
    Text(stringResource(R.string.experimental), style = MaterialTheme.typography.labelSmall, color = c.onTertiaryContainer,
        modifier = Modifier.clip(CircleShape).background(c.tertiaryContainer).padding(horizontal = 8.dp, vertical = 2.dp))
}

/** v1.3 compatibility options: package-name style, deep rewrite, link handling, own key, aggressive .so patch. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompatibilityCard(
    isNew: Boolean, compatEligible: Boolean, compatName: Boolean, onCompat: (Boolean) -> Unit,
    deep: Boolean, onDeep: (Boolean) -> Unit,
    ownKey: Boolean, onOwnKey: (Boolean) -> Unit,
    patchNative: Boolean, onPatchNative: (Boolean) -> Unit,
    protectedApp: Boolean,
    dropAbis: Boolean, onDropAbis: (Boolean) -> Unit,
    stripDebug: Boolean, onStripDebug: (Boolean) -> Unit,
) {
    CollapsibleSection("compat", stringResource(R.string.section_compat), R.drawable.ms_layers,
        changed = compatChanged(isNew, compatEligible, compatName, deep, ownKey, patchNative, dropAbis, stripDebug)) {
        CompatibilityContent(isNew, compatEligible, compatName, onCompat, deep, onDeep, ownKey, onOwnKey, patchNative, onPatchNative,
            protectedApp, dropAbis, onDropAbis, stripDebug, onStripDebug)
    }
}

fun compatChanged(isNew: Boolean, compatEligible: Boolean, compatName: Boolean, deep: Boolean, ownKey: Boolean, patchNative: Boolean, dropAbis: Boolean, stripDebug: Boolean) =
    (isNew && !compatName && compatEligible) || !deep || !ownKey || patchNative || !dropAbis || !stripDebug

/** v1.7.5 #8: the body of the compatibility section (shown under the side-by-side cards in the editor). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun androidx.compose.foundation.layout.ColumnScope.CompatibilityContent(
    isNew: Boolean, compatEligible: Boolean, compatName: Boolean, onCompat: (Boolean) -> Unit,
    deep: Boolean, onDeep: (Boolean) -> Unit,
    ownKey: Boolean, onOwnKey: (Boolean) -> Unit,
    patchNative: Boolean, onPatchNative: (Boolean) -> Unit,
    protectedApp: Boolean,
    dropAbis: Boolean, onDropAbis: (Boolean) -> Unit,
    stripDebug: Boolean, onStripDebug: (Boolean) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    run {
        if (isNew) {
            Text(stringResource(R.string.pkg_mode_title), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val opts = listOf(true to R.string.pkg_mode_compat, false to R.string.pkg_mode_clone_n)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (v, res) ->
                    SegmentedButton(
                        selected = compatName == v, enabled = compatEligible || !v, onClick = { onCompat(v) },
                        shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                    ) { Text(stringResource(res), maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                }
            }
            AnimatedContent(compatName to compatEligible, transitionSpec = { fadeIn(spring(stiffness = 900f)).togetherWith(fadeOut(spring(stiffness = 1600f))) }, label = "pm") { (on, ok) ->
                Text(
                    stringResource(when { !ok -> R.string.pkg_mode_not_eligible; on -> R.string.pkg_mode_compat_desc; else -> R.string.pkg_mode_clone_n_desc }),
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                )
            }
        }
        SwitchRow(stringResource(R.string.opt_deep), stringResource(R.string.opt_deep_desc), deep, onDeep, R.drawable.ms_tune)
        AnimatedVisibility(deep && (!isNew || protectedApp), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(
                stringResource(if (protectedApp) R.string.opt_deep_protected else R.string.opt_deep_existing),
                style = MaterialTheme.typography.bodySmall, color = c.error, modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        SwitchRow(
            stringResource(R.string.opt_own_key),
            if (isNew) stringResource(R.string.opt_own_key_desc) else stringResource(if (ownKey) R.string.opt_own_key_desc else R.string.opt_own_key_shared) + "\n" + stringResource(R.string.opt_own_key_locked),
            ownKey, onOwnKey, R.drawable.ms_key, enabled = isNew,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SwitchRow(stringResource(R.string.opt_native), stringResource(R.string.opt_native_desc), patchNative, onPatchNative, R.drawable.ms_bolt, enabled = deep)
            }
        }
        ExperimentalTag()
        Spacer(Modifier.height(6.dp))
        SwitchRow(stringResource(R.string.opt_drop_abis), stringResource(R.string.opt_drop_abis_desc), dropAbis, onDropAbis, R.drawable.ms_layers)
        SwitchRow(stringResource(R.string.opt_debuggable_off), stringResource(R.string.opt_debuggable_off_desc), stripDebug, onStripDebug, R.drawable.ms_bug_report)
    }
}

@Composable
fun PrivacyCard(perms: List<String>, removed: Set<String>, onToggle: (List<String>, Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    SectionCard(stringResource(R.string.section_privacy), icon = R.drawable.ms_shield) {
        Text(stringResource(R.string.privacy_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        val groups = listOf(
            Triple(listOf(AD_ID), R.string.privacy_adid, R.string.privacy_adid_desc),
            Triple(PRIVACY_PHONE, R.string.privacy_phone, R.string.privacy_phone_desc),
            Triple(PRIVACY_LOCATION, R.string.privacy_location, R.string.privacy_location_desc),
            Triple(PRIVACY_WIFI, R.string.privacy_wifi, R.string.privacy_wifi_desc),
        )
        for ((g, title, desc) in groups) {
            val req = g.filter { it in perms }
            val on = req.isNotEmpty() && req.all { it in removed }
            SwitchRow(
                stringResource(title),
                stringResource(if (req.isEmpty()) R.string.privacy_not_requested else desc),
                on, { onToggle(g, it) }, enabled = req.isNotEmpty(),
            )
        }
    }
}

/** v1.3 device profile: current choice, the honest per-field status, new identity. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceProfileCard(
    choice: ProfileChoice?, identity: DeviceIdentity?, busy: Boolean, batch: Boolean, isNew: Boolean,
    rows: List<FieldRow>, onChoose: () -> Unit, onNewIdentity: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    CollapsibleSection("device", stringResource(R.string.section_device), R.drawable.ms_info, changed = choice != null,
        summary = choice?.let { it.model ?: stringResource(R.string.device_random_of, brandLook(it.brand).name) } ?: stringResource(R.string.device_real)) {
        AnimatedContent(choice, transitionSpec = {
            (fadeIn(spring(stiffness = 600f)) + androidx.compose.animation.scaleIn(spring(dampingRatio = 0.7f, stiffness = 600f), initialScale = 0.94f))
                .togetherWith(fadeOut(spring(stiffness = 1600f)))
        }, label = "choice") { ch ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surfaceContainer).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ch == null) {
                    Box(Modifier.size(52.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimaryContainer)
                    }
                } else BrandMonogram(ch.brand)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    if (ch == null) {
                        Text(stringResource(R.string.device_real), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.device_real_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    } else {
                        val title = identity?.marketingName?.takeIf { !batch } ?: ch.model ?: stringResource(R.string.device_random_of, brandLook(ch.brand).name)
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        identity?.takeIf { !batch }?.let { LtrText("${it.build["MODEL"]} · ${it.build["DEVICE"]}") }
                            ?: Text(stringResource(if (batch) R.string.device_batch_note else R.string.device_generated_on_build), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
                FilledTonalButton(onClick = onChoose, shape = CircleShape) {
                    Text(stringResource(if (ch == null) R.string.device_choose else R.string.device_change))
                }
            }
        }
        AnimatedVisibility(choice != null, enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.device_honest), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.device_fields), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    if (busy) LoadingIndicator(Modifier.size(28.dp))
                }
                Spacer(Modifier.height(8.dp))
                FieldStatusList(rows)
                if (identity != null && !batch) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.device_generated_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                if (!batch) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onNewIdentity, shape = CircleShape, enabled = !busy) {
                        Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (isNew) R.string.device_regenerate else R.string.device_new_identity))
                    }
                }
            }
        }
    }
}
