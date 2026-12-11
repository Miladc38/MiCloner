package com.milad.micloner.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * v1.7.6 #4: the round top-bar button (Telegram's profile header style): a filled 48 dp circle with a soft
 * translucent tonal fill and a hairline rim, so it reads on the app's gradient headers in light and dark. Used for
 * every icon-only top-bar control (back, ⋮, close, tune …). Icons follow the layout direction on their own
 * (`autoMirrored` vectors), so back points the right way in Persian.
 */
@Composable
fun CircleIconButton(
    icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 48.dp,
    accent: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    val dark = c.background.luminance() < 0.5f
    val fill = when {
        accent -> c.primaryContainer.copy(alpha = if (dark) 0.70f else 0.85f)
        dark -> Color.White.copy(alpha = 0.10f)
        else -> c.surfaceContainerHighest.copy(alpha = 0.78f)
    }
    val rim = if (dark) Color.White.copy(alpha = 0.08f) else c.outlineVariant.copy(alpha = 0.45f)
    val tint = when {
        !enabled -> c.onSurface.copy(alpha = 0.38f)
        accent -> c.onPrimaryContainer
        else -> c.onSurface
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "cib")
    Box(
        modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(fill)
            .border(1.dp, rim, CircleShape)
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(22.dp))
    }
}
