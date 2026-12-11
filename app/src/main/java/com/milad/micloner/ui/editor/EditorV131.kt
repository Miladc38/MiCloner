package com.milad.micloner.ui.editor

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.engine.AndroidVersions
import com.milad.micloner.engine.CompatScanner
import com.milad.micloner.engine.ManifestTweaks
import com.milad.micloner.engine.VersionRules
import com.milad.micloner.engine.VersionState
import androidx.compose.material3.CircularProgressIndicator
import com.milad.micloner.ui.theme.LocalMiExtras

// ============================================================================================
// v1.3.1 #1 — calm compatibility chip + details sheet (replaces the big red warning card)
// ============================================================================================

private val RISK_ORDER = listOf(
    CompatScanner.Risk.GOOGLE_LOGIN, CompatScanner.Risk.PUSH, CompatScanner.Risk.ANTI_TAMPER, CompatScanner.Risk.INTEGRITY,
    CompatScanner.Risk.LICENSING, CompatScanner.Risk.BILLING, CompatScanner.Risk.BANKING,
)

private fun riskTitle(r: CompatScanner.Risk) = when (r) {
    CompatScanner.Risk.GOOGLE_LOGIN -> R.string.risk_google_title
    CompatScanner.Risk.PUSH -> R.string.risk_push_title
    CompatScanner.Risk.LICENSING -> R.string.risk_licensing_title
    CompatScanner.Risk.BILLING -> R.string.risk_billing_title
    CompatScanner.Risk.INTEGRITY -> R.string.risk_integrity_title
    CompatScanner.Risk.ANTI_TAMPER -> R.string.risk_tamper_title
    CompatScanner.Risk.BANKING -> R.string.risk_banking_title
}

private fun riskBody(r: CompatScanner.Risk) = when (r) {
    CompatScanner.Risk.GOOGLE_LOGIN -> R.string.risk_google_body
    CompatScanner.Risk.PUSH -> R.string.risk_push_body
    CompatScanner.Risk.LICENSING -> R.string.risk_licensing_body
    CompatScanner.Risk.BILLING -> R.string.risk_billing_body
    CompatScanner.Risk.INTEGRITY -> R.string.risk_integrity_body
    CompatScanner.Risk.ANTI_TAMPER -> R.string.risk_tamper_body
    CompatScanner.Risk.BANKING -> R.string.risk_banking_body
}

private fun riskIcon(r: CompatScanner.Risk) = when (r) {
    CompatScanner.Risk.GOOGLE_LOGIN -> R.drawable.ms_key
    CompatScanner.Risk.PUSH -> R.drawable.ms_bolt
    CompatScanner.Risk.ANTI_TAMPER, CompatScanner.Risk.INTEGRITY, CompatScanner.Risk.LICENSING -> R.drawable.ms_shield
    CompatScanner.Risk.BILLING, CompatScanner.Risk.BANKING -> R.drawable.ms_lock
}

/** One calm line under the preview: "Possible issues (3) ›". Amber, tonal, never blocks cloning. */
@Composable
fun CompatChip(count: Int, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val amber = LocalMiExtras.current.saffron
    val bg = amber.copy(alpha = if (LocalMiExtras.current.isDark) 0.16f else 0.20f).compositeOver(c.surface)
    Surface(onClick = onClick, shape = CircleShape, color = bg, modifier = Modifier.heightIn(min = 36.dp)) {
        Row(Modifier.padding(start = 12.dp, end = 10.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ms_info), null, tint = if (LocalMiExtras.current.isDark) amber else Color(0xFF8A5A00), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.compat_chip, toLocalDigits(count)), style = MaterialTheme.typography.labelLarge, color = c.onSurface)
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Modifier.mirrorInRtl(): Modifier =
    if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl)
        this.graphicsLayer { scaleX = -1f } else this

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompatSheet(report: CompatScanner.Report, onDismiss: () -> Unit, onMute: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mute by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = { if (mute) onMute(); onDismiss() }, sheetState = state, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
            Text(stringResource(R.string.compat_sheet_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.compat_sheet_sub), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            RISK_ORDER.filter { it in report.risks }.forEach { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                        Icon(painterResource(riskIcon(r)), null, tint = c.onSecondaryContainer, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(riskTitle(r)), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(riskBody(r)), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        report.evidence[r]?.let { e -> SmallChip(stringResource(R.string.compat_found, e)) }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = c.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { mute = !mute }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = mute, onCheckedChange = { mute = it })
                Text(stringResource(R.string.compat_mute), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { if (mute) onMute(); onDismiss() }, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(stringResource(R.string.compat_ok))
            }
            Text(stringResource(R.string.compat_settings_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp).align(Alignment.CenterHorizontally))
        }
    }
}

// ============================================================================================
// v1.3.1 #5 — "Version & SDK" quick edit (Apktool M style)
// ============================================================================================

/** Simple dropdown field (label + current value), anchored menu; [enabledFor] greys out impossible choices. */
@Composable
private fun <T> DropField(label: String, value: String, options: List<Pair<T, String>>, onPick: (T) -> Unit, disabledReason: (T) -> String? = { null }) {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Surface(onClick = { open = true }, shape = MaterialTheme.shapes.medium, color = c.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
                Icon(painterResource(R.drawable.ms_arrow_down), null, tint = c.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.medium) {
            options.forEach { (v, text) ->
                val reason = disabledReason(v)
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(text, color = if (reason == null) c.onSurface else c.onSurfaceVariant.copy(alpha = 0.6f))
                            reason?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = c.error) }
                        }
                    },
                    enabled = reason == null,
                    onClick = { open = false; onPick(v) },
                )
            }
        }
    }
}

/** Original / On / Off for an app flag. */
@Composable
private fun TriRow(title: Int, desc: Int, value: Boolean?, original: Boolean?, onChange: (Boolean?) -> Unit, allowOff: Boolean = true) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        val opts = buildList<Pair<Boolean?, String>> {
            add(null to stringResource(R.string.ver_flag_original, stringResource(when (original) { true -> R.string.ver_on; false -> R.string.ver_off; null -> R.string.ver_default })))
            add(true to stringResource(R.string.ver_on))
            if (allowOff) add(false to stringResource(R.string.ver_off))
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            opts.forEachIndexed { i, (v, label) ->
                SegmentedButton(selected = value == v, onClick = { onChange(v) }, shape = SegmentedButtonDefaults.itemShape(i, opts.size)) {
                    Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun Note(text: String, warn: Boolean = false, error: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val amber = LocalMiExtras.current.saffron
    val bg = when { error -> c.errorContainer; warn -> amber.copy(alpha = 0.18f).compositeOver(c.surface); else -> c.surfaceContainerHigh }
    val fg = if (error) c.onErrorContainer else c.onSurface
    Surface(shape = MaterialTheme.shapes.medium, color = bg, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = fg, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/** Mi Cloner features that need the injected helper (Android 9+ on the phone running the clone). */
@Composable
private fun stubFeatureList(): String = listOf(
    R.string.stubfeat_data, R.string.stubfeat_profile, R.string.stubfeat_screen, R.string.stubfeat_cache, R.string.stubfeat_locale,
).map { stringResource(it) }.joinToString("، ".takeIf { java.util.Locale.getDefault().language == "fa" } ?: ", ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VersionSdkSection(
    o: CloneOptions,
    set: (CloneOptions) -> Unit,
    /** v1.4.3: manifest-only state (PackageManager first), never the full compatibility scan. */
    state: VersionState,
    onRetry: () -> Unit,
    /** versionCode of the clone already installed (update), or null. */
    installedCloneCode: Long?,
    onUninstallClone: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    val device = Build.VERSION.SDK_INT
    val r = (state as? VersionState.Ready)?.info
    val origName = r?.versionName ?: ""
    val origCode = (r?.versionCode ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    val origMin = r?.minSdk ?: 1
    val origTarget = r?.targetSdk ?: 1
    val summary = if (r == null) null else if (o.versionEdited) stringResource(R.string.ver_summary_edited)
    else stringResource(R.string.ver_summary, origName.ifEmpty { "–" }, origCode.toString(), origMin.toString(), origTarget.toString())

    CollapsibleSection("version", stringResource(R.string.section_version), R.drawable.ms_info, changed = o.versionEdited, summary = summary) {
        if (state is VersionState.Failed) {
            Note(stringResource(R.string.ver_error, state.reason), error = true)
            FilledTonalButton(onClick = onRetry, shape = CircleShape, modifier = Modifier.padding(top = 8.dp)) {
                Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.retry))
            }
            return@CollapsibleSection
        }
        if (r == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.ver_loading), color = c.onSurfaceVariant)
            }
            return@CollapsibleSection
        }
        Text(stringResource(R.string.ver_intro), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        r.compileSdk?.let { cs ->
            Text(stringResource(R.string.ver_compile, AndroidVersions.label(cs)), style = MaterialTheme.typography.labelMedium,
                color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(10.dp))

        // ---- version name
        OutlinedTextField(
            value = o.versionName ?: origName,
            onValueChange = { v -> set(o.copy(versionName = if (v == origName) null else v.take(64))) },
            label = { Text(stringResource(R.string.ver_name)) },
            supportingText = { Text(stringResource(R.string.ver_original, origName.ifEmpty { "–" })) },
            singleLine = true, shape = MaterialTheme.shapes.medium,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            trailingIcon = if (o.versionName != null) ({ TextButton({ set(o.copy(versionName = null)) }) { Text(stringResource(R.string.ver_reset)) } }) else null,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        // ---- version code (v1.7.3 #1: direct input under the name, kept in sync with Keep / +1 / Set)
        val resultingCode = (VersionRules.resolveVersionCode(o.codeMode(), origCode, o.versionCode) ?: origCode).toLong()
        var codeText by remember { mutableStateOf(resultingCode.toString()) }
        androidx.compose.runtime.LaunchedEffect(resultingCode) {
            if (codeText.toLongOrNull() != resultingCode) codeText = resultingCode.toString()
        }
        val codeValid = codeText.toLongOrNull()?.let { it in 1..Int.MAX_VALUE.toLong() } ?: false
        OutlinedTextField(
            value = codeText,
            onValueChange = { v ->
                codeText = v.filter { it.isDigit() }.take(10)
                codeText.toLongOrNull()?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()?.let { n ->
                    set(if (n == origCode) o.copy(versionCodeMode = "keep", versionCode = null) else o.copy(versionCodeMode = "set", versionCode = n))
                }
            },
            label = { Text(stringResource(R.string.ver_code)) },
            supportingText = {
                Text(if (codeValid) stringResource(R.string.ver_original, origCode.toString()) else stringResource(R.string.ver_code_invalid))
            },
            isError = !codeValid,
            singleLine = true, shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            trailingIcon = if (o.versionCodeMode != "keep") ({
                TextButton({ codeText = origCode.toString(); set(o.copy(versionCodeMode = "keep", versionCode = null)) }) { Text(stringResource(R.string.ver_reset)) }
            }) else null,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.ver_code_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        val modes = listOf("keep" to R.string.ver_code_keep, "bump" to R.string.ver_code_bump, "set" to R.string.ver_code_set)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { i, (m, label) ->
                SegmentedButton(
                    selected = o.versionCodeMode == m,
                    onClick = {
                        val typed = codeText.toLongOrNull()?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
                        set(o.copy(versionCodeMode = m, versionCode = if (m == "set") (o.versionCode ?: typed ?: origCode) else null))
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                ) { Text(stringResource(label), maxLines = 1) }
            }
        }
        val resulting = (VersionRules.resolveVersionCode(o.codeMode(), origCode, o.versionCode) ?: origCode).toLong()
        Text(stringResource(R.string.ver_code_result, resulting.toString(), origCode.toString()), style = MaterialTheme.typography.labelMedium,
            color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        if (VersionRules.isDowngrade(resulting, installedCloneCode)) {
            Note(stringResource(R.string.ver_downgrade, installedCloneCode.toString()), error = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    val v = (installedCloneCode!! + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    set(o.copy(versionCodeMode = "set", versionCode = v))
                }, shape = CircleShape) { Text(stringResource(R.string.ver_downgrade_fix, (installedCloneCode!! + 1).toString())) }
                if (onUninstallClone != null) OutlinedButton(onClick = onUninstallClone, shape = CircleShape) { Text(stringResource(R.string.ver_downgrade_uninstall)) }
            }
        }
        Spacer(Modifier.height(12.dp))

        // ---- min SDK
        val levels = (AndroidVersions.LEVELS + listOf(origMin, origTarget).filter { it >= 1 }).distinct().sorted()
        val newMin = o.minSdk ?: origMin
        val tooNew = stringResource(R.string.ver_too_new_phone)
        val tBlocked = stringResource(R.string.ver_target_blocked)
        val tBelowMin = stringResource(R.string.ver_target_below_min)
        DropField(
            label = stringResource(R.string.ver_min),
            value = o.minSdk?.let { AndroidVersions.label(it) } ?: stringResource(R.string.ver_original_value, AndroidVersions.label(origMin)),
            options = listOf<Pair<Int?, String>>(null to stringResource(R.string.ver_original_value, AndroidVersions.label(origMin))) + levels.map { it to AndroidVersions.label(it) },
            onPick = { v -> set(o.copy(minSdk = v?.takeIf { it != origMin })) },
            disabledReason = { v -> if (v != null && v > device) tooNew else null },
        )
        when (VersionRules.checkMinSdk(newMin, origMin, device)) {
            is VersionRules.Sdk.Warn -> Note(stringResource(R.string.ver_min_lowered, AndroidVersions.label(origMin)), warn = true)
            else -> Unit
        }
        if (device < VersionRules.STUB_MIN_DEVICE_SDK) Note(stringResource(R.string.ver_stub_disabled, stubFeatureList()), warn = true)
        else Note(stringResource(R.string.ver_stub_ok, stubFeatureList()))
        Spacer(Modifier.height(8.dp))

        // ---- target SDK
        val minTarget = VersionRules.minInstallableTarget(device)
        DropField(
            label = stringResource(R.string.ver_target),
            value = o.targetSdk?.let { AndroidVersions.label(it) } ?: stringResource(R.string.ver_original_value, AndroidVersions.label(origTarget)),
            options = listOf<Pair<Int?, String>>(null to stringResource(R.string.ver_original_value, AndroidVersions.label(origTarget))) + levels.map { it to AndroidVersions.label(it) },
            onPick = { v -> set(o.copy(targetSdk = v?.takeIf { it != origTarget })) },
            disabledReason = { v ->
                when {
                    v == null -> null
                    v < minTarget -> tBlocked
                    v < newMin -> tBelowMin
                    else -> null
                }
            },
        )
        val newTarget = o.targetSdk ?: origTarget
        when (val chk = VersionRules.checkTargetSdk(newTarget, origTarget, newMin, device)) {
            is VersionRules.Sdk.Warn -> Note(stringResource(if (chk.reason == "target_lowered") R.string.ver_target_lowered else R.string.ver_target_raised), warn = true)
            is VersionRules.Sdk.Blocked -> Note(stringResource(R.string.ver_target_blocked), error = true)
            VersionRules.Sdk.Ok -> Unit
        }
        if (newTarget >= 37) Note(stringResource(R.string.ver_target_profile_note))
        Spacer(Modifier.height(8.dp))

        // ---- install location
        fun locName(v: Int?): String = when (v) {
            ManifestTweaks.INSTALL_LOC_UNSET -> "not_set"; 0 -> "auto"; 1 -> "internal"; 2 -> "external"; else -> "not_set"
        }
        val locLabels = mapOf(
            "not_set" to stringResource(R.string.ver_loc_unset), "auto" to stringResource(R.string.ver_loc_auto),
            "internal" to stringResource(R.string.ver_loc_internal), "external" to stringResource(R.string.ver_loc_external),
        )
        val origLoc = locLabels[locName(r.installLocation)]!!
        DropField(
            label = stringResource(R.string.ver_loc),
            value = o.installLocation?.let { locLabels[locName(it)]!! } ?: stringResource(R.string.ver_original_value, origLoc),
            options = listOf<Pair<Int?, String>>(
                null to stringResource(R.string.ver_original_value, origLoc),
                ManifestTweaks.INSTALL_LOC_UNSET to locLabels["not_set"]!!, 0 to locLabels["auto"]!!,
                1 to locLabels["internal"]!!, 2 to locLabels["external"]!!,
            ),
            onPick = { v -> set(o.copy(installLocation = v)) },
        )
        if (o.installLocation == 2) Note(stringResource(R.string.ver_loc_external_note))
        Spacer(Modifier.height(10.dp))

        // ---- app flags (the safe ones from Apktool M / APK Editor style quick edit)
        Text(stringResource(R.string.ver_flags), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
        TriRow(R.string.ver_large_heap, R.string.ver_large_heap_desc, o.largeHeap, r.largeHeap, { set(o.copy(largeHeap = it)) })
        TriRow(R.string.ver_rtl, R.string.ver_rtl_desc, o.supportsRtl, r.supportsRtl, { set(o.copy(supportsRtl = it)) })
        if (r.hasNativeLibs) TriRow(R.string.ver_extract, R.string.ver_extract_desc, o.extractNativeLibs, r.extractNativeLibs, { set(o.copy(extractNativeLibs = it)) }, allowOff = false)
        Note(stringResource(R.string.ver_other_flags))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.ver_saved_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        if (o.versionEdited) TextButton(onClick = {
            set(o.copy(versionName = null, versionCodeMode = "keep", versionCode = null, minSdk = null, targetSdk = null,
                installLocation = null, largeHeap = null, supportsRtl = null, extractNativeLibs = null))
        }) { Text(stringResource(R.string.ver_reset_all)) }
    }
}
