package com.milad.micloner.ui

import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.splashscreen.SplashScreenViewProvider

/**
 * 1.3.0 splash exit — never adds waiting time. The exit starts the moment the content is ready, even if the
 * (420 ms) icon animation is still running (it is simply interrupted): the splash fades out in ~170 ms while the
 * icon swells a little and fades, and the Compose content (MainActivity) slides up + fades in.
 * With "Remove animations" the splash is removed at once.
 */
object SplashExit {
    const val EXIT_MS = 170L
    /** The icon goes a little faster than the background so the cross-fade stays clean. */
    private const val ICON_EXIT_MS = 120L
    const val CONTENT_MS = 220
    private const val ICON_SCALE = 1.08f

    fun run(provider: SplashScreenViewProvider, motion: Boolean, onReveal: () -> Unit) {
        val view: View = provider.view
        if (!motion) {
            onReveal(); provider.remove(); return
        }
        val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
        val icon: View? = runCatching { provider.iconView }.getOrNull()
        var removed = false
        val finish = { if (!removed) { removed = true; runCatching { provider.remove() } } }
        onReveal()
        icon?.animate()
            ?.scaleX(ICON_SCALE)?.scaleY(ICON_SCALE)?.alpha(0f)
            ?.setDuration(ICON_EXIT_MS)?.setInterpolator(ease)
            ?.start()
        view.animate()
            .alpha(0f)
            .setDuration(EXIT_MS)
            .setInterpolator(ease)
            .withEndAction { finish() }
            .start()
        // Belt and braces: if the view animation is cancelled (window detached) never leave the splash on top.
        view.postDelayed({ finish() }, EXIT_MS + 120)
    }
}
