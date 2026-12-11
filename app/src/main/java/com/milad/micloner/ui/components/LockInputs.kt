package com.milad.micloner.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.stub.PatternCodec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * v1.6.0 PIN pad of any length between [min] and [max] digits: digits fill a row of springy dots, ✓ submits.
 * [onSubmit] returns true when accepted; false shakes and clears.
 */
@Composable
fun VariablePinPad(
    title: String,
    subtitle: String? = null,
    min: Int = 4,
    max: Int = 16,
    error: String? = null,
    resetKey: Any? = null,
    onSubmit: (String) -> Boolean,
) {
    val c = MaterialTheme.colorScheme
    var pin by remember(resetKey) { mutableStateOf("") }
    var wrong by remember { mutableIntStateOf(0) }
    var tooShort by remember(resetKey) { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(wrong) {
        if (wrong > 0) { shake.snapTo(1f); shake.animateTo(0f, spring(dampingRatio = 0.2f, stiffness = 900f)) }
    }
    fun submit() {
        if (pin.length < min) { tooShort = true; wrong++; haptics.performHapticFeedback(HapticFeedbackType.LongPress); return }
        val ok = onSubmit(pin)
        if (!ok) { wrong++; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
        pin = ""
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.onSurface, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(22.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val n = maxOf(min, pin.length)
            val dot by animateDpAsState(if (n > 10) 10.dp else if (n > 6) 12.dp else 14.dp, spring(stiffness = 600f), label = "ds")
            Row(
                Modifier.height(18.dp).graphicsLayer { translationX = shake.value * 18.dp.toPx() },
                horizontalArrangement = Arrangement.spacedBy(if (n > 10) 6.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(n) { i ->
                    val filled = i < pin.length
                    val scale by animateFloatAsState(if (filled) 1.15f else 1f, spring(dampingRatio = 0.4f, stiffness = 800f), label = "d")
                    val col by animateColorAsState(if (filled) c.primary else c.outlineVariant, spring(stiffness = 1200f), label = "c")
                    Box(Modifier.size(dot).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(col))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            error ?: if (tooShort) stringResource(R.string.lk_pin_short, min) else stringResource(R.string.lk_pin_range, min, max),
            style = MaterialTheme.typography.bodySmall, color = if (error != null || tooShort) c.error else c.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("<", "0", "ok")).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        row.forEach { k ->
                            when (k) {
                                "<" -> LockKey(onClick = { pin = pin.dropLast(1); tooShort = false }) {
                                    Icon(painterResource(R.drawable.ms_backspace), null, tint = c.onSurfaceVariant)
                                }
                                "ok" -> {
                                    val ready = pin.length >= min
                                    LockKey(onClick = { submit() }, accent = ready) {
                                        Icon(painterResource(R.drawable.ms_check), null, tint = if (ready) c.onPrimary else c.onSurfaceVariant)
                                    }
                                }
                                else -> LockKey(onClick = { if (pin.length < max) { pin += k; tooShort = false } }) {
                                    Text(String.format(java.util.Locale.getDefault(), "%d", k.toInt()), style = MaterialTheme.typography.headlineSmall, color = c.onSurface)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LockKey(onClick: () -> Unit, accent: Boolean = false, content: @Composable () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "k")
    val bg by animateColorAsState(if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, spring(stiffness = 500f), label = "kb")
    Box(
        Modifier.size(72.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(bg)
            .clickable(src, androidx.compose.material3.ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Two-step "choose a PIN / code" (enter, then confirm) with any length in [min]..[max]. */
@Composable
fun SetVariablePinFlow(title: String, confirmTitle: String, mismatch: String, min: Int = 4, max: Int = 16, subtitle: String? = null, onDone: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val f = first
    VariablePinPad(
        title = if (f == null) title else confirmTitle,
        subtitle = if (f == null) subtitle else null,
        min = min, max = max, error = err, resetKey = f,
        onSubmit = { p ->
            if (f == null) { first = p; err = null; true }
            else if (p == f) { onDone(p); true }
            else { first = null; err = mismatch; false }
        },
    )
}

/**
 * v1.6.0 9-dot pattern pad (Compose). Same grid logic as the clone's lock screen ([PatternCodec], gap rule from
 * AOSP LockPatternView, Apache-2.0): circular hit areas, the middle dot is added when a line passes straight over
 * it, a rubber-band line follows the finger. Always laid out left-to-right so the cell order is the same in RTL.
 * [onDone] gets the encoded pattern ("0347…"); returning false shows it in the error colour.
 */
@Composable
fun PatternPad(modifier: Modifier = Modifier, resetKey: Any? = null, onDone: (String) -> Boolean) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cells = remember(resetKey) { mutableStateListOf<Int>() }
    val pops = remember { List(9) { Animatable(1f) } }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var wrong by remember(resetKey) { mutableStateOf(false) }
    var locked by remember(resetKey) { mutableStateOf(false) }
    val on = if (wrong) c.error else c.primary
    val idle = c.onSurfaceVariant.copy(alpha = 0.45f)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(
            modifier.size(280.dp).pointerInput(resetKey) {
                fun center(i: Int): Offset { val s = size.width / 3f; return Offset(s * (i % 3 + 0.5f), s * (i / 3 + 0.5f)) }
                fun hit(p: Offset): Int { val r = size.width / 3f * 0.36f; for (i in 0 until 9) if ((p - center(i)).getDistanceSquared() < r * r) return i; return -1 }
                fun addAt(p: Offset) {
                    val h = hit(p); if (h < 0) return
                    val added = PatternCodec.add(cells, h)
                    if (added.isEmpty()) return
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    for (a in added) scope.launch { pops[a].snapTo(0.6f); pops[a].animateTo(1.35f, spring(dampingRatio = 0.35f, stiffness = 700f)) }
                }
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        val first = down.changes.firstOrNull() ?: continue
                        if (!first.pressed || locked) continue
                        cells.clear(); wrong = false; for (p in pops) scope.launch { p.snapTo(1f) }
                        addAt(first.position); finger = first.position
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: break
                            // historical points first (no cell skipped on a fast swipe), like AOSP handleActionMove
                            ch.historical.forEach { addAt(it.position) }
                            addAt(ch.position)
                            finger = ch.position
                            if (ch.positionChange() != Offset.Zero) ch.consume()
                            if (!ch.pressed) break
                        }
                        finger = null
                        if (cells.isNotEmpty()) {
                            val enc = PatternCodec.encode(cells.toList())
                            if (!onDone(enc)) {
                                wrong = true; locked = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch { delay(850); cells.clear(); wrong = false; locked = false }
                            }
                        }
                    }
                }
            },
        ) {
            val s = size.width / 3f
            fun center(i: Int) = Offset(s * (i % 3 + 0.5f), s * (i / 3 + 0.5f))
            val stroke = 5.dp.toPx()
            for (k in 1 until cells.size) drawLine(on.copy(alpha = 0.6f), center(cells[k - 1]), center(cells[k]), stroke, StrokeCap.Round)
            val f = finger
            if (f != null && cells.isNotEmpty()) drawLine(on.copy(alpha = 0.35f), center(cells.last()), f, stroke, StrokeCap.Round)
            val r = 7.dp.toPx()
            for (i in 0 until 9) {
                val sel = i in cells
                if (sel) drawCircle(on.copy(alpha = 0.16f), r * 2.6f * pops[i].value / 1.35f, center(i))
                drawCircle(if (sel) on else idle, r * (if (sel) pops[i].value else 1f), center(i))
            }
        }
    }
}

/** Two-step "draw a pattern" (draw, then draw again). [onDone] gets the encoded pattern. */
@Composable
fun SetPatternFlow(onDone: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    var first by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<Int?>(null) }
    var round by remember { mutableIntStateOf(0) }
    val f = first
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedContent(f == null, transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.92f)) togetherWith fadeOut() }, label = "pt") { isFirst ->
            Text(stringResource(if (isFirst) R.string.lk_pattern_title else R.string.lk_pattern_confirm),
                style = MaterialTheme.typography.headlineSmall, color = c.onSurface, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(msg ?: R.string.lk_pattern_hint), style = MaterialTheme.typography.bodySmall,
            color = if (msg != null && msg != R.string.lk_pattern_hint) c.error else c.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        PatternPad(resetKey = round) { enc ->
            when {
                enc.length < PatternCodec.MIN_CELLS -> { msg = R.string.lk_pattern_short; false }
                f == null -> { first = enc; msg = null; round++; true }
                enc == f -> { onDone(enc); true }
                else -> { first = null; msg = R.string.lk_pattern_mismatch; false }
            }
        }
    }
}
