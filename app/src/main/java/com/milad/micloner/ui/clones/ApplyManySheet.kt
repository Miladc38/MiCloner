package com.milad.micloner.ui.clones

import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.micloner.R
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.BatchKind
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.core.CloneParams
import com.milad.micloner.core.IconRenderer
import com.milad.micloner.core.IconShape
import com.milad.micloner.core.IconStyle
import com.milad.micloner.core.Recipe
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.data.CloneTemplate
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.editor.EditorPreset
import com.milad.micloner.ui.editor.TemplateFlags
import com.milad.micloner.ui.editor.applyPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What "Apply to many" writes onto each selected clone. */
sealed interface ApplySource {
    data class Template(val t: CloneTemplate) : ApplySource
    data class Preset(val p: EditorPreset) : ApplySource
    /** Each clone gets the recipe of its own app (clones without one keep their options). */
    data object Recipes : ApplySource
}

/**
 * v1.5.0 #47 "Apply to many clones": pick clones → pick a template, quick preset or the per-app recipes →
 * every clone is rebuilt in one queue (same package, key and data) with the new options.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApplyManySheet(initial: List<CloneRecord>, onDismiss: () -> Unit, onStarted: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val all by graph.clones.clones.collectAsState(emptyList())
    val templates by graph.templates.templates.collectAsState(emptyList())
    val candidates = remember(all) { all.filter { !it.isDeleted && graph.apps.isInstalled(it.sourcePackage) }.sortedBy { it.label.lowercase() } }
    var chosen by remember { mutableStateOf(initial.map { it.clonePackage }.toSet()) }
    var step by remember { mutableStateOf(if (initial.isEmpty()) 0 else 1) }
    var source by remember { mutableStateOf<ApplySource?>(null) }
    var withIcon by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val recipes = remember { Recipe.all(context) }
    val picked = candidates.filter { it.clonePackage in chosen }
    val recipeHits = picked.count { r -> recipes.any { it.matches(r.sourcePackage) } }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 22.dp).padding(bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_select_all), null, tint = c.onSecondaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.am_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(if (step == 0) R.string.am_step_pick else R.string.am_step_what), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                StepDots(step)
            }
            Spacer(Modifier.height(12.dp))
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(spring(dampingRatio = 0.8f, stiffness = 380f)) { it / 3 * dir } + fadeIn())
                        .togetherWith(slideOutHorizontally(spring(stiffness = 500f)) { -it / 3 * dir } + fadeOut())
                },
                label = "step",
            ) { s ->
                if (s == 0) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(pluralStringResource(R.plurals.am_selected, chosen.size, chosen.size), style = MaterialTheme.typography.labelLarge, color = c.primary, modifier = Modifier.weight(1f))
                            val allOn = chosen.size == candidates.size && candidates.isNotEmpty()
                            TextButton(onClick = { chosen = if (allOn) emptySet() else candidates.mapTo(HashSet()) { it.clonePackage } }) {
                                Text(stringResource(if (allOn) R.string.select_none else R.string.select_all))
                            }
                        }
                        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(candidates, key = { it.clonePackage }) { r ->
                                val on = r.clonePackage in chosen
                                val bg by animateColorAsState(if (on) c.secondaryContainer else c.surfaceContainerHigh, spring(stiffness = 700f), label = "bg")
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(bg)
                                        .clickable { chosen = if (on) chosen - r.clonePackage else chosen + r.clonePackage }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppIcon(if (graph.apps.isInstalled(r.clonePackage)) r.clonePackage else r.sourcePackage, 40.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(r.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(r.clonePackage, style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                                            color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Checkbox(checked = on, onCheckedChange = { chosen = if (on) chosen - r.clonePackage else chosen + r.clonePackage })
                                }
                            }
                        }
                    }
                } else {
                    Column(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (templates.isNotEmpty()) item { GroupLabel(stringResource(R.string.am_templates)) }
                            items(templates, key = { "t" + it.id }) { t ->
                                SourceRow(R.drawable.ms_category, t.name, null, source == ApplySource.Template(t)) { source = ApplySource.Template(t) }
                            }
                            item { GroupLabel(stringResource(R.string.presets_title)) }
                            items(EditorPreset.entries, key = { "p" + it.name }) { p ->
                                SourceRow(R.drawable.ms_tune, stringResource(p.label), null, source == ApplySource.Preset(p)) { source = ApplySource.Preset(p) }
                            }
                            if (recipeHits > 0) {
                                item { GroupLabel(stringResource(R.string.rcp_title)) }
                                item {
                                    SourceRow(R.drawable.ms_recommend, stringResource(R.string.am_recipes), pluralStringResource(R.plurals.am_recipes_detail, recipeHits, recipeHits, picked.size),
                                        source == ApplySource.Recipes) { source = ApplySource.Recipes }
                                }
                            }
                        }
                        if (source is ApplySource.Template && (source as ApplySource.Template).t.styleJson != null) {
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { withIcon = !withIcon }.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.am_with_icon), style = MaterialTheme.typography.bodyLarge)
                                    Text(stringResource(R.string.am_with_icon_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                }
                                Switch(checked = withIcon, onCheckedChange = { withIcon = it })
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ms_database), null, Modifier.size(18.dp), tint = c.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.am_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step == 1) TextButton(onClick = { step = 0 }) { Text(stringResource(R.string.am_back)) }
                else TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Spacer(Modifier.weight(1f))
                val ready = if (step == 0) chosen.isNotEmpty() else source != null && !busy
                val scale by animateFloatAsState(if (ready) 1f else 0.94f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "s")
                Button(
                    enabled = ready,
                    modifier = Modifier.height(52.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
                    onClick = {
                        if (step == 0) { step = 1; return@Button }
                        val src = source ?: return@Button
                        if (!graph.installer.canRequestInstalls) {
                            runCatching { context.startActivity(graph.installer.unknownSourcesSettingsIntent()) }
                            return@Button
                        }
                        busy = true
                        scope.launch {
                            val list = withContext(Dispatchers.Default) { picked.mapNotNull { r -> build(graph, r, src, withIcon, recipes) } }
                            busy = false
                            if (list.isNotEmpty()) {
                                graph.coordinator.startBatch(list, BatchKind.UPDATE)
                                onStarted()
                            } else android.widget.Toast.makeText(context, R.string.am_nothing, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    AnimatedContent(
                        targetState = step to chosen.size,
                        transitionSpec = {
                            (slideInVertically(spring(dampingRatio = 0.7f, stiffness = 700f)) { it } + fadeIn())
                                .togetherWith(slideOutVertically(spring(stiffness = 700f)) { -it } + fadeOut())
                        },
                        label = "btn",
                    ) { (st, n) ->
                        Text(
                            if (st == 0) stringResource(R.string.am_next) else pluralStringResource(R.plurals.am_rebuild, n, n),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}

/** Rebuild params of [r] with [src] applied; null when the original is gone or nothing would change. */
private fun build(graph: AppGraph, r: CloneRecord, src: ApplySource, withIcon: Boolean, recipes: List<Recipe>): CloneParams? {
    val p = graph.coordinator.paramsFor(r) ?: return null
    val perms = graph.apps.requestedPermissions(r.sourcePackage)
    return when (src) {
        is ApplySource.Preset -> {
            val res = applyPreset(src.p, p.options, perms)
            p.copy(
                options = res.options,
                removedPermissions = p.removedPermissions + res.addRemoved,
                tweaks = res.disableBackup?.let { p.tweaks.copy(disableBackup = it) } ?: p.tweaks,
            )
        }
        ApplySource.Recipes -> {
            val rc = recipes.firstOrNull { it.matches(r.sourcePackage) } ?: return null
            p.copy(options = rc.applyTo(p.options))
        }
        is ApplySource.Template -> {
            val t = src.t
            // the clone's own lock (PIN hash) and recipe tag stay with the clone
            val o = CloneOptions.fromJson(t.optionsJson)?.copy(lockType = p.options.lockType, lockBio = p.options.lockBio, lockPinHash = p.options.lockPinHash,
                lockPatternHash = p.options.lockPatternHash, gateCodeHash = p.options.gateCodeHash, calcDisguise = p.options.calcDisguise,
                lockTimeoutSec = p.options.lockTimeoutSec, lockOnScreenOff = p.options.lockOnScreenOff) ?: p.options
            var out = p.copy(options = o)
            TemplateFlags.fromJson(t.flagsJson)?.let { f ->
                out = out.copy(
                    removedPermissions = f.removed.filter { it in perms }.toSet(),
                    tweaks = out.tweaks.copy(disableBackup = f.disableBackup, stripDebuggable = f.stripDebug, excludeFromRecents = f.recents,
                        forceOrientation = f.orientation, resizeable = if (f.resizeable) true else null),
                    dataHelper = f.dataHelper,
                )
            }
            if (withIcon) IconStyle.fromJson(t.styleJson)?.let { st0 ->
                val own = IconStyle.fromJson(r.styleJson)
                val st = st0.copy(badge = own?.badge, badgeText = own?.badgeText ?: st0.badgeText, badgeColor = own?.badgeColor ?: st0.badgeColor)
                val d = graph.apps.icon(r.sourcePackage)
                if (d != null) {
                    val bmp = IconRenderer.drawableToBitmap(d, fullBleed = st.shape != IconShape.ORIGINAL && d is AdaptiveIconDrawable)
                    out = out.copy(icon = IconRenderer.render(bmp, st), styleJson = st.toJson())
                }
            }
            out
        }
    }
}

@Composable
private fun StepDots(step: Int) {
    val c = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(2) { i ->
            val w by animateFloatAsState(if (i == step) 22f else 8f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "d")
            Box(Modifier.height(8.dp).width(w.dp).clip(CircleShape).background(if (i == step) c.primary else c.outlineVariant))
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp))
}

@Composable
private fun SourceRow(icon: Int, title: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) c.primaryContainer else c.surfaceContainerHigh, spring(stiffness = 700f), label = "bg")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(bg)
            .border(if (selected) 2.dp else 0.dp, if (selected) c.primary else c.surfaceContainerHigh, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = if (selected) c.onPrimaryContainer else c.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (selected) c.onPrimaryContainer else c.onSurface)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
        }
        RadioButton(selected = selected, onClick = onClick)
    }
}
