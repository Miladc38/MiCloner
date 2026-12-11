package com.milad.micloner.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import com.milad.micloner.R

/**
 * Numeric PIN pad with animated dots and a spring "shake" on a wrong entry.
 * [onSubmit] returns true when the PIN is accepted; false shakes and clears.
 */
@Composable
fun PinPad(
    title: String,
    subtitle: String? = null,
    length: Int = 4,
    error: String? = null,
    resetKey: Any? = null,
    onSubmit: (String) -> Boolean,
) {
    val c = MaterialTheme.colorScheme
    var pin by remember(resetKey) { mutableStateOf("") }
    var wrong by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(wrong) {
        if (wrong > 0) {
            shake.snapTo(1f)
            shake.animateTo(0f, spring(dampingRatio = 0.2f, stiffness = 900f))
        }
    }
    fun press(d: String) {
        if (pin.length >= length) return
        pin += d
        if (pin.length == length) {
            val ok = onSubmit(pin)
            if (!ok) { wrong++; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
            pin = ""
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.onSurface, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        // Digits are entered left-to-right in every locale.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.graphicsLayer { translationX = shake.value * 18.dp.toPx() },
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                repeat(length) { i ->
                    val filled = i < pin.length
                    val scale by animateFloatAsState(if (filled) 1.15f else 1f, spring(dampingRatio = 0.4f, stiffness = 800f), label = "d")
                    val col by animateColorAsState(if (filled) c.primary else c.outlineVariant, spring(stiffness = 1200f), label = "c")
                    Box(Modifier.size(14.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(col))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(error ?: " ", style = MaterialTheme.typography.bodySmall, color = c.error)
        Spacer(Modifier.height(14.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "<")).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        row.forEach { k ->
                            when (k) {
                                "" -> Spacer(Modifier.size(72.dp))
                                "<" -> PadKey(onClick = { pin = pin.dropLast(1) }) {
                                    Icon(painterResource(R.drawable.ms_backspace), null, tint = c.onSurfaceVariant)
                                }
                                else -> PadKey(onClick = { press(k) }) {
                                    Text(
                                        String.format(java.util.Locale.getDefault(), "%d", k.toInt()),
                                        style = MaterialTheme.typography.headlineSmall, color = c.onSurface,
                                    )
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
private fun PadKey(onClick: () -> Unit, content: @Composable () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "k")
    Box(
        Modifier.size(72.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(src, androidx.compose.material3.ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Two-step "choose a PIN" flow (enter, then confirm). */
@Composable
fun SetPinFlow(title: String, confirmTitle: String, mismatch: String, length: Int = 4, onDone: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val f = first
    PinPad(
        title = if (f == null) title else confirmTitle,
        error = err,
        length = length,
        resetKey = f,
        onSubmit = { p ->
            if (f == null) { first = p; err = null; true }
            else if (p == f) { onDone(p); true }
            else { first = null; err = mismatch; false }
        },
    )
}
