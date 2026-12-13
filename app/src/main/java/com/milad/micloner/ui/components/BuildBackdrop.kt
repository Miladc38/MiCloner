package com.milad.micloner.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import kotlin.math.PI
import kotlin.math.sin

/** What the build is doing, for the backdrop's pace and mood. */
enum class BackdropMood { IDLE, WORKING, DONE, FAILED }

/**
 * Backdrop of the clone-building screens. v2.3.0: the same soft bubbles as every other screen ([AmbientBubbles]),
 * drifting a little faster while a clone is being built (still calm), one gentle swell when it is done, fading back
 * after a failure. Still with "Remove animations" / calm motion, hidden when Background bubbles is off. v2.3.1: circles
 * fade softly where they would sit behind the icons or the title.
 */
@Composable
fun BuildBackdrop(mood: BackdropMood, modifier: Modifier = Modifier) {
    val bloom = remember { Animatable(0f) }
    val dim = remember { Animatable(0f) }
    LaunchedEffect(mood) {
        when (mood) {
            BackdropMood.DONE -> { bloom.snapTo(0f); bloom.animateTo(1f, tween(1600, easing = FastOutSlowInEasing)) }
            BackdropMood.FAILED -> dim.animateTo(1f, tween(900))
            else -> { dim.animateTo(0f, tween(600)); bloom.snapTo(0f) }
        }
    }
    val moodNow by rememberUpdatedState(mood)
    AmbientBubbles(
        modifier = modifier,
        pace = {
            when (moodNow) {
                BackdropMood.WORKING -> 1.8f
                BackdropMood.DONE -> 1.1f
                BackdropMood.FAILED -> 0.4f
                BackdropMood.IDLE -> 1f
            }
        },
        // rises and settles back (sin over 0…π): +8 % at its peak
        swell = { 1f + 0.08f * sin(PI.toFloat() * bloom.value) },
        dim = { dim.value },
        // v2.3.1 keep the area of the two icons and the title clear
        clearCenter = true,
    )
}
