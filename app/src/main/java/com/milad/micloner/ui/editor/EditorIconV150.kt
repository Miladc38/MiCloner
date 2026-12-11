package com.milad.micloner.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.IconRenderer
import com.milad.micloner.core.IconStyle

internal fun signedPct(v: Float): String = (if (v > 0) "+" else "") + Math.round(v * 200) + "%"

private val BADGE_QUICK = listOf("💼", "🏠", "🎮", "⭐", "🔒", "❤️", "W", "Biz", "2nd", "دوم")

/** v1.5.0 #61: number badge or letters / emoji (TwinnDroid's text badge idea, own renderer). */
@Composable
internal fun BadgeKindRow(style: IconStyle, index: Int, onChange: (IconStyle) -> Unit) {
    val textMode = style.badgeText != null
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(!textMode, { onChange(style.copy(badgeText = null, badge = style.badge ?: index)) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.badge_number)) }
        SegmentedButton(textMode, { onChange(style.copy(badgeText = style.badgeText ?: "W")) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.badge_text)) }
    }
    AnimatedVisibility(textMode, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(top = 8.dp)) {
            OutlinedTextField(
                value = style.badgeText.orEmpty(),
                onValueChange = { v -> onChange(style.copy(badgeText = IconRenderer.badgeLabel(v).ifEmpty { "" })) },
                label = { Text(stringResource(R.string.badge_text_hint)) }, singleLine = true, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(BADGE_QUICK) { q -> FilterChip(selected = style.badgeText == q, onClick = { onChange(style.copy(badgeText = q)) }, label = { Text(q) }, shape = CircleShape) }
            }
        }
    }
}

private val BG_KINDS = listOf("none" to R.string.bg_none, "solid" to R.string.bg_solid, "gradient" to R.string.bg_gradient, "radial" to R.string.bg_radial, "two_tone" to R.string.bg_two_tone)

/** v1.5.0 #63: background designer — solid, linear gradient, radial glow or diagonal two-tone; two colours + angle. */
@Composable
internal fun BackgroundDesigner(style: IconStyle, enabled: Boolean, onChange: (IconStyle) -> Unit, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    AnimatedVisibility(enabled, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).padding(12.dp)) {
            Text(stringResource(R.string.bg_title), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(BG_KINDS) { (k, res) ->
                    val sel = style.bgStyle == k
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onChange(style.copy(bgStyle = k)) }) {
                        BgSwatch(style.copy(bgStyle = k), Modifier.size(48.dp).clip(RoundedCornerShape(16.dp))
                            .border(if (sel) 3.dp else 1.dp, if (sel) c.primary else c.outlineVariant, RoundedCornerShape(16.dp)))
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(res), style = MaterialTheme.typography.labelSmall, color = if (sel) c.primary else c.onSurfaceVariant)
                    }
                }
            }
            AnimatedVisibility(style.bgStyle != "none") {
                Column {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(stringResource(R.string.bg_color1), Color(style.backdrop)) { onPick("bg1") }
                        if (style.bgStyle != "solid") ColorDot(stringResource(R.string.bg_color2), Color(style.bgColor2)) { onPick("bg2") }
                        if (style.bgStyle != "solid") Text("⇄", style = MaterialTheme.typography.titleMedium, color = c.primary,
                            modifier = Modifier.clip(CircleShape).clickable { onChange(style.copy(backdrop = style.bgColor2, bgColor2 = style.backdrop)) }.padding(8.dp))
                    }
                    if (style.bgStyle == "gradient" || style.bgStyle == "two_tone") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.bg_angle), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                            Slider(style.bgAngle, { onChange(style.copy(bgAngle = (Math.round(it / 15f) * 15f))) }, valueRange = 0f..345f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                            Text("${style.bgAngle.toInt()}°", style = MaterialTheme.typography.labelLarge, color = c.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorDot(label: String, color: Color, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(CircleShape).background(c.surfaceContainerHighest).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(color).border(1.dp, c.outline, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun BgSwatch(s: IconStyle, modifier: Modifier) {
    val a = Color(s.backdrop); val b = Color(s.bgColor2)
    Canvas(modifier) {
        when (s.bgStyle) {
            "gradient" -> rotate(s.bgAngle - 90f) { drawRect(Brush.verticalGradient(listOf(a, b)), topLeft = androidx.compose.ui.geometry.Offset(-size.width, -size.height), size = androidx.compose.ui.geometry.Size(size.width * 3, size.height * 3)) }
            "radial" -> drawRect(Brush.radialGradient(listOf(a, b), center = androidx.compose.ui.geometry.Offset(size.width * 0.42f, size.height * 0.36f), radius = size.width * 0.78f))
            "two_tone" -> { drawRect(a); rotate(s.bgAngle - 135f) { clipPath(Path().apply { moveTo(size.width * 2, -size.height); lineTo(size.width * 2, size.height * 2); lineTo(-size.width, size.height * 2); close() }) { drawRect(b, topLeft = androidx.compose.ui.geometry.Offset(-size.width, -size.height), size = androidx.compose.ui.geometry.Size(size.width * 3, size.height * 3)) } } }
            "solid" -> drawRect(a)
            else -> {
                // "none": the original backdrop, crossed out
                drawRect(Color(0xFFF2F2F5))
                drawLine(Color(0xFFB0B3C0), androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, 0f), 3f)
            }
        }
    }
}

/** v1.5.0 #65: one-tap name templates ({app} {n} …). [current] marks the selected one (batch base name). */
@Composable
internal fun NameTemplateChips(current: String?, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 4.dp)) {
        Text(stringResource(R.string.nt_chips), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(com.milad.micloner.engine.NameTemplate.PRESETS.drop(1)) { t ->
                FilterChip(selected = current == t, onClick = { onPick(t) }, shape = CircleShape,
                    label = { Text(t, style = MaterialTheme.typography.labelMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)) })
            }
        }
    }
}
