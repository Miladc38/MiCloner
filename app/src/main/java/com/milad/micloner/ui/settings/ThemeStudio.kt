package com.milad.micloner.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.engine.ThemeKit
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.editor.ColorPickerDialog
import com.milad.micloner.ui.editor.VIVID_SWATCHES
import com.milad.micloner.ui.theme.brandScheme
import org.json.JSONArray
import org.json.JSONObject

/** v1.5.0 #69 "My themes" storage (JSON array in V150Prefs.myThemes). */
object MyThemes {
    fun toJson(s: ThemeKit.Spec): JSONObject = JSONObject().put("id", s.id).put("name", s.name).put("primary", s.primary)
        .put("tertiary", s.tertiary ?: JSONObject.NULL).put("accent", s.accent ?: JSONObject.NULL).put("style", s.style.name)
        .put("corners", s.corners.toDouble()).put("glow", s.glow.toDouble()).put("aurora", s.aurora).put("tint", s.tint.toDouble())

    fun fromJson(o: JSONObject): ThemeKit.Spec? = runCatching {
        ThemeKit.Spec(
            id = o.getString("id").takeIf { it.startsWith("my:") } ?: return null, name = o.optString("name", "").take(40), primary = o.getInt("primary"),
            tertiary = if (o.isNull("tertiary")) null else o.optInt("tertiary"),
            accent = if (o.isNull("accent")) null else o.optInt("accent"),
            style = runCatching { ThemeKit.Style.valueOf(o.optString("style")) }.getOrDefault(ThemeKit.Style.TONAL),
            corners = o.optDouble("corners", 1.0).toFloat().coerceIn(0.5f, 1.5f),
            glow = o.optDouble("glow", 0.6).toFloat().coerceIn(0f, 1f),
            aurora = o.optBoolean("aurora", false),
            tint = o.optDouble("tint", 0.5).toFloat().coerceIn(0f, 1f),
        )
    }.getOrNull()

    fun parse(json: String?): List<ThemeKit.Spec> = runCatching {
        val a = JSONArray(json ?: "[]"); (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::fromJson) }
    }.getOrDefault(emptyList())

    fun write(list: List<ThemeKit.Spec>): String = JSONArray().apply { list.forEach { put(toJson(it)) } }.toString()
}

/** Display name of a built-in preset (Persian / English) or the user's own name. */
@Composable
fun themeName(s: ThemeKit.Spec): String = when (s.id) {
    "ayineh" -> stringResource(R.string.th_ayineh)
    "firouzeh" -> stringResource(R.string.th_firouzeh)
    "anar" -> stringResource(R.string.th_anar)
    "zafaran" -> stringResource(R.string.th_zafaran)
    "yalda" -> stringResource(R.string.th_yalda)
    "jangal" -> stringResource(R.string.th_jangal)
    "kavir" -> stringResource(R.string.th_kavir)
    "khazar" -> stringResource(R.string.th_khazar)
    "shokufeh" -> stringResource(R.string.th_shokufeh)
    "morakkab" -> stringResource(R.string.th_morakkab)
    "shab" -> stringResource(R.string.th_shab)
    "nilufar" -> stringResource(R.string.th_nilufar)
    "mes" -> stringResource(R.string.th_mes)
    "aseman" -> stringResource(R.string.th_aseman)
    "narenj" -> stringResource(R.string.th_narenj)
    "pesteh" -> stringResource(R.string.th_pesteh)
    "lajvar" -> stringResource(R.string.th_lajvar)
    else -> s.name.ifBlank { stringResource(R.string.th_untitled) }
}

@Composable
private fun themeMood(s: ThemeKit.Spec): String = when (s.id) {
    "ayineh" -> stringResource(R.string.thm_ayineh)
    "firouzeh" -> stringResource(R.string.thm_firouzeh)
    "anar" -> stringResource(R.string.thm_anar)
    "zafaran" -> stringResource(R.string.thm_zafaran)
    "yalda" -> stringResource(R.string.thm_yalda)
    "jangal" -> stringResource(R.string.thm_jangal)
    "kavir" -> stringResource(R.string.thm_kavir)
    "khazar" -> stringResource(R.string.thm_khazar)
    "shokufeh" -> stringResource(R.string.thm_shokufeh)
    "morakkab" -> stringResource(R.string.thm_morakkab)
    "shab" -> stringResource(R.string.thm_shab)
    "nilufar" -> stringResource(R.string.thm_nilufar)
    "mes" -> stringResource(R.string.thm_mes)
    "aseman" -> stringResource(R.string.thm_aseman)
    "narenj" -> stringResource(R.string.thm_narenj)
    "pesteh" -> stringResource(R.string.thm_pesteh)
    "lajvar" -> stringResource(R.string.thm_lajvar)
    else -> stringResource(R.string.th_mine)
}

/** Role table for previews; "ayineh" previews the hand-tuned brand scheme. */
private fun previewRoles(s: ThemeKit.Spec, dark: Boolean): Map<String, Color> {
    if (s.id == "ayineh") {
        val b = brandScheme(dark)
        return mapOf("background" to b.background, "primary" to b.primary, "onPrimary" to b.onPrimary, "tertiary" to b.tertiary,
            "surfaceContainer" to b.surfaceContainer, "surfaceContainerHigh" to b.surfaceContainerHigh, "onSurface" to b.onSurface,
            "onSurfaceVariant" to b.onSurfaceVariant, "primaryContainer" to b.primaryContainer, "accent" to Color(0xFFF0A43A),
            "glow" to (if (dark) b.tertiary else b.primary), "glow2" to (if (dark) b.primary else b.tertiary))
    }
    return ThemeKit.scheme(s, dark).mapValues { Color(it.value) }
}

/** A tiny phone screen in the theme's colours: glow, title bar, two cards, floating nav, accent sparkle. */
private fun DrawScope.mock(r: Map<String, Color>, s: ThemeKit.Spec) {
    val w = size.width; val h = size.height
    val k = s.corners
    drawRect(r.getValue("background"))
    drawCircle(Brush.radialGradient(listOf(r.getValue("glow").copy(alpha = 0.35f * (0.4f + s.glow)), Color.Transparent), Offset(w * 0.15f, h * 0.05f), w * 0.9f), w * 0.9f, Offset(w * 0.15f, h * 0.05f))
    if (s.aurora) drawCircle(Brush.radialGradient(listOf(r.getValue("glow2").copy(alpha = 0.28f), Color.Transparent), Offset(w * 0.95f, h * 0.45f), w * 0.8f), w * 0.8f, Offset(w * 0.95f, h * 0.45f))
    // title
    drawRoundRect(r.getValue("onSurface").copy(alpha = 0.85f), Offset(w * 0.1f, h * 0.08f), Size(w * 0.5f, h * 0.045f), CornerRadius(h * 0.03f))
    drawRoundRect(r.getValue("onSurfaceVariant").copy(alpha = 0.5f), Offset(w * 0.1f, h * 0.15f), Size(w * 0.32f, h * 0.025f), CornerRadius(h * 0.02f))
    // hero card
    val cr = CornerRadius(w * 0.09f * k)
    drawRoundRect(r.getValue("primaryContainer"), Offset(w * 0.08f, h * 0.22f), Size(w * 0.84f, h * 0.2f), cr)
    drawCircle(r.getValue("primary"), w * 0.07f, Offset(w * 0.22f, h * 0.32f))
    drawRoundRect(r.getValue("primary").copy(alpha = 0.55f), Offset(w * 0.36f, h * 0.29f), Size(w * 0.42f, h * 0.025f), CornerRadius(h))
    drawRoundRect(r.getValue("primary").copy(alpha = 0.3f), Offset(w * 0.36f, h * 0.34f), Size(w * 0.28f, h * 0.022f), CornerRadius(h))
    // list cards
    for (i in 0..1) {
        val y = h * (0.46f + i * 0.15f)
        drawRoundRect(r.getValue("surfaceContainerHigh"), Offset(w * 0.08f, y), Size(w * 0.84f, h * 0.12f), CornerRadius(w * 0.07f * k))
        drawCircle(if (i == 0) r.getValue("tertiary") else r.getValue("primary"), w * 0.055f, Offset(w * 0.2f, y + h * 0.06f))
        drawRoundRect(r.getValue("onSurfaceVariant").copy(alpha = 0.45f), Offset(w * 0.32f, y + h * 0.045f), Size(w * 0.45f, h * 0.022f), CornerRadius(h))
    }
    // floating pill nav
    drawRoundRect(r.getValue("surfaceContainer"), Offset(w * 0.14f, h * 0.84f), Size(w * 0.72f, h * 0.09f), CornerRadius(h))
    drawRoundRect(r.getValue("primary"), Offset(w * 0.17f, h * 0.853f), Size(w * 0.26f, h * 0.064f), CornerRadius(h))
    for (i in 0..2) drawCircle(r.getValue("onSurfaceVariant").copy(alpha = 0.6f), w * 0.022f, Offset(w * (0.53f + i * 0.1f), h * 0.885f))
    // accent sparkle on the hero card
    drawCircle(r.getValue("accent"), w * 0.035f, Offset(w * 0.84f, h * 0.25f))
}

@Composable
fun ThemePreview(spec: ThemeKit.Spec, modifier: Modifier = Modifier) {
    val light = remember(spec) { previewRoles(spec, false) }
    val dark = remember(spec) { previewRoles(spec, true) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        mock(light, spec)
        // dark half on the diagonal (mirrored in RTL)
        val p = Path().apply {
            if (!rtl) { moveTo(size.width, size.height * 0.28f); lineTo(size.width, size.height); lineTo(0f, size.height); lineTo(0f, size.height * 0.72f) }
            else { moveTo(0f, size.height * 0.28f); lineTo(0f, size.height); lineTo(size.width, size.height); lineTo(size.width, size.height * 0.72f) }
            close()
        }
        clipPath(p) { mock(dark, spec) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThemeTile(spec: ThemeKit.Spec, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scale by animateFloatAsState(if (selected) 1f else 0.94f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "s")
    val ring by animateColorAsState(if (selected) c.primary else c.outlineVariant.copy(alpha = 0.6f), spring(stiffness = 600f), label = "r")
    Column(Modifier.width(118.dp).graphicsLayer { scaleX = scale; scaleY = scale }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            ThemePreview(spec, Modifier.size(width = 112.dp, height = 168.dp).clip(RoundedCornerShape(22.dp))
                .border(if (selected) 3.dp else 1.dp, ring, RoundedCornerShape(22.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLong))
            androidx.compose.animation.AnimatedVisibility(selected, Modifier.align(Alignment.TopEnd).padding(8.dp),
                enter = scaleIn(spring(dampingRatio = 0.4f, stiffness = 600f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimary, modifier = Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(themeName(spec), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (selected) c.primary else c.onSurface)
        Text(themeMood(spec), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
    }
}

/** Settings → Appearance: built-in presets, "My themes", and the theme designer. */
@Composable
fun ThemeStudioCard(dynamicOn: Boolean, onDynamicOff: () -> Unit) {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val current by graph.v150.theme.collectAsState()
    val myJson by graph.v150.myThemes.collectAsState()
    val mine = remember(myJson) { MyThemes.parse(myJson) }
    var editing by remember { mutableStateOf<ThemeKit.Spec?>(null) }
    SectionCard(stringResource(R.string.th_title), icon = R.drawable.ms_format_paint) {
        Text(stringResource(R.string.th_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        if (dynamicOn) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.tertiaryContainer).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.th_dynamic_on), style = MaterialTheme.typography.bodySmall, color = c.onTertiaryContainer, modifier = Modifier.weight(1f))
                TextButton(onClick = onDynamicOff) { Text(stringResource(R.string.th_use_themes)) }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(ThemeKit.PRESETS, key = { it.id }) { s ->
                ThemeTile(s, current == s.id && !dynamicOn, onClick = { graph.v150.setTheme(s.id) },
                    onLong = { editing = s.copy(id = ThemeKit.newId(), name = "") })
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.th_mine_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = {
                val base = ThemeKit.preset(current) ?: mine.firstOrNull { it.id == current } ?: ThemeKit.PRESETS[1]
                editing = base.copy(id = ThemeKit.newId(), name = "")
            }, shape = CircleShape) {
                Icon(painterResource(R.drawable.ms_add), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.th_new))
            }
        }
        Text(stringResource(R.string.th_mine_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        if (mine.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(mine, key = { it.id }) { s ->
                    ThemeTile(s, current == s.id && !dynamicOn, onClick = { graph.v150.setTheme(s.id) }, onLong = { editing = s })
                }
            }
        }
    }
    editing?.let { e ->
        ThemeDesigner(
            initial = e,
            isNew = mine.none { it.id == e.id },
            onDismiss = { editing = null },
            onSave = { s ->
                val list = mine.filterNot { it.id == s.id } + s
                graph.v150.setMyThemes(MyThemes.write(list)); graph.v150.setTheme(s.id); editing = null
            },
            onDelete = { s ->
                graph.v150.setMyThemes(MyThemes.write(mine.filterNot { it.id == s.id }))
                if (current == s.id) graph.v150.setTheme("ayineh")
                editing = null
            },
        )
    }
}

private val THEME_SEEDS = listOf(
    Color(0xFF2E4AA8), Color(0xFF0E9F95), Color(0xFFB3123A), Color(0xFFE8890C), Color(0xFF4B2A8C), Color(0xFF2F6B3A),
    Color(0xFFC0703E), Color(0xFF0B5D8C), Color(0xFFD9668A), Color(0xFF2B2B2B),
    // v2.1.0
    Color(0xFF1E7BD8), Color(0xFFE65A1E), Color(0xFF6E9B2F), Color(0xFF283C9C),
) + VIVID_SWATCHES

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeDesigner(initial: ThemeKit.Spec, isNew: Boolean, onDismiss: () -> Unit, onSave: (ThemeKit.Spec) -> Unit, onDelete: (ThemeKit.Spec) -> Unit) {
    val c = MaterialTheme.colorScheme
    var s by remember { mutableStateOf(initial) }
    var picker by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(stringResource(if (isNew) R.string.th_designer_new else R.string.th_designer_edit), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                ThemePreview(s, Modifier.weight(1f).height(230.dp).clip(RoundedCornerShape((24 * s.corners).dp)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(s.name, { s = s.copy(name = it.take(40)) }, label = { Text(stringResource(R.string.th_name)) }, singleLine = true, shape = MaterialTheme.shapes.medium)
                    ColorRow(stringResource(R.string.th_primary), Color(s.primary)) { picker = "primary" }
                    ColorRow(stringResource(R.string.th_tertiary), s.tertiary?.let { Color(it) }) { picker = "tertiary" }
                    ColorRow(stringResource(R.string.th_accent), s.accent?.let { Color(it) }) { picker = "accent" }
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(THEME_SEEDS) { col ->
                    val sel = Color(s.primary) == col
                    Box(Modifier.size(if (sel) 38.dp else 32.dp).clip(CircleShape).background(col)
                        .border(if (sel) 3.dp else 0.dp, c.onSurface, CircleShape).clickable { s = s.copy(primary = col.toArgb()) })
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.th_style), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            val styles = listOf(ThemeKit.Style.TONAL to R.string.th_style_tonal, ThemeKit.Style.VIBRANT to R.string.th_style_vibrant,
                ThemeKit.Style.FIDELITY to R.string.th_style_fidelity, ThemeKit.Style.MONO to R.string.th_style_mono)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                styles.forEachIndexed { i, (st, res) ->
                    SegmentedButton(selected = s.style == st, onClick = { s = s.copy(style = st) }, shape = SegmentedButtonDefaults.itemShape(i, styles.size)) {
                        Text(stringResource(res), maxLines = 1)
                    }
                }
            }
            SliderRow(stringResource(R.string.th_corners), s.corners, 0.5f..1.5f, if (s.corners < 0.8f) stringResource(R.string.th_corners_crisp) else if (s.corners > 1.2f) stringResource(R.string.th_corners_round) else stringResource(R.string.th_corners_default)) { s = s.copy(corners = it) }
            SliderRow(stringResource(R.string.th_glow), s.glow, 0f..1f, "${(s.glow * 100).toInt()}%") { s = s.copy(glow = it) }
            SliderRow(stringResource(R.string.th_tint), s.tint, 0f..1f, "${(s.tint * 100).toInt()}%") { s = s.copy(tint = it) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.th_aurora), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.th_aurora_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                Switch(s.aurora, { s = s.copy(aurora = it) })
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!isNew) TextButton(onClick = { onDelete(s) }) { Text(stringResource(R.string.th_delete), color = c.error) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { onSave(s) }, shape = CircleShape) { Text(stringResource(R.string.th_save_apply)) }
            }
        }
    }
    picker?.let { which ->
        val init = when (which) { "tertiary" -> s.tertiary; "accent" -> s.accent; else -> s.primary }?.let { Color(it) } ?: Color(s.primary)
        ColorPickerDialog(initial = init, iconBitmap = null, allowAlpha = false, onDismiss = { picker = null }) { col ->
            val v = col.copy(alpha = 1f).toArgb()
            s = when (which) { "tertiary" -> s.copy(tertiary = v); "accent" -> s.copy(accent = v); else -> s.copy(primary = v) }
            picker = null
        }
    }
}

@Composable
private fun ColorRow(label: String, color: Color?, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(color ?: Color.Transparent).border(1.dp, c.outline, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(if (color == null) "$label · ${stringResource(R.string.th_auto)}" else label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, onChange: (Float) -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value, onChange, valueRange = range)
    }
}

/** A clone row as it looks in Mi Cloner (icon, name, where it comes from, status), with its text scaled by [factor]. */
@Composable
private fun TextSizePreview(factor: Float) {
    val c = MaterialTheme.colorScheme
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * factor),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHighest).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(com.milad.micloner.ui.theme.Brand.Firouzeh), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ms_send_to_mobile), null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ts_sample_name), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(stringResource(R.string.ts_sample_sub), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            com.milad.micloner.ui.components.StatusPill(stringResource(R.string.clone_installed), c.tertiaryContainer, c.onTertiaryContainer)
        }
    }
}

/** v1.5.0 #70: in-app text size 85–140 %, applied live (density font scale at the root). */
@Composable
fun TextSizeCard() {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val scale by graph.v150.textScale.collectAsState()
    var local by remember(scale) { mutableStateOf(scale) }
    SectionCard(stringResource(R.string.ts_title), icon = R.drawable.ms_format_size) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("A", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            Slider(local, { local = (Math.round(it * 20) / 20f) }, valueRange = 0.85f..1.4f, steps = 10,
                onValueChangeFinished = { graph.v150.setTextScale(local) }, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            Text("A", style = MaterialTheme.typography.headlineSmall, color = c.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(String.format(java.util.Locale.getDefault(), "%d%%", Math.round(local * 100)), style = MaterialTheme.typography.titleMedium, color = c.primary, modifier = Modifier.weight(1f))
            if (scale != 1f) TextButton(onClick = { local = 1f; graph.v150.setTextScale(1f) }) { Text(stringResource(R.string.ts_reset)) }
        }
        // v1.7.2 #10: the preview is a real piece of the app — a clone row — drawn at the size being chosen
        TextSizePreview(local / scale.coerceAtLeast(0.1f))
    }
}
