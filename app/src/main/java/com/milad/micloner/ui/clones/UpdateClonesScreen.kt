package com.milad.micloner.ui.clones

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.BatchKind
import com.milad.micloner.core.OutdatedClone
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.theme.LocalMiExtras

/**
 * "Update clones": every clone whose original was updated, grouped by original. All are checked by default;
 * each group has its own select all / none, so the user can update e.g. 5 of 10 clones.
 */
@Composable
fun UpdateClonesScreen(onBack: () -> Unit, onStarted: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val outdated by graph.updates.outdated.collectAsState()
    LaunchedEffect(Unit) { graph.updates.refresh(notify = false) }
    // Deselected rather than selected: new entries arriving after a refresh start checked.
    var unchecked by remember { mutableStateOf(emptySet<String>()) }
    val groups = remember(outdated) { outdated.groupBy { it.record.sourcePackage }.values.toList() }
    val selected = outdated.filter { it.record.clonePackage !in unchecked }
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.35f to c.background))) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), onBack)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.updates_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (outdated.isNotEmpty()) {
                    val all = unchecked.isEmpty()
                    TextButton(onClick = { unchecked = if (all) outdated.mapTo(HashSet()) { it.record.clonePackage } else emptySet() }) {
                        Text(stringResource(if (all) R.string.select_none else R.string.select_all))
                    }
                }
            }
            if (outdated.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(72.dp).background(c.tertiaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ms_check), null, tint = c.onTertiaryContainer, modifier = Modifier.size(36.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.updates_none), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                }
                return@Column
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        stringResource(R.string.updates_hint), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                items(groups, key = { it.first().record.sourcePackage }) { group ->
                    UpdateGroup(
                        group = group,
                        unchecked = unchecked,
                        onToggle = { pkg -> unchecked = if (pkg in unchecked) unchecked - pkg else unchecked + pkg },
                        onToggleGroup = { on ->
                            val pkgs = group.map { it.record.clonePackage }
                            unchecked = if (on) unchecked - pkgs.toSet() else unchecked + pkgs
                        },
                        modifier = Modifier.animateItem(placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f)),
                    )
                }
            }
        }
        if (outdated.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, c.background.copy(alpha = 0.92f), c.background)))
                    .navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 14.dp),
            ) {
                Button(
                    onClick = {
                        if (!graph.installer.canRequestInstalls) {
                            runCatching { context.startActivity(graph.installer.unknownSourcesSettingsIntent()) }
                            return@Button
                        }
                        val n = graph.coordinator.recloneAll(selected.map { it.record }, BatchKind.UPDATE)
                        if (n > 0) onStarted()
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(60.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
                ) {
                    Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    AnimatedContent(
                        targetState = selected.size,
                        transitionSpec = {
                            (slideInVertically(spring(dampingRatio = 0.7f, stiffness = 700f)) { it } + fadeIn())
                                .togetherWith(slideOutVertically(spring(stiffness = 700f)) { -it } + fadeOut())
                        },
                        label = "n",
                    ) { n -> Text(pluralStringResource(R.plurals.update_selected, n, n), style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}

@Composable
private fun UpdateGroup(
    group: List<OutdatedClone>,
    unchecked: Set<String>,
    onToggle: (String) -> Unit,
    onToggleGroup: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val first = group.first()
    val nChecked = group.count { it.record.clonePackage !in unchecked }
    val state = when (nChecked) { 0 -> ToggleableState.Off; group.size -> ToggleableState.On; else -> ToggleableState.Indeterminate }
    Surface(color = c.surfaceContainerLow, shape = RoundedCornerShape(28.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { onToggleGroup(state != ToggleableState.On) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(first.record.sourcePackage, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(first.sourceLabel, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (first.newVersionCode > first.record.sourceVersionCode) {
                        LtrText("${first.record.sourceVersionName ?: first.record.sourceVersionCode} → ${first.newVersionName ?: first.newVersionCode}")
                    }
                    if (group.any { it.engineOutdated }) {
                        Text(stringResource(R.string.update_reason_engine), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                TriStateCheckbox(state = state, onClick = { onToggleGroup(state != ToggleableState.On) })
            }
            group.forEach { o ->
                val checked = o.record.clonePackage !in unchecked
                Row(
                    Modifier.fillMaxWidth().clickable { onToggle(o.record.clonePackage) }.padding(start = 32.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(o.record.clonePackage, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(o.record.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LtrText(o.record.clonePackage)
                    }
                    Checkbox(checked = checked, onCheckedChange = { onToggle(o.record.clonePackage) })
                }
            }
        }
    }
}
