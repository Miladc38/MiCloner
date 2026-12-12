package com.milad.micloner.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.theme.LocalMiLayout
import com.milad.micloner.ui.theme.MiLayout

/**
 * v2.0.0 Settings → Appearance → "Layout & style": ready-made environments (each drawn as a small live mock-up in the
 * current colours) and the four settings behind them — Apps layout (grid / Morphe-style list), spacing, corners and
 * cards. Every choice is saved at once and applied to the whole app, so this page is its own live preview; the
 * sample card at the bottom shows a list row exactly as the Apps screen draws it.
 */
@Composable
fun LayoutStyleCard() {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val cur = LocalMiLayout.current
    val appsLayout by graph.v150.appsLayout.collectAsState()
    val density by graph.v150.density.collectAsState()
    val corners by graph.v150.corners.collectAsState()
    val cards by graph.v150.cards.collectAsState()
    fun apply(m: MiLayout) {
        graph.v150.setDensity(m.density); graph.v150.setCorners(m.corners); graph.v150.setCards(m.cards)
        graph.v150.setAppsLayout(if (m.appsList) "list" else "grid")
    }
    SectionCard(stringResource(R.string.ls_title), icon = R.drawable.ms_style) {
        Text(stringResource(R.string.ls_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(MiLayout.ENVIRONMENTS, key = { it.first }) { (id, m) ->
                val selected = m.density == density && m.corners == corners && m.cards == cards && m.appsList == (appsLayout == "list")
                EnvironmentTile(id, m, selected) { apply(m) }
            }
        }
        Spacer(Modifier.height(18.dp))
        ChoiceRow(R.drawable.ms_apps, stringResource(R.string.ls_apps), appsLayout,
            listOf("grid" to R.string.ls_apps_grid, "list" to R.string.ls_apps_list)) { graph.v150.setAppsLayout(it) }
        ChoiceRow(R.drawable.ms_format_line_spacing, stringResource(R.string.ls_density), density,
            listOf("compact" to R.string.ls_density_compact, "comfortable" to R.string.ls_density_comfortable, "roomy" to R.string.ls_density_roomy)) { graph.v150.setDensity(it) }
        ChoiceRow(R.drawable.ms_rounded_corner, stringResource(R.string.ls_corners), corners,
            listOf("round" to R.string.ls_corners_round, "soft" to R.string.ls_corners_soft, "sharp" to R.string.ls_corners_sharp)) { graph.v150.setCorners(it) }
        ChoiceRow(R.drawable.ms_layers, stringResource(R.string.ls_cards), cards,
            listOf("tonal" to R.string.ls_cards_tonal, "outlined" to R.string.ls_cards_outlined, "elevated" to R.string.ls_cards_elevated)) { graph.v150.setCards(it) }
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.ls_preview), style = MaterialTheme.typography.labelLarge, color = c.primary)
        Spacer(Modifier.height(8.dp))
        PreviewRow(cur)
    }
}

@Composable
private fun ChoiceRow(icon: Int, title: String, value: String, options: List<Pair<String, Int>>, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(vertical = LocalMiLayout.current.sp(7.dp))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (k, res) ->
                SegmentedButton(selected = value == k, onClick = { onPick(k) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) {
                    Text(stringResource(res), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun envName(id: String): String = stringResource(when (id) {
    "airy" -> R.string.ls_env_airy
    "cards" -> R.string.ls_env_cards
    "compact" -> R.string.ls_env_compact
    else -> R.string.ls_env_expressive
})

/** A ready-made environment: a miniature screen in the current colours, drawn with that environment's settings. */
@Composable
private fun EnvironmentTile(id: String, m: MiLayout, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scale by animateFloatAsState(if (selected) 1f else 0.95f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "s")
    val ring by animateColorAsState(if (selected) c.primary else c.outlineVariant.copy(alpha = 0.6f), spring(stiffness = 600f), label = "r")
    Column(Modifier.width(108.dp).graphicsLayer { scaleX = scale; scaleY = scale }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Box(
                Modifier.size(width = 104.dp, height = 150.dp).clip(RoundedCornerShape(22.dp))
                    .border(if (selected) 3.dp else 1.dp, ring, RoundedCornerShape(22.dp))
                    .background(c.surface).clickable(onClick = onClick).padding(10.dp),
            ) { MiniScreen(m) }
            androidx.compose.animation.AnimatedVisibility(selected, Modifier.align(Alignment.TopEnd).padding(6.dp),
                enter = scaleIn(spring(dampingRatio = 0.4f, stiffness = 600f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimary, modifier = Modifier.size(15.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(envName(id), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) c.primary else c.onSurface, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MiniScreen(m: MiLayout) {
    val c = MaterialTheme.colorScheme
    val gap: Dp = 5.dp * m.space
    val r: Dp = 9.dp * m.cornerScale
    fun Modifier.card(): Modifier = this
        .then(if (m.elevated) Modifier.shadow(2.dp, RoundedCornerShape(r)) else Modifier)
        .clip(RoundedCornerShape(r))
        .background(if (m.outlined) c.surfaceContainerLowest else c.surfaceContainerHigh)
        .then(if (m.outlined) Modifier.border(1.dp, c.outlineVariant, RoundedCornerShape(r)) else Modifier)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
        Box(Modifier.width(46.dp).height(7.dp).clip(CircleShape).background(c.onSurface.copy(alpha = 0.75f)))
        Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(c.surfaceContainerHigh))
        if (m.appsList) repeat(if (m.density == "compact") 4 else if (m.density == "roomy") 3 else 3) {
            Row(Modifier.fillMaxWidth().card().padding(horizontal = 5.dp, vertical = 4.dp * m.space), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(c.primary.copy(alpha = 0.8f)))
                Spacer(Modifier.width(5.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(c.onSurface.copy(alpha = 0.7f)))
                    Box(Modifier.width(46.dp).height(3.dp).clip(CircleShape).background(c.onSurfaceVariant.copy(alpha = 0.45f)))
                }
            }
        } else repeat(if (m.density == "compact") 3 else 2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                repeat(if (m.density == "compact") 4 else 3) { i ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(if (m.density == "compact") 13.dp else 17.dp).clip(RoundedCornerShape(6.dp * m.cornerScale))
                            .background(listOf(c.primary, c.tertiary, c.secondary, c.primaryContainer)[i % 4].copy(alpha = 0.85f)))
                        Spacer(Modifier.height(3.dp))
                        Box(Modifier.width(14.dp).height(3.dp).clip(CircleShape).background(c.onSurfaceVariant.copy(alpha = 0.5f)))
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(r + 4.dp)).background(c.surfaceContainerHighest))
    }
}

/** The live sample: one Apps-list row in the current style. */
@Composable
private fun PreviewRow(l: MiLayout) {
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val version = androidx.compose.runtime.remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    val shape = RoundedCornerShape(l.r(24.dp))
    Surface(
        shape = shape,
        color = if (l.outlined) c.surfaceContainerLowest else c.surfaceContainer,
        border = if (l.outlined) BorderStroke(1.dp, c.outlineVariant) else null,
        shadowElevation = if (l.elevated) 3.dp else 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = l.sp(14.dp)), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(ctx.packageName, if (l.density == "compact") 42.dp else 48.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                val align = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
                Text(ctx.packageName, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr), color = c.onSurfaceVariant, maxLines = 1,
                    textAlign = align, modifier = Modifier.fillMaxWidth())
                Text("v$version", style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = c.onSurfaceVariant, maxLines = 1,
                    textAlign = align, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
