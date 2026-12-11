package com.milad.micloner.ui.editor

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import com.milad.micloner.core.IconRenderer
import com.milad.micloner.core.IconShape

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.milad.micloner.R
import kotlin.math.max
import kotlin.math.min

/** v1.4.0: Compose shape for an icon shape (ORIGINAL = launcher-like rounded square). */
fun iconComposeShape(shape: IconShape): Shape = GenericShape { size, _ ->
    val p = IconRenderer.maskPath(shape, size.minDimension)
    if (p == null) addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.width * 0.22f)))
    else addPath(p.asComposePath())
}

/**
 * Crop + frame: pinch to zoom, drag to move, and (v1.4.0) pick the icon shape at the bottom with a live preview of the
 * crop inside that shape. Returns a square crop (512 px) and the chosen shape.
 */
@Composable
fun CropDialog(bitmap: Bitmap, initialShape: IconShape, onDismiss: () -> Unit, onCropped: (Bitmap, IconShape) -> Unit) {
    val frameDp = 260.dp
    val framePx = with(LocalDensity.current) { frameDp.toPx() }
    val baseScale = framePx / min(bitmap.width, bitmap.height)
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var shape by remember { mutableStateOf(if (initialShape == IconShape.ORIGINAL) IconShape.ROUNDED_SQUARE else initialShape) }
    val composeShape = remember(shape) { iconComposeShape(shape) }
    val pop by animateFloatAsState(1f, spring(dampingRatio = 0.55f, stiffness = 500f), label = "pop")

    fun clamp(o: Offset, z: Float): Offset {
        val s = baseScale * z
        val maxX = max(0f, (bitmap.width * s - framePx) / 2)
        val maxY = max(0f, (bitmap.height * s - framePx) / 2)
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF20B0E1A)).systemBarsPadding().padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.crop_title), style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.crop_hint_v14), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f))
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier.size(frameDp)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val z = (zoom * gestureZoom).coerceIn(1f, 6f)
                            zoom = z
                            offset = clamp(offset + pan, z)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                // dimmed full image (what falls outside the shape)
                Box(Modifier.matchParentSize().clip(RoundedCornerShape(12.dp)).graphicsLayer { alpha = 0.28f }, contentAlignment = Alignment.Center) {
                    Image(bitmap.asImageBitmap(), null, contentScale = ContentScale.FillBounds,
                        modifier = Modifier.requiredSize(with(density) { (bitmap.width * baseScale).toDp() }, with(density) { (bitmap.height * baseScale).toDp() })
                            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y })
                }
                // live preview: the crop inside the chosen shape
                Box(Modifier.matchParentSize().graphicsLayer { scaleX = pop; scaleY = pop }.clip(composeShape), contentAlignment = Alignment.Center) {
                    Image(bitmap.asImageBitmap(), null, contentScale = ContentScale.FillBounds,
                        modifier = Modifier.requiredSize(with(density) { (bitmap.width * baseScale).toDp() }, with(density) { (bitmap.height * baseScale).toDp() })
                            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y })
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width; val h = size.height
                        val col = Color.White.copy(alpha = 0.3f)
                        for (i in 1..2) {
                            drawLine(col, Offset(w * i / 3, 0f), Offset(w * i / 3, h), 1.5f)
                            drawLine(col, Offset(0f, h * i / 3), Offset(w, h * i / 3), 1.5f)
                        }
                    }
                }
                Box(Modifier.matchParentSize().border(2.dp, Color.White, composeShape))
            }
            Spacer(Modifier.height(22.dp))
            // shape picker (all shapes the editor supports)
            val shapes = IconShape.entries.filter { it != IconShape.ORIGINAL }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                items(shapes) { s ->
                    val sel = s == shape
                    val sz by animateDpAsState(if (sel) 50.dp else 42.dp, spring(dampingRatio = 0.5f, stiffness = 800f), label = "sz")
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { shape = s }.padding(4.dp)) {
                        Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(sz).clip(iconComposeShape(s))
                                .background(if (sel) Color(0xFF8FA8FF) else Color.White.copy(alpha = 0.22f)))
                        }
                        Text(stringResource(shapeName(s)), style = MaterialTheme.typography.labelSmall,
                            color = if (sel) Color.White else Color.White.copy(alpha = 0.65f))
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = Color.White) }
                Spacer(Modifier.size(16.dp))
                Button(onClick = {
                    val s = baseScale * zoom
                    val side = (framePx / s).toInt().coerceAtMost(min(bitmap.width, bitmap.height)).coerceAtLeast(1)
                    val cx = bitmap.width / 2f - offset.x / s
                    val cy = bitmap.height / 2f - offset.y / s
                    val left = (cx - side / 2f).toInt().coerceIn(0, bitmap.width - side)
                    val top = (cy - side / 2f).toInt().coerceIn(0, bitmap.height - side)
                    val crop = Bitmap.createBitmap(bitmap, left, top, side, side)
                    onCropped(Bitmap.createScaledBitmap(crop, 512, 512, true), shape)
                }, shape = CircleShape) { Text(stringResource(R.string.done)) }
            }
        }
    }
}

fun shapeName(s: IconShape): Int = when (s) {
    IconShape.ORIGINAL -> R.string.shape_original
    IconShape.SQUIRCLE -> R.string.shape_squircle
    IconShape.CIRCLE -> R.string.shape_circle
    IconShape.COOKIE -> R.string.shape_cookie
    IconShape.SUNNY -> R.string.shape_sunny
    IconShape.CLOVER -> R.string.shape_clover
    IconShape.GEM -> R.string.shape_gem
    IconShape.ARCH -> R.string.shape_arch
    IconShape.SQUARE -> R.string.shape_square
    IconShape.ROUNDED_SQUARE -> R.string.shape_rounded_square
    IconShape.TEARDROP -> R.string.shape_teardrop
    IconShape.CYLINDER -> R.string.shape_cylinder
    IconShape.PEBBLE -> R.string.shape_pebble
    IconShape.HEART -> R.string.shape_heart
}
