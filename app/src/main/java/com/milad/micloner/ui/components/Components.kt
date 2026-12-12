package com.milad.micloner.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.R
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/**
 * Real app icon, rendered once at its display size and cached (memory LRU + WebP on disk).
 * A recycled cell gets the bitmap synchronously from memory, so scrolling back never flashes a placeholder.
 */
@Composable
fun AppIcon(packageName: String, size: Dp, modifier: Modifier = Modifier) {
    val graph = LocalGraph.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState(graph.apps.cachedIcon(packageName, px)?.asImageBitmap(), packageName, px) {
        if (value == null) value = graph.apps.iconBitmap(packageName, px)?.asImageBitmap()
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b == null) IconPlaceholder(size)
        else Image(b, contentDescription = null, modifier = Modifier.size(size), filterQuality = FilterQuality.Medium)
    }
}

@Composable
fun BitmapIcon(bitmap: Bitmap?, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (bitmap == null) IconPlaceholder(size)
        else Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size))
    }
}

/** Soft breathing tile while icons load (shimmer stand-in, no extra dependency). */
@Composable
fun IconPlaceholder(size: Dp) {
    val t = rememberInfiniteTransition(label = "ph")
    val a by t.animateFloat(0.35f, 0.7f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Box(
        Modifier.size(size * 0.86f).graphicsLayer { alpha = a }
            .clip(RoundedCornerShape(size * 0.3f))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    )
}

/** Two overlapping dots: "this app has a twin". */
@Composable
fun TwinBadge(modifier: Modifier = Modifier, count: Int = 1) {
    val c = MaterialTheme.colorScheme
    Box(modifier) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(c.tertiary.copy(alpha = 0.55f)).border(1.5.dp, c.surface, CircleShape))
        Box(Modifier.offset(x = 6.dp).size(12.dp).clip(CircleShape).background(c.tertiary).border(1.5.dp, c.surface, CircleShape))
    }
}

/** Tonal group card in the Read You / Seal settings style. */
@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // v2.0.0: follows the layout style — tonal (filled), outlined (Morphe-style hairline) or elevated; spacing scales
    val l = com.milad.micloner.ui.theme.LocalMiLayout.current
    val c = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = when { l.outlined -> c.surfaceContainerLowest.copy(alpha = 0.6f).compositeOver(c.surface); l.elevated -> c.surfaceContainerLow; else -> c.surfaceContainerLow },
        border = if (l.outlined) androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.7f)) else null,
        shadowElevation = if (l.elevated) 3.dp else 0.dp,
    ) {
        Column(Modifier.padding(horizontal = l.sp(20.dp), vertical = l.sp(18.dp))) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) {
                        // v2.1.0: the section icon sits in a soft tinted tile (Pixel-settings style) instead of floating bare
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(l.r(12.dp))).background(c.primaryContainer.copy(alpha = 0.75f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(painterResource(icon), null, tint = c.onPrimaryContainer, modifier = Modifier.size(19.dp)) }
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f)
                        .semantics { heading() })
                    trailing?.invoke()
                }
                Spacer(Modifier.height(l.sp(12.dp)))
            }
            content()
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    icon: Int? = null,
    enabled: Boolean = true,
) {
    // v2.1.0: a light tick on every switch flip, and the row reads as one switch to TalkBack
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val flip: (Boolean) -> Unit = { v ->
        haptics.performHapticFeedback(if (v) androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn else androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff)
        onChange(v)
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .toggleable(value = checked, enabled = enabled, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = flip)
            .padding(vertical = com.milad.micloner.ui.theme.LocalMiLayout.current.sp(10.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(com.milad.micloner.ui.theme.LocalMiLayout.current.r(14.dp))).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled,
            thumbContent = if (checked) { { Icon(painterResource(R.drawable.ms_check), null, Modifier.size(SwitchDefaults.IconSize)) } } else null)
    }
}

/** Package names and versions are always LTR, even inside RTL text. */
@Composable
fun LtrText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun StatusPill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(CircleShape).background(container).padding(horizontal = 10.dp, vertical = 3.dp),
    ) { Text(text, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1, softWrap = false) }
}

@Composable
fun SpacerH(h: Dp) = Spacer(Modifier.height(h))

@Composable
fun SpacerW(w: Dp) = Spacer(Modifier.width(w))

@Composable
fun RowCentered(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { content() }

/**
 * v1.7.1 #8: bottom space a scrolling list on a main tab needs so its last item clears the floating navigation bar:
 * the system navigation bar (gesture or 3-button) + the floating bar's height + its gap + some air.
 */
@Composable
fun navClearance(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 72.dp + 14.dp + 28.dp

/**
 * v2.0.0 #5: icon of the app a clone is built from. An installed app draws as [AppIcon]; an app picked as a FILE
 * (.apk / .apks / .apkm / .xapk, not installed) is read from its APKs — base and splits together — so bundles show their
 * real icon on the building screens instead of an empty tile.
 */
@Composable
fun SourceIcon(packageName: String, fromFile: Boolean, apks: List<java.io.File>, size: Dp, modifier: Modifier = Modifier) {
    if (!fromFile) { AppIcon(packageName, size, modifier); return }
    val context = androidx.compose.ui.platform.LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, apks, px) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                com.milad.micloner.core.ArchiveIcons.load(context, apks).icon
                    ?.let { com.milad.micloner.core.IconRenderer.drawableToBitmap(it, px) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    val b = bitmap
    if (b != null) Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Image(b, contentDescription = null, modifier = Modifier.size(size), filterQuality = FilterQuality.Medium)
    } else AppIcon(packageName, size, modifier)
}

/**
 * v2.0.0: one friendly empty state for lists and grids — an icon in a soft tinted circle over a short line of text,
 * instead of bare grey text.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmptyHint(icon: Int, text: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    // v2.1.0: an expressive cookie shape that turns slowly behind the icon, a springy entrance and an optional action
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 300f)) }
    val spin = rememberInfiniteTransition(label = "empty")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(30_000, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart), label = "a")
    val shape = androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()
    Column(
        modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = 32.dp)
            .graphicsLayer { alpha = enter.value.coerceIn(0f, 1f); val k = 0.85f + 0.15f * enter.value; scaleX = k; scaleY = k },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(96.dp).graphicsLayer { rotationZ = angle }.clip(shape).background(c.secondaryContainer.copy(alpha = 0.8f)))
            Icon(painterResource(icon), null, tint = c.onSecondaryContainer, modifier = Modifier.size(42.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            androidx.compose.material3.FilledTonalButton(onClick = onAction, shape = CircleShape) { Text(actionLabel) }
        }
    }
}
