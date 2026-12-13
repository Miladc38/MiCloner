package com.milad.micloner.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.milad.micloner.ui.theme.LocalMiAppearance
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** What the build is doing, for the backdrop's pace and mood. */
enum class BackdropMood { IDLE, WORKING, DONE, FAILED }

/**
 * v2.2.0 soft drifting light behind the clone-building screens.
 *
 * Inspired by the calm animated backgrounds of Morphe Manager's patcher screen (github.com/MorpheApp/morphe-manager,
 * GPL-3.0); this is an original implementation, no code was taken from it.
 *
 * Six large, very soft blobs in the theme's own colours wander on slow Lissajous paths. Cheap by design:
 *  - one 96 px radial sprite is drawn once and then only stretched and tinted (a texture blit per blob, no blur,
 *    no shaders, no per-frame allocation);
 *  - the clock lives in a float state read only in the draw phase, so frames redraw without recomposing;
 *  - it ticks at ~30 fps and only while the screen is resumed (stops when the app is in the background);
 *  - Android's "Remove animations" (animator scale 0) draws one still frame; the calm motion setting drifts slower.
 * The pace follows the build ([BackdropMood.WORKING] is livelier), a finished clone gets one gentle bloom, a failed one
 * settles and dims.
 */
@Composable
fun BuildBackdrop(mood: BackdropMood, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val extras = LocalMiExtras.current
    val calm = LocalMiAppearance.current.motion == "standard"
    val still = remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
    val sprite = remember { softSprite() }
    val palette = listOf(c.primary, c.tertiary, extras.saffron, c.inversePrimary, extras.glow2?.copy(alpha = 1f) ?: c.primaryContainer, c.tertiaryContainer)
    val dark = extras.isDark
    // seconds of "drift time"; advanced by the frame loop at a mood-dependent pace
    val clock = remember { mutableFloatStateOf(7.3f) }
    val bloom = remember { Animatable(0f) }
    val dim = remember { Animatable(0f) }
    val moodNow by rememberUpdatedState(mood)

    LaunchedEffect(mood) {
        when (mood) {
            BackdropMood.DONE -> if (!still) {
                bloom.snapTo(0f)
                bloom.animateTo(1f, tween(1400, easing = FastOutSlowInEasing))
            }
            BackdropMood.FAILED -> dim.animateTo(1f, tween(900))
            else -> { dim.animateTo(0f, tween(600)); bloom.snapTo(0f) }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(still, calm, lifecycle) {
        if (still) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            var pace = 1f
            while (true) {
                withFrameNanos { now ->
                    if (last == 0L) last = now
                    val dt = (now - last) / 1_000_000_000f
                    // ~30 fps is plenty for motion this slow; skip the in-between vsyncs (120 Hz phones)
                    if (dt >= 1f / 31f) {
                        val target = when (moodNow) {
                            BackdropMood.WORKING -> 1.6f
                            BackdropMood.DONE -> 0.9f
                            BackdropMood.FAILED -> 0.35f
                            BackdropMood.IDLE -> 1f
                        } * (if (calm) 0.55f else 1f)
                        pace += (target - pace) * min(1f, dt * 1.5f)
                        clock.floatValue += min(dt, 0.1f) * pace
                        last = now
                    }
                }
            }
        }
    }

    androidx.compose.foundation.layout.Box(
        modifier.fillMaxSize().drawBehind {
            val t = clock.floatValue
            val b = bloom.value
            val d = dim.value
            val baseAlpha = (if (dark) 0.28f else 0.30f) * (1f - 0.45f * d)
            for ((i, blob) in BLOBS.withIndex()) {
                val color = palette[blob.color % palette.size]
                // Lissajous drift: two incommensurate periods per blob, so the pattern never visibly repeats
                val x = blob.x + blob.ax * sin(2f * PI.toFloat() * t / blob.px + blob.phase)
                val y = blob.y + blob.ay * cos(2f * PI.toFloat() * t / blob.py + blob.phase * 0.7f)
                // the bloom ripples outward blob by blob
                val local = ((b - i * 0.07f) / 0.65f).coerceIn(0f, 1f)
                val swell = 1f + 0.35f * sin(PI.toFloat() * local)
                val breathe = 1f + 0.06f * sin(2f * PI.toFloat() * t / (blob.px * 0.8f))
                val r = blob.r * size.minDimension * swell * breathe
                val a = (baseAlpha * blob.alpha * (1f + 0.6f * sin(PI.toFloat() * local))).coerceIn(0f, 1f)
                drawBlob(sprite, Offset(x * size.width, y * size.height), r, color, a)
            }
        },
    )
}

private fun DrawScope.drawBlob(sprite: ImageBitmap, center: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.003f || radius <= 1f) return
    val d = (radius * 2).toInt()
    drawImage(
        image = sprite,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(sprite.width, sprite.height),
        dstOffset = IntOffset((center.x - radius).toInt(), (center.y - radius).toInt()),
        dstSize = IntSize(d, d),
        alpha = alpha,
        colorFilter = ColorFilter.tint(color),
    )
}

/** White disc whose alpha falls off smoothly (gaussian-like) to 0 at the edge; tinted per blob. */
private fun softSprite(): ImageBitmap {
    val n = 96
    val bmp = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
    val px = IntArray(n * n)
    val c = (n - 1) / 2f
    for (yy in 0 until n) for (xx in 0 until n) {
        val dx = (xx - c) / c; val dy = (yy - c) / c
        val r2 = dx * dx + dy * dy
        val a = if (r2 >= 1f) 0f else {
            val g = kotlin.math.exp(-2.4f * r2)          // soft core
            val edge = (1f - r2) * (1f - r2)              // reaches exactly 0 at the rim, no hard circle
            g * edge
        }
        px[yy * n + xx] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or 0x00FFFFFF
    }
    bmp.setPixels(px, 0, n, 0, 0, n, n)
    return bmp.asImageBitmap()
}

private class Blob(
    val x: Float, val y: Float, val ax: Float, val ay: Float,
    val px: Float, val py: Float, val phase: Float,
    /** radius as a fraction of the shorter screen side */
    val r: Float, val color: Int, val alpha: Float,
)

private val BLOBS = listOf(
    Blob(0.18f, 0.16f, 0.10f, 0.05f, 23f, 31f, 0.0f, 0.90f, 0, 1.00f),
    Blob(0.86f, 0.22f, 0.07f, 0.08f, 29f, 19f, 1.7f, 0.72f, 1, 0.90f),
    Blob(0.62f, 0.50f, 0.12f, 0.06f, 37f, 27f, 3.1f, 0.61f, 2, 0.70f),
    Blob(0.12f, 0.66f, 0.08f, 0.09f, 31f, 41f, 4.4f, 0.80f, 3, 0.80f),
    Blob(0.84f, 0.82f, 0.09f, 0.05f, 43f, 23f, 2.2f, 0.84f, 4, 0.85f),
    Blob(0.42f, 0.95f, 0.14f, 0.04f, 27f, 35f, 5.3f, 0.70f, 1, 0.65f),
)
