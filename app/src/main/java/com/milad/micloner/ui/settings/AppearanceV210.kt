package com.milad.micloner.ui.settings

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.data.AppSettings
import com.milad.micloner.data.ThemeMode
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.theme.LocalMiAppearance
import com.milad.micloner.ui.theme.LocalMiContrast
import com.milad.micloner.ui.theme.LocalMiExtras
import com.milad.micloner.ui.theme.LocalMiLayout
import com.milad.micloner.ui.theme.miColorScheme
import kotlinx.coroutines.launch

/**
 * v2.1.0 Settings → Appearance, top of the page: the current look as two live phones (light and dark, drawn with the
 * real colour scheme, contrast, corners and font), the theme's palette as swatches, and the Light / Dark / System
 * choice — tapping a phone picks that mode. Pure black and the phone's wallpaper colours sit right under it.
 */
@Composable
fun AppearancePreviewCard(settings: AppSettings) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val themeId by graph.v150.theme.collectAsState()
    val myThemes by graph.v150.myThemes.collectAsState()
    val contrast = LocalMiContrast.current
    val light = miColorScheme(settings, themeId, myThemes, false, contrast)
    val dark = miColorScheme(settings, themeId, myThemes, true, contrast)
    val isDark = LocalMiExtras.current.isDark
    fun pick(m: ThemeMode) { scope.launch { graph.settings.setTheme(m) } }
    SectionCard(stringResource(R.string.ap_title), icon = R.drawable.ms_palette) {
        Text(stringResource(R.string.ap_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PhoneMock(light, stringResource(R.string.theme_light), active = !isDark, Modifier.weight(1f)) { pick(ThemeMode.LIGHT) }
            PhoneMock(dark, stringResource(R.string.theme_dark), active = isDark, Modifier.weight(1f)) { pick(ThemeMode.DARK) }
        }
        Spacer(Modifier.height(14.dp))
        // the palette of the current theme, named
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Swatch(c.primary, stringResource(R.string.ap_sw_primary))
            Swatch(c.secondary, stringResource(R.string.ap_sw_secondary))
            Swatch(c.tertiary, stringResource(R.string.ap_sw_tertiary))
            Swatch(LocalMiExtras.current.saffron, stringResource(R.string.ap_sw_accent))
            Swatch(c.surfaceContainerHigh, stringResource(R.string.ap_sw_surface))
        }
        Spacer(Modifier.height(16.dp))
        val modes = listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark)
        val icons = listOf(R.drawable.ms_brightness_6, R.drawable.ms_sunny, R.drawable.ms_dark_mode)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { i, (m, res) ->
                SegmentedButton(
                    selected = settings.theme == m, onClick = { pick(m) },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    icon = { SegmentedButtonDefaults.Icon(settings.theme == m) { Icon(painterResource(icons[i]), null, Modifier.size(18.dp)) } },
                ) { Text(stringResource(res), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Spacer(Modifier.height(8.dp))
        com.milad.micloner.ui.components.SwitchRow(stringResource(R.string.amoled), stringResource(R.string.amoled_desc), settings.amoled,
            { scope.launch { graph.settings.setAmoled(it) } }, R.drawable.ms_dark_mode)
        if (Build.VERSION.SDK_INT >= 31) {
            com.milad.micloner.ui.components.SwitchRow(stringResource(R.string.dynamic_color), stringResource(R.string.dynamic_color_desc), settings.dynamicColor,
                { scope.launch { graph.settings.setDynamic(it) } }, R.drawable.ms_palette)
        }
    }
}

@Composable
private fun Swatch(color: Color, label: String) {
    val animated by animateColorAsState(color, spring(stiffness = 300f), label = "sw")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp)) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(animated)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), CircleShape))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/**
 * A miniature Mi Cloner screen drawn in [scheme] with real Compose pieces (title, hero card with a button, two app
 * rows, a switch, the floating bar), so the preview is exactly the app's look in that mode.
 */
@Composable
private fun PhoneMock(scheme: ColorScheme, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val l = LocalMiLayout.current
    val outer = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else if (active) 1f else 0.97f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "pm")
    val ring by animateColorAsState(if (active) outer.primary else outer.outlineVariant.copy(alpha = 0.6f), spring(stiffness = 600f), label = "ring")
    val r: Dp = l.r(26.dp)
    Column(modifier.graphicsLayer { scaleX = scale; scaleY = scale }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(232.dp).clip(RoundedCornerShape(r))
                .border(if (active) 3.dp else 1.dp, ring, RoundedCornerShape(r))
                .background(scheme.background)
                .clickable(src, androidx.compose.material3.ripple(), onClick = onClick)
                .semantics { role = Role.RadioButton; selected = active; contentDescription = label },
        ) {
            MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) { MockContent() }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (active) outer.primary else outer.onSurfaceVariant,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun MockContent() {
    val c = MaterialTheme.colorScheme
    val l = LocalMiLayout.current
    val accent = LocalMiExtras.current.saffron
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.size(120.dp).graphicsLayer { translationX = -30f; translationY = -40f }.clip(CircleShape).background(c.primary.copy(alpha = 0.10f)))
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(l.sp(6.dp))) {
            Text("Mi Cloner", style = MaterialTheme.typography.titleSmall, color = c.primary, maxLines = 1)
            // hero card
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(l.r(14.dp))).background(c.primaryContainer).padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp).clip(RoundedCornerShape(l.r(6.dp))).background(c.primary))
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(c.onPrimaryContainer.copy(alpha = 0.6f)))
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.clip(CircleShape).background(c.primary).padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Text(stringResource(R.string.action_clone), style = MaterialTheme.typography.labelSmall, color = c.onPrimary, maxLines = 1)
                }
            }
            repeat(2) { i ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(l.r(12.dp)))
                        .background(if (l.outlined) c.surfaceContainerLowest else c.surfaceContainerHigh)
                        .then(if (l.outlined) Modifier.border(1.dp, c.outlineVariant, RoundedCornerShape(l.r(12.dp))) else Modifier)
                        .padding(horizontal = 7.dp, vertical = l.sp(6.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(if (i == 0) c.tertiary else c.secondary))
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(Modifier.fillMaxWidth(0.7f).height(4.dp).clip(CircleShape).background(c.onSurface.copy(alpha = 0.75f)))
                        Box(Modifier.fillMaxWidth(0.45f).height(3.dp).clip(CircleShape).background(c.onSurfaceVariant.copy(alpha = 0.5f)))
                    }
                    // a tiny switch: on for the first row
                    Box(Modifier.size(width = 20.dp, height = 11.dp).clip(CircleShape).background(if (i == 0) c.primary else c.surfaceContainerHighest)
                        .border(if (i == 0) 0.dp else 1.dp, c.outline, CircleShape), contentAlignment = if (i == 0) Alignment.CenterEnd else Alignment.CenterStart) {
                        Box(Modifier.padding(horizontal = 2.dp).size(7.dp).clip(CircleShape).background(if (i == 0) c.onPrimary else c.outline))
                    }
                }
            }
        }
        // floating bar
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).clip(CircleShape).background(c.surfaceContainer).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(width = 26.dp, height = 14.dp).clip(CircleShape).background(c.secondaryContainer))
            repeat(3) { Box(Modifier.size(6.dp).clip(CircleShape).background(c.onSurfaceVariant.copy(alpha = 0.6f))) }
        }
    }
}

/**
 * v2.1.0 "Readability & motion": contrast (System / Standard / Medium / High — for every theme, including the phone's
 * wallpaper colours), motion (expressive springs or calmer standard motion), the app font (Vazirmatn or the phone's).
 */
@Composable
fun ReadabilityCard() {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val contrast by graph.v150.contrast.collectAsState()
    val motion by graph.v150.motion.collectAsState()
    val font by graph.v150.font.collectAsState()
    SectionCard(stringResource(R.string.rd_title), icon = R.drawable.ms_contrast) {
        Text(stringResource(R.string.rd_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        val contrastOpts = buildList {
            if (Build.VERSION.SDK_INT >= 34) add("system" to R.string.rd_contrast_system)
            add("standard" to R.string.rd_contrast_standard); add("medium" to R.string.rd_contrast_medium); add("high" to R.string.rd_contrast_high)
        }
        // before Android 14 there is no phone setting to follow: "system" means Standard
        val shownContrast = if (contrast == "system" && Build.VERSION.SDK_INT < 34) "standard" else contrast
        OptionRow(R.drawable.ms_contrast, stringResource(R.string.rd_contrast), shownContrast, contrastOpts) { graph.v150.setContrast(it) }
        if (contrast == "system" && Build.VERSION.SDK_INT >= 34) {
            Text(stringResource(R.string.rd_contrast_system_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        OptionRow(R.drawable.ms_motion_photos_on, stringResource(R.string.rd_motion), motion,
            listOf("expressive" to R.string.rd_motion_expressive, "standard" to R.string.rd_motion_standard)) { graph.v150.setMotion(it) }
        OptionRow(R.drawable.ms_text_fields, stringResource(R.string.rd_font), font,
            listOf("vazirmatn" to R.string.rd_font_vazirmatn, "system" to R.string.rd_font_system)) { graph.v150.setFont(it) }
    }
}

/** v2.3.0 Settings → Appearance: the soft drifting bubbles behind every screen (on/off, and how visible). */
@Composable
fun BubblesCard() {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val on by graph.v150.bubbles.collectAsState()
    val level by graph.v150.bubbleLevel.collectAsState()
    SectionCard(stringResource(R.string.bub_title), icon = R.drawable.ms_bubble_chart) {
        com.milad.micloner.ui.components.SwitchRow(
            title = stringResource(R.string.bub_switch),
            subtitle = stringResource(R.string.bub_desc),
            checked = on,
            onChange = { graph.v150.setBubbles(it) },
        )
        if (on) {
            OptionRow(R.drawable.ms_contrast, stringResource(R.string.bub_level), level,
                listOf("low" to R.string.bub_level_low, "normal" to R.string.bub_level_normal)) { graph.v150.setBubbleLevel(it) }
        }
        if (on && LocalMiAppearance.current.motion == "standard") {
            Text(stringResource(R.string.bub_calm_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun OptionRow(icon: Int, title: String, value: String, options: List<Pair<String, Int>>, onPick: (String) -> Unit) {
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
                SegmentedButton(selected = value == k, onClick = { onPick(k) }, shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {}) {
                    Text(stringResource(res), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** v2.1.0: one tap back to Mi Cloner's own look (theme, layout, contrast, motion, font, text size). "My themes" stay. */
@Composable
fun ResetAppearanceRow() {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        OutlinedButton(onClick = { ask = true }, shape = CircleShape) {
            Icon(painterResource(R.drawable.ms_undo), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ap_reset))
        }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        icon = { Icon(painterResource(R.drawable.ms_undo), null) },
        title = { Text(stringResource(R.string.ap_reset_title)) },
        text = { Text(stringResource(R.string.ap_reset_body)) },
        confirmButton = {
            Button(onClick = {
                ask = false
                val v = graph.v150
                v.setTheme("ayineh"); v.setTextScale(1f); v.setAppsLayout("grid"); v.setDensity("comfortable"); v.setCorners("round"); v.setCards("tonal")
                v.setContrast("system"); v.setMotion("expressive"); v.setFont("vazirmatn"); v.setBubbles(true); v.setBubbleLevel("normal")
                scope.launch { graph.settings.setTheme(ThemeMode.SYSTEM); graph.settings.setAmoled(false); graph.settings.setDynamic(false) }
            }) { Text(stringResource(R.string.ap_reset_ok)) }
        },
        dismissButton = { TextButton({ ask = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
