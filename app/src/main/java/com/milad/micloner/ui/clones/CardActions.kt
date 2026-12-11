package com.milad.micloner.ui.clones

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One action of a clone card's bottom row. */
data class CardAction(val icon: Int, val label: String, val kind: Kind, val onClick: () -> Unit) {
    enum class Kind { TEXT, TONAL, FILLED }
}

/**
 * v1.7.1 #6: the action row of a clone card. Buttons are always one line at their natural size; when the row has no
 * room (narrow phone, long Persian label, font scale up to 140 %+), the least important actions (first in the list)
 * become icon buttons with a tooltip, one at a time, until everything fits. Width is measured with the real text
 * style and the current font scale, so the decision matches what is drawn.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveActions(actions: List<CardAction>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val density = LocalDensity.current
        val gap = 8.dp
        val iconSize = 48.dp
        val full: List<Dp> = remember(actions.map { it.label to it.kind }, style, density.fontScale) {
            actions.map { a ->
                val text = with(density) { measurer.measure(a.label, style, maxLines = 1, softWrap = false).size.width.toDp() }
                when (a.kind) {
                    CardAction.Kind.TEXT -> text + 24.dp + 2.dp
                    else -> text + 16.dp + 24.dp + 18.dp + 8.dp + 2.dp
                }
            }
        }
        val compact = BooleanArray(actions.size)
        var total = full.fold(0.dp) { s, w -> s + w } + gap * (actions.size - 1)
        for (i in actions.indices) {
            if (total <= maxWidth) break
            total -= full[i] - iconSize
            compact[i] = true
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            actions.forEachIndexed { i, a -> if (compact[i]) IconAction(a) else FullAction(a) }
        }
    }
}

@Composable
private fun FullAction(a: CardAction) {
    val label: @Composable () -> Unit = { Text(a.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
    when (a.kind) {
        CardAction.Kind.TEXT -> TextButton(onClick = a.onClick) { label() }
        CardAction.Kind.TONAL -> FilledTonalButton(onClick = a.onClick, shape = CircleShape, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 24.dp, top = 8.dp, bottom = 8.dp)) {
            Icon(painterResource(a.icon), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); label()
        }
        CardAction.Kind.FILLED -> Button(onClick = a.onClick, shape = CircleShape, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 24.dp, top = 8.dp, bottom = 8.dp)) {
            Icon(painterResource(a.icon), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); label()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IconAction(a: CardAction) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(a.label) } },
        state = rememberTooltipState(),
    ) {
        val icon: @Composable () -> Unit = { Icon(painterResource(a.icon), a.label, Modifier.size(20.dp)) }
        when (a.kind) {
            CardAction.Kind.TEXT -> IconButton(onClick = a.onClick) { icon() }
            CardAction.Kind.TONAL -> FilledTonalIconButton(onClick = a.onClick) { icon() }
            CardAction.Kind.FILLED -> FilledIconButton(onClick = a.onClick) { icon() }
        }
    }
}
