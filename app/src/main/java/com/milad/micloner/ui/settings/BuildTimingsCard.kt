package com.milad.micloner.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.BuildTimings
import com.milad.micloner.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** v1.5.0 #80: where the time goes in each clone build — one stacked bar per build, newest first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuildTimingsCard() {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    var version by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val list by produceState(emptyList<BuildTimings.Entry>(), version) { value = withContext(Dispatchers.IO) { BuildTimings.read(context) } }
    SectionCard(stringResource(R.string.timings_title), icon = R.drawable.ms_timer) {
        Text(stringResource(R.string.timings_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        if (list.isEmpty()) { Text(stringResource(R.string.diag_none), color = c.onSurfaceVariant); return@SectionCard }
        val steps = remember(list) { list.flatMap { it.steps.keys }.filter { it != "total" }.distinct() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            steps.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(stepColor(s)))
                    Spacer(Modifier.width(4.dp))
                    Text(stepLabel(s), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        val maxTotal = list.take(12).maxOf { it.totalMs }.coerceAtLeast(1)
        list.take(12).forEachIndexed { i, e ->
            val grow = remember(e.at) { Animatable(0f) }
            LaunchedEffect(e.at) { kotlinx.coroutines.delay(40L * i); grow.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 260f)) }
            Column(Modifier.padding(vertical = 5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.label.ifEmpty { e.pkg }, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (e.cached) Text(stringResource(R.string.timings_cached), style = MaterialTheme.typography.labelSmall, color = c.tertiary, modifier = Modifier.padding(horizontal = 6.dp))
                    Text(fmt(e.totalMs), style = MaterialTheme.typography.labelLarge, color = c.primary)
                }
                Spacer(Modifier.height(4.dp))
                val frac = e.totalMs.toFloat() / maxTotal
                Row(
                    Modifier.fillMaxWidth(frac.coerceIn(0.04f, 1f)).height(12.dp).clip(RoundedCornerShape(6.dp))
                        .graphicsLayer { scaleX = grow.value; transformOrigin = TransformOrigin(0f, 0.5f) },
                ) {
                    e.steps.filterKeys { it != "total" }.filterValues { it > 0 }.forEach { (k, v) ->
                        Box(Modifier.weight(v.toFloat()).height(12.dp).background(stepColor(k)))
                    }
                }
                val top = e.steps.filterKeys { it != "total" }.maxByOrNull { it.value }
                if (top != null) Text(stringResource(R.string.timings_slowest, stepLabel(top.key), fmt(top.value)), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
        TextButton(onClick = { BuildTimings.clear(context); version++ }) { Text(stringResource(R.string.diag_clear)) }
    }
}

private fun fmt(ms: Long): String = if (ms >= 1000) String.format(Locale.getDefault(), "%.1f s", ms / 1000.0) else String.format(Locale.getDefault(), "%d ms", ms)

private val STEP_COLORS = mapOf(
    "prepare" to Color(0xFF94A3B8), "analyse manifests" to Color(0xFF6366F1), "compatibility scan" to Color(0xFF8B5CF6),
    "dex scan" to Color(0xFFEC4899), "analysis (cached)" to Color(0xFF22C55E), "deep rewrite" to Color(0xFFF43F5E),
    "read APK" to Color(0xFF0EA5E9), "manifest" to Color(0xFF14B8A6), "resources" to Color(0xFF10B981),
    "dex & native" to Color(0xFFF97316), "write" to Color(0xFFEAB308), "sign" to Color(0xFF3B82F6), "install" to Color(0xFFA855F7),
)

@Composable
private fun stepColor(s: String): Color = when (s) {
    "prepare" -> MaterialTheme.colorScheme.outline
    "sign" -> MaterialTheme.colorScheme.primary
    "install" -> MaterialTheme.colorScheme.tertiary
    else -> STEP_COLORS[s] ?: MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun stepLabel(s: String): String = when (s) {
    "prepare" -> stringResource(R.string.ts_prepare)
    "analyse manifests" -> stringResource(R.string.ts_manifests)
    "compatibility scan" -> stringResource(R.string.ts_compat)
    "dex scan" -> stringResource(R.string.ts_dexscan)
    "analysis (cached)" -> stringResource(R.string.ts_cached)
    "deep rewrite" -> stringResource(R.string.ts_deep)
    "read APK" -> stringResource(R.string.ts_read)
    "manifest" -> stringResource(R.string.ts_manifest)
    "resources" -> stringResource(R.string.ts_resources)
    "dex & native" -> stringResource(R.string.ts_dex)
    "write" -> stringResource(R.string.ts_write)
    "sign" -> stringResource(R.string.ts_sign)
    "install" -> stringResource(R.string.ts_install)
    else -> s
}
