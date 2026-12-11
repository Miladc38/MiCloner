package com.milad.micloner.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import kotlinx.coroutines.delay
import java.text.Normalizer

/** v1.5.0 #71: which section the search wants on screen (key + a counter so the same key can be asked twice). */
class EditorJump {
    var target by mutableStateOf<String?>(null)
    var tick by mutableIntStateOf(0)
    fun go(key: String) { target = key; tick++ }
    /** Sections on screen right now (some only show for certain apps or setups). */
    val present = androidx.compose.runtime.mutableStateMapOf<String, Int>()
}

val LocalEditorJump = compositionLocalOf<EditorJump?> { null }

/**
 * Hook for a section: opens it (via [onOpen]) when the search picks it, scrolls it into view and pulses a ring.
 * Returns the modifier to put on the section's outer surface.
 */
@Composable
fun rememberSectionAnchor(key: String, onOpen: () -> Unit): Modifier {
    val jump = LocalEditorJump.current ?: return Modifier
    val bring = remember { BringIntoViewRequester() }
    val pulse = remember { Animatable(0f) }
    val c = MaterialTheme.colorScheme
    androidx.compose.runtime.DisposableEffect(key) {
        jump.present[key] = (jump.present[key] ?: 0) + 1
        onDispose { val n = (jump.present[key] ?: 1) - 1; if (n <= 0) jump.present.remove(key) else jump.present[key] = n }
    }
    LaunchedEffect(jump.tick) {
        if (jump.target == key && jump.tick > 0) {
            onOpen()
            delay(320)
            bring.bringIntoView()
            pulse.snapTo(1f)
            pulse.animateTo(0f, tween(1400))
        }
    }
    return Modifier.bringIntoViewRequester(bring)
        .border((3 * pulse.value).dp, c.primary.copy(alpha = pulse.value), MaterialTheme.shapes.large)
}

/** For the non-collapsible cards (name, icon). */
@Composable
fun EditorAnchor(key: String, content: @Composable () -> Unit) {
    Box(rememberSectionAnchor(key) {}) { content() }
}

private fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "")
    .replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", " ").replace("‌", " ")

private data class Hit(val key: String, val section: String, val row: String, val score: Int)

@Composable
fun EditorSearchBar(jump: EditorJump) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var q by remember { mutableStateOf("") }
    val entries = remember(ctx.resources.configuration) {
        EDITOR_INDEX.map { (k, t, rows) -> Triple(k, ctx.getString(t), rows.map { runCatching { ctx.getString(it) }.getOrDefault("") }.filter { it.length in 2..140 && !it.contains("%") }) }
    }
    val jumpPresent = LocalEditorJump.current?.present?.keys?.toSet() ?: emptySet()
    val hits = remember(q, entries, jumpPresent) {
        val n = norm(q.trim())
        val shown = jumpPresent
        if (n.length < 2) emptyList() else entries.filter { shown.isEmpty() || it.first in shown }.flatMap { (k, title, rows) ->
            val ts = if (norm(title).contains(n)) listOf(Hit(k, title, title, if (norm(title).startsWith(n)) 3 else 2)) else emptyList()
            ts + rows.mapNotNull { r -> val nr = norm(r); if (nr.contains(n)) Hit(k, title, r, if (nr.startsWith(n)) 1 else 0) else null }
        }.distinctBy { it.key + it.row }.sortedByDescending { it.score }.take(8)
    }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(c.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ms_search), null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (q.isEmpty()) Text(stringResource(R.string.es_hint), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                BasicTextField(q, { q = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                    cursorBrush = SolidColor(c.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), modifier = Modifier.fillMaxWidth())
            }
            if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(painterResource(R.drawable.ms_close), stringResource(R.string.home_close)) }
        }
        AnimatedVisibility(q.trim().length >= 2, enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 500f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(bottom = 8.dp)) {
                if (hits.isEmpty()) Text(stringResource(R.string.es_none), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                hits.forEach { h ->
                    Row(Modifier.fillMaxWidth().clickable { focus.clearFocus(); q = ""; jump.go(h.key) }.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(c.primary))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(highlight(h.row, q.trim(), c.primary), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (h.row != h.section) Text(h.section, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        }
                        Icon(painterResource(R.drawable.ms_arrow_forward), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

private fun highlight(text: String, q: String, color: androidx.compose.ui.graphics.Color) = buildAnnotatedString {
    val i = norm(text).indexOf(norm(q))
    if (i < 0 || i + q.length > text.length) { append(text); return@buildAnnotatedString }
    append(text.substring(0, i))
    withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(text.substring(i, i + q.length)) }
    append(text.substring(i + q.length))
}
