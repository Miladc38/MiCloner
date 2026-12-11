package com.milad.micloner.ui.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.palette.graphics.Palette
import com.milad.micloner.R

/** v1.4.0: vivid swatches for tint / badge (Material A-tones + Mi Cloner's lapis, firouzeh, saffron). */
val VIVID_SWATCHES: List<Color> = listOf(
    Color(0xFFFF1744), Color(0xFFFF4081), Color(0xFFD500F9), Color(0xFF7C4DFF), Color(0xFF3D5AFE), Color(0xFF2979FF),
    Color(0xFF00B0FF), Color(0xFF00E5FF), Color(0xFF1DE9B6), Color(0xFF00E676), Color(0xFF76FF03), Color(0xFFFFEA00),
    Color(0xFFFFC400), Color(0xFFFF9100), Color(0xFFFF3D00), Color(0xFF26418F), Color(0xFF1FA89B), Color(0xFFF2A516),
    Color(0xFF111318), Color(0xFFFFFFFF),
)

object RecentColors {
    private const val KEY = "recent_colors"
    fun get(ctx: Context): List<Int> = ctx.getSharedPreferences("mc_ui", Context.MODE_PRIVATE).getString(KEY, "")!!
        .split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }
    fun add(ctx: Context, argb: Int) {
        val list = (listOf(argb) + get(ctx).filter { it != argb }).take(10)
        ctx.getSharedPreferences("mc_ui", Context.MODE_PRIVATE).edit()
            .putString(KEY, list.joinToString(",") { Integer.toHexString(it) }).apply()
    }
}

/** Colours taken from the app icon (Palette API): vibrant first. */
fun iconColors(bmp: Bitmap?): List<Color> {
    if (bmp == null) return emptyList()
    val p = runCatching { Palette.from(bmp).maximumColorCount(16).generate() }.getOrNull() ?: return emptyList()
    return listOfNotNull(p.vibrantSwatch, p.darkVibrantSwatch, p.lightVibrantSwatch, p.mutedSwatch, p.darkMutedSwatch, p.dominantSwatch)
        .map { Color(it.rgb) }.distinctBy { it.toArgb() }
}

fun Color.toHex(withAlpha: Boolean = alpha < 1f): String {
    val v = toArgb()
    return if (withAlpha) "#%08X".format(v) else "#%06X".format(v and 0xFFFFFF)
}

fun parseHex(s: String): Color? {
    val t = s.trim().removePrefix("#")
    return when (t.length) {
        6 -> t.toLongOrNull(16)?.let { Color((0xFF000000 or it).toInt()) }
        8 -> t.toLongOrNull(16)?.let { Color(it.toInt()) }
        else -> null
    }
}

/**
 * Full colour picker: saturation/value square with a draggable thumb, hue bar, alpha bar, HEX field (#RRGGBB or #AARRGGBB),
 * recent colours and colours from the app icon. Gradients are always drawn left-to-right (also in RTL).
 */
@Composable
fun ColorPickerDialog(initial: Color, iconBitmap: Bitmap?, allowAlpha: Boolean = true, onDismiss: () -> Unit, onPick: (Color) -> Unit) {
    val ctx = LocalContext.current
    val hsv0 = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) } }
    var hue by remember { mutableFloatStateOf(hsv0[0]) }
    var sat by remember { mutableFloatStateOf(hsv0[1]) }
    var value by remember { mutableFloatStateOf(hsv0[2]) }
    var alpha by remember { mutableFloatStateOf(if (allowAlpha) initial.alpha else 1f) }
    val color = Color(android.graphics.Color.HSVToColor((alpha * 255).toInt(), floatArrayOf(hue, sat, value)))
    var hex by remember { mutableStateOf(color.toHex(allowAlpha && alpha < 1f)) }
    var hexError by remember { mutableStateOf(false) }
    val recents = remember { RecentColors.get(ctx).map { Color(it) } }
    val fromIcon = remember(iconBitmap) { iconColors(iconBitmap) }
    fun setColor(col: Color) {
        val h = FloatArray(3); android.graphics.Color.colorToHSV(col.toArgb(), h)
        hue = h[0]; sat = h[1]; value = h[2]; if (allowAlpha) alpha = col.alpha
        hex = col.toHex(allowAlpha && col.alpha < 1f); hexError = false
    }
    fun syncHex() { hex = color.toHex(allowAlpha && alpha < 1f); hexError = false }
    val c = MaterialTheme.colorScheme

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(32.dp), color = c.surfaceContainerHigh, modifier = Modifier.padding(16.dp).fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cp_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    // old → new preview
                    Box(Modifier.size(28.dp).clip(CircleShape).background(initial).border(1.dp, c.outlineVariant, CircleShape))
                    Text(" → ", color = c.onSurfaceVariant)
                    Box(Modifier.size(36.dp).clip(CircleShape).background(color).border(1.dp, c.outlineVariant, CircleShape))
                }
                Spacer(Modifier.height(16.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    // saturation (x) / value (y) square
                    val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1.35f).clip(RoundedCornerShape(20.dp))
                            .semantics { contentDescription = "saturation and brightness" }
                            .pointerInput(Unit) {
                                fun upd(o: Offset) {
                                    sat = (o.x / size.width).coerceIn(0f, 1f); value = 1f - (o.y / size.height).coerceIn(0f, 1f); syncHex()
                                }
                                detectTapGestures { upd(it) }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(onDragStart = { o ->
                                    sat = (o.x / size.width).coerceIn(0f, 1f); value = 1f - (o.y / size.height).coerceIn(0f, 1f); syncHex()
                                }) { ch, _ ->
                                    sat = (ch.position.x / size.width).coerceIn(0f, 1f); value = 1f - (ch.position.y / size.height).coerceIn(0f, 1f); syncHex()
                                }
                            },
                    ) {
                        Canvas(Modifier.matchParentSize()) {
                            drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
                            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                            val p = Offset(sat * size.width, (1f - value) * size.height)
                            drawCircle(Color.Black.copy(alpha = 0.25f), 15.dp.toPx(), p)
                            drawCircle(Color.White, 13.dp.toPx(), p, style = Stroke(3.dp.toPx()))
                            drawCircle(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))), 10.dp.toPx(), p)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    // hue bar
                    val hues = remember { (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) } }
                    SliderBar(hue / 360f, Brush.horizontalGradient(hues), "hue") { hue = it * 360f; syncHex() }
                    if (allowAlpha) {
                        Spacer(Modifier.height(12.dp))
                        val opaque = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
                        SliderBar(alpha, Brush.horizontalGradient(listOf(opaque.copy(alpha = 0f), opaque)), "alpha", checker = true) { alpha = it; syncHex() }
                    }
                }
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = hex, singleLine = true, isError = hexError,
                    onValueChange = { t -> hex = t.take(9); parseHex(t)?.let { setColor(if (allowAlpha) it else it.copy(alpha = 1f)); hex = t.take(9) } ?: run { hexError = t.length >= 7 } },
                    label = { Text(stringResource(R.string.cp_hex)) },
                    supportingText = { Text(stringResource(if (allowAlpha) R.string.cp_hex_hint_alpha else R.string.cp_hex_hint)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                )
                if (fromIcon.isNotEmpty()) SwatchStrip(stringResource(R.string.cp_from_icon), fromIcon, color) { setColor(it) }
                if (recents.isNotEmpty()) SwatchStrip(stringResource(R.string.cp_recent), recents, color) { setColor(it) }
                SwatchStrip(stringResource(R.string.cp_vivid), VIVID_SWATCHES, color) { setColor(it) }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { RecentColors.add(ctx, color.toArgb()); onPick(color) }, shape = CircleShape) { Text(stringResource(R.string.cp_select)) }
                }
            }
        }
    }
}

@Composable
private fun SliderBar(fraction: Float, brush: Brush, label: String, checker: Boolean = false, onChange: (Float) -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures { onChange((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { onChange((it.x / size.width).coerceIn(0f, 1f)) }) { ch, _ ->
                    onChange((ch.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val r = CornerRadius(size.height / 2)
            if (checker) {
                val cell = size.height / 3
                var x = 0f; var i = 0
                while (x < size.width) {
                    for (row in 0..2) if ((i + row) % 2 == 0) drawRect(Color(0xFFCCCCCC), Offset(x, row * cell), androidx.compose.ui.geometry.Size(cell, cell))
                    x += cell; i++
                }
            }
            drawRoundRect(brush, cornerRadius = r)
            val cx = (fraction * size.width).coerceIn(size.height / 2, size.width - size.height / 2)
            drawCircle(Color.Black.copy(alpha = 0.25f), size.height / 2 + 2.dp.toPx(), Offset(cx, size.height / 2))
            drawCircle(Color.White, size.height / 2, Offset(cx, size.height / 2), style = Stroke(3.dp.toPx()))
        }
    }
}

@Composable
private fun SwatchStrip(title: String, colors: List<Color>, selected: Color, onPick: (Color) -> Unit) {
    val c = MaterialTheme.colorScheme
    Spacer(Modifier.height(12.dp))
    Text(title, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
    Spacer(Modifier.height(6.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(colors) { col ->
            val sel = col.toArgb() == selected.toArgb()
            val ring by animateDpAsState(if (sel) 3.dp else 1.dp, spring(dampingRatio = 0.5f, stiffness = 800f), label = "ring")
            Box(
                Modifier.size(36.dp).clip(CircleShape).border(ring, if (sel) c.onSurface else c.outlineVariant, CircleShape)
                    .padding(if (sel) 4.dp else 0.dp).clip(CircleShape).background(col).clickable { onPick(col) }
                    .semantics { contentDescription = col.toHex() },
            )
        }
    }
}
