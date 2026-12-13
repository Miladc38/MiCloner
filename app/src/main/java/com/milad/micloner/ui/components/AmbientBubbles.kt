package com.milad.micloner.ui.components

import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.milad.micloner.engine.BubbleField
import com.milad.micloner.ui.theme.LocalMiAppearance
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlin.math.min

/**
 * One drift clock for every bubble backdrop on screen, so the bubbles carry on where they were when you move between
 * the main screens and the building screen (and two backdrops alive during a transition never double the pace).
 */
private object BubbleClock {
    /** seconds of drift time (starts mid-cycle so the first frame already looks composed) */
    val t = mutableFloatStateOf(17.5f)
    /** frame time of the last advance, shared by every backdrop */
    var lastNanos = 0L
}

/**
 * v2.3.0 app-wide soft bubble backdrop (original code; the look follows the calm backgrounds of the Morphe app).
 *
 * Large, solid, very low-contrast circles from [BubbleField] in the theme's own colour, translucent so where they overlap
 * they read a little deeper. They drift on slow sine paths (periods 20–60 s) and breathe their size a few percent.
 *
 *  - Colour: the theme's primary, muted toward the text colour, at ~5 % (a touch more in dark, where the circles come out
 *    slightly lighter than the background). Works for light / dark / pure black and every theme and contrast option.
 *  - Cheap: at most 8 `drawCircle` calls, nothing allocated per frame; the clock is a float state read only in the
 *    draw phase (frames redraw, nothing recomposes); ~30 fps; runs only while the screen is resumed.
 *  - Still when Android's "Remove animations" is on or Mi Cloner's motion is set to calm ("standard").
 *  - Off entirely with Settings → Appearance → Background bubbles; "Low" visibility lowers the opacity.
 *
 * @param pace drift speed multiplier, read by the frame loop (the building screen drifts a little faster while working)
 * @param swell radius multiplier read in the draw phase (a gentle bloom when a clone is done)
 * @param dim 0…1 read in the draw phase (fades the bubbles back after a failure)
 */
@Composable
fun AmbientBubbles(
    modifier: Modifier = Modifier,
    pace: () -> Float = { 1f },
    swell: () -> Float = { 1f },
    dim: () -> Float = { 0f },
) {
    val appearance = LocalMiAppearance.current
    if (!appearance.bubbles) return
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val dark = LocalMiExtras.current.isDark
    val systemStill = remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
    val still = systemStill || appearance.motion == "standard"
    val low = appearance.bubbleLevel == "low"

    // per-bubble colours, computed when the theme changes (never per frame)
    val hue = lerp(c.primary, c.tertiary, 0.2f)
    val tint = if (dark) lerp(hue, c.onBackground, 0.45f) else lerp(hue, c.onBackground, 0.22f)
    val base = (if (dark) 0.065f else 0.055f) * (if (low) 0.55f else 1f)
    val colors = remember(tint, base) { BubbleField.BUBBLES.map { tint.copy(alpha = (base * it.weight).coerceIn(0f, 1f)) } }

    val paceNow by rememberUpdatedState(pace)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(still, lifecycle) {
        if (still) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var p = paceNow()
            while (true) {
                withFrameNanos { now ->
                    val clock = BubbleClock
                    if (clock.lastNanos == 0L || now < clock.lastNanos) { clock.lastNanos = now; return@withFrameNanos }
                    val dt = (now - clock.lastNanos) / 1_000_000_000f
                    // ~30 fps is plenty for motion this slow; skip the in-between vsyncs (90/120 Hz phones)
                    if (dt >= 1f / 31f) {
                        p += (paceNow() - p) * min(1f, dt * 1.2f)
                        clock.t.floatValue += min(dt, 0.1f) * p
                        clock.lastNanos = now
                    }
                }
            }
        }
    }

    Spacer(
        modifier.fillMaxSize().drawBehind {
            val t = BubbleClock.t.floatValue
            val unit = min(size.width, size.height)
            val grow = swell()
            val fade = (1f - 0.6f * dim().coerceIn(0f, 1f))
            val list = BubbleField.BUBBLES
            for (i in list.indices) {
                val b = list[i]
                val r = BubbleField.radius(b, t) * unit * grow
                if (r <= 1f) continue
                drawCircle(
                    color = colors[i],
                    radius = r,
                    center = Offset(BubbleField.x(b, t) * size.width, BubbleField.y(b, t) * size.height),
                    alpha = fade,
                )
            }
        },
    )
}

