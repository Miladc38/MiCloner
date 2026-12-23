package com.milad.micloner.ui.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.micloner.R
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.core.Recipe
import com.milad.micloner.engine.BuildPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

// ============================================================================================================
// v1.5.0 #2 per-app recipe card ("Recommended for this app")
// ============================================================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipeCard(recipe: Recipe, opts: CloneOptions, onApply: (CloneOptions) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val applied = recipe.isApplied(opts)
    var before by remember(recipe.id) { mutableStateOf<CloneOptions?>(null) }
    var showTips by remember(recipe.id) { mutableStateOf(false) }
    val press = remember { Animatable(1f) }
    LaunchedEffect(applied) {
        if (applied) { press.snapTo(0.96f); press.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) }
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = c.surfaceContainerLow,
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = press.value; scaleY = press.value },
    ) {
        Box(Modifier.background(Brush.linearGradient(listOf(c.tertiaryContainer.copy(alpha = 0.55f), c.surfaceContainerLow.copy(alpha = 0f))))) {
            Column(Modifier.animateContentSize(spring(dampingRatio = 0.85f, stiffness = 420f)).padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(18.dp)).background(c.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Text(recipe.emoji.ifEmpty { "✨" }, fontSize = 26.sp) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ms_recommend), null, Modifier.size(16.dp), tint = c.tertiary)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.rcp_title), style = MaterialTheme.typography.labelLarge, color = c.tertiary)
                        }
                        Text(recipe.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(recipe.summary, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    recipe.changeLabels().forEach { res ->
                        Row(
                            Modifier.clip(CircleShape).background(if (applied) c.secondaryContainer else c.surfaceContainerHighest)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AnimatedVisibility(applied, enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 600f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                                Row {
                                    Icon(painterResource(R.drawable.ms_check), null, Modifier.size(14.dp), tint = c.onSecondaryContainer)
                                    Spacer(Modifier.width(4.dp))
                                }
                            }
                            Text(stringResource(res), style = MaterialTheme.typography.labelMedium,
                                color = if (applied) c.onSecondaryContainer else c.onSurface)
                        }
                    }
                }
                AnimatedVisibility(showTips, enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        recipe.tips.forEach { t ->
                            Row {
                                Icon(painterResource(R.drawable.ms_tips_and_updates), null, Modifier.size(18.dp).padding(top = 1.dp), tint = c.tertiary)
                                Spacer(Modifier.width(8.dp))
                                Text(t, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (recipe.tips.isNotEmpty()) TextButton(onClick = { showTips = !showTips }) {
                        Text(stringResource(if (showTips) R.string.rcp_hide_tips else R.string.rcp_tips))
                    }
                    Spacer(Modifier.weight(1f))
                    AnimatedContent(
                        targetState = applied,
                        transitionSpec = {
                            (scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f), initialScale = 0.8f) + fadeIn())
                                .togetherWith(scaleOut(targetScale = 0.8f) + fadeOut())
                        },
                        label = "recipe",
                    ) { on ->
                        if (on) Row(verticalAlignment = Alignment.CenterVertically) {
                            before?.let { b ->
                                TextButton(onClick = { onApply(b); before = null }) {
                                    Icon(painterResource(R.drawable.ms_undo), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.rcp_undo))
                                }
                            }
                            Row(
                                Modifier.clip(CircleShape).background(c.secondaryContainer).padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(painterResource(R.drawable.ms_task_alt), null, Modifier.size(18.dp), tint = c.onSecondaryContainer)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.rcp_applied), style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer)
                            }
                        } else Button(
                            onClick = { before = opts; onApply(recipe.applyTo(opts)) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
                        ) {
                            Icon(painterResource(R.drawable.ms_auto_awesome), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.rcp_apply))
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================================================
// v1.5.0 #73 pre-build preview ("What will change")
// ============================================================================================================

/** Everything the editor knows before the build; the engine dry run adds the package-level facts. */
class PreviewInput(
    val sources: List<java.io.File>,
    val sourceLabel: String,
    val label: String,
    val sourcePackage: String,
    val newPackage: String,
    val deep: Boolean,
    val iconChanged: Boolean,
    val newKey: Boolean,
    val isUpdate: Boolean,
    val count: Int,
    val removedPermissions: Int,
    val opts: CloneOptions,
    val base: CloneOptions,
    val disableBackup: Boolean,
    val stripDebug: Boolean,
    val recents: Boolean,
    val orientation: Boolean,
    val resizeable: Boolean,
    val identity: String?,
)

private class Change(val icon: Int, val title: String, val detail: String? = null, val warn: Boolean = false)

/** Labels of option keys that differ from [base] (the clone as it is now, or the defaults for a new clone). */
private val OPTION_LABELS = mapOf(
    "hideIcon" to R.string.opt_hide_icon, "pinShortcut" to R.string.opt_pin_shortcut, "shareMenu" to R.string.opt_share_menu,
    "textMenu" to R.string.opt_text_menu, "appShortcuts" to R.string.opt_app_shortcuts, "widgets" to R.string.opt_widgets,
    "qsTiles" to R.string.opt_qs_tiles, "autoRemoveRecents" to R.string.opt_auto_remove_recents, "hideOtherApps" to R.string.opt_hide_other_apps,
    "analyticsOff" to R.string.opt_analytics_off, "noScreenshots" to R.string.opt_no_screenshots, "privateComponents" to R.string.opt_private_components,
    "noSharedStorage" to R.string.opt_no_shared_storage, "noInternet" to R.string.opt_no_internet, "blockCleartext" to R.string.opt_block_cleartext,
    "keepScreenOn" to R.string.opt_keep_screen_on, "fullscreen" to R.string.opt_fullscreen, "cutout" to R.string.opt_cutout,
    "locale" to R.string.opt_language, "keepDataOnUninstall" to R.string.opt_keep_data, "clearCache" to R.string.opt_clear_cache,
    "dropAbis" to R.string.opt_drop_abis, "noBootStart" to R.string.opt_no_boot, "battery" to R.string.battery_title,
    "samePermissions" to R.string.opt_same_perms, "allowScreenshots" to R.string.opt_allow_shots, "hideRecentsPreview" to R.string.opt_hide_recents_preview,
    "noAutofill" to R.string.opt_no_autofill, "incognito" to R.string.opt_incognito, "exitOnScreenOff" to R.string.opt_exit_screen_off,
    "clearNotifsOnExit" to R.string.opt_clear_notifs, "browserSignIn" to R.string.bsi_option, "singleProcess" to R.string.opt_single_process, "optionalDeps" to R.string.opt_optional_deps, "mapsApiKey" to R.string.opt_maps_key,
    "ignoreCrashes" to R.string.opt_ignore_crashes, "localActivities" to R.string.opt_local_activities, "grantAllPerms" to R.string.opt_grant_all_perms,
    "showWhenLocked" to R.string.opt_show_when_locked, "pictureInPicture" to R.string.opt_pip, "tvMode" to R.string.opt_tv_mode,
    "softInputMode" to R.string.opt_soft_input, "askBatteryUnrestricted" to R.string.opt_ask_battery,
    "makeDebuggable" to R.string.opt_make_debuggable, "maxBrightness" to R.string.opt_max_brightness,
    "forceDark" to R.string.opt_force_dark, "fontScale" to R.string.opt_font_scale,
    "clearCacheOnExit" to R.string.opt_clear_cache_exit, "userAgent" to R.string.opt_user_agent,
    "proxyHost" to R.string.opt_proxy_title, "proxyPort" to R.string.opt_proxy_title, "proxyType" to R.string.opt_proxy_title,
    "allowScreenSleep" to R.string.opt_allow_screen_sleep, "timeZone" to R.string.opt_timezone,
)

private fun changedKeys(a: CloneOptions, b: CloneOptions): List<String> {
    val ja = JSONObject(a.toJson()); val jb = JSONObject(b.toJson())
    val keys = LinkedHashSet<String>().apply { ja.keys().forEach { add(it) }; jb.keys().forEach { add(it) } }
    return keys.filter { k -> k != "recipe" && ja.opt(k)?.toString() != jb.opt(k)?.toString() }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BuildPreviewSheet(input: PreviewInput, buttonLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val engine by produceState<Result<BuildPreview.Result>?>(null, input) {
        value = withContext(Dispatchers.IO) {
            runCatching { BuildPreview.run(input.sources, input.newPackage, input.deep) }
        }
    }
    val changes = remember(input, engine) {
        val r = context.resources
        val out = ArrayList<Change>()
        val e = engine?.getOrNull()
        out += Change(R.drawable.ms_badge, r.getString(R.string.wc_package), "${e?.oldPackage ?: input.sourcePackage}  →  ${input.newPackage}" +
            if (input.count > 1) "  (" + r.getString(R.string.wc_and_more, input.count - 1) + ")" else "")
        if (input.label != input.sourceLabel) out += Change(R.drawable.ms_text_fields, r.getString(R.string.wc_name), "${input.sourceLabel}  →  ${input.label}")
        if (input.iconChanged) out += Change(R.drawable.ms_palette, r.getString(R.string.wc_icon))
        out += Change(R.drawable.ms_key, r.getString(if (input.newKey) R.string.wc_key_new else R.string.wc_key_same))
        if (e != null) {
            if (e.authorities.isNotEmpty()) out += Change(R.drawable.ms_hub, r.getQuantityString(R.plurals.wc_authorities, e.authorities.size, e.authorities.size),
                e.authorities.take(3).joinToString("\n") { (a, b) -> "$a → $b" } + if (e.authorities.size > 3) "\n…" else "")
            if (e.deep) {
                val n = e.renamed.values.sum()
                out += Change(R.drawable.ms_code, r.getString(R.string.wc_deep), r.getQuantityString(R.plurals.wc_deep_detail, n, n, e.dexFiles))
            } else if (e.deepBlockedBy.isNotEmpty()) out += Change(R.drawable.ms_shield, r.getString(R.string.wc_deep_skipped), r.getString(R.string.wc_deep_skipped_detail), warn = true)
            if (e.queries > 0) out += Change(R.drawable.ms_apps, r.getQuantityString(R.plurals.wc_queries, e.queries, e.queries))
        }
        if (input.removedPermissions > 0) out += Change(R.drawable.ms_policy, r.getQuantityString(R.plurals.wc_perms, input.removedPermissions, input.removedPermissions))
        val keys = changedKeys(input.opts, input.base)
        val known = keys.mapNotNull { OPTION_LABELS[it] }.distinct()
        if (known.isNotEmpty()) out += Change(R.drawable.ms_tune, r.getQuantityString(R.plurals.wc_options, known.size, known.size), known.joinToString(" · ") { r.getString(it) })
        val other = keys.count { it !in OPTION_LABELS }
        if (other > 0) out += Change(R.drawable.ms_settings, r.getQuantityString(R.plurals.wc_other, other, other))
        val stub = input.opts.stubProps().size
        if (stub > 0 && !input.opts.manifestOnly) out += Change(R.drawable.ms_extension, r.getQuantityString(R.plurals.wc_helper, stub, stub))
        if (input.opts.disguiseActive) out += Change(R.drawable.ms_calculate, r.getString(R.string.wc_disguise))
        if (input.opts.lockActive) out += Change(R.drawable.ms_lock, r.getString(R.string.wc_lock))
        if (input.opts.disabledComponents.isNotEmpty()) out += Change(R.drawable.ms_layers_clear, r.getQuantityString(R.plurals.wc_components, input.opts.disabledComponents.size, input.opts.disabledComponents.size))
        if (input.opts.versionEdited) out += Change(R.drawable.ms_new_releases, r.getString(R.string.wc_version))
        val flags = listOfNotNull(
            R.string.opt_backup_off.takeIf { input.disableBackup }, R.string.opt_debuggable_off.takeIf { input.stripDebug },
            R.string.opt_recents.takeIf { input.recents }, R.string.opt_orientation.takeIf { input.orientation }, R.string.opt_resizeable.takeIf { input.resizeable },
        )
        if (flags.isNotEmpty()) out += Change(R.drawable.ms_description, r.getString(R.string.wc_manifest), flags.joinToString(" · ") { r.getString(it) })
        input.identity?.let { out += Change(R.drawable.ms_tablet_android, r.getString(R.string.wc_identity), it) }
        if (input.isUpdate) out += Change(R.drawable.ms_database, r.getString(R.string.wc_data_kept))
        out
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 22.dp).padding(bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_fact_check), null, tint = c.onPrimaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.wc_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.wc_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                changes.forEachIndexed { i, ch -> ChangeRow(ch, i) }
                AnimatedVisibility(engine == null, enter = fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        LoadingIndicator(Modifier.size(32.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.wc_analysing), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                }
                engine?.getOrNull()?.let { e ->
                    Text(stringResource(R.string.wc_time, e.elapsedMs / 1000.0), style = MaterialTheme.typography.labelSmall, color = c.outline,
                        modifier = Modifier.padding(top = 4.dp, start = 4.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.wc_back)) }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onConfirm, shape = CircleShape, modifier = Modifier.height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
                ) {
                    Icon(painterResource(R.drawable.ms_content_copy), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(buttonLabel, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun ChangeRow(ch: Change, index: Int) {
    val c = MaterialTheme.colorScheme
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(35L * index.coerceAtMost(12)); shown = true }
    val a by animateFloatAsState(if (shown) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 380f), label = "in")
    Row(
        Modifier.fillMaxWidth().graphicsLayer { alpha = a; translationY = (1f - a) * 28f }
            .clip(RoundedCornerShape(18.dp)).background(if (ch.warn) c.errorContainer.copy(alpha = 0.6f) else c.surfaceContainerHigh)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(painterResource(ch.icon), null, Modifier.size(20.dp), tint = if (ch.warn) c.onErrorContainer else c.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(ch.title, style = MaterialTheme.typography.bodyLarge, color = if (ch.warn) c.onErrorContainer else c.onSurface)
            ch.detail?.let {
                val ltr = it.contains('→') && it.none { ch2 -> ch2 in '\u0600'..'\u06FF' }
                val st = MaterialTheme.typography.bodySmall.let { t -> if (ltr) t.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr) else t }
                Text(it, style = st, color = c.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
