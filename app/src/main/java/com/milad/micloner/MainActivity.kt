package com.milad.micloner

import android.animation.ValueAnimator
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milad.micloner.core.AppGraph
import com.milad.micloner.data.AppSettings
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.MiClonerRoot
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import com.milad.micloner.ui.theme.MiClonerTheme

class MiClonerApp : Application(), androidx.work.Configuration.Provider {
    // v1.3.1: on-demand WorkManager init (the default initializer ran on the main thread before the first frame).
    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build()

    lateinit var graph: AppGraph
        private set
    /** v2.3.0 false only in the :dexrw helper process (no graph there). */
    val isGraphReady: Boolean get() = this::graph.isInitialized

    override fun onCreate() {
        super.onCreate()
        // v1.3: the dex rewrite helper process needs nothing else.
        if (android.os.Build.VERSION.SDK_INT >= 28 && android.app.Application.getProcessName()?.endsWith(":dexrw") == true) return
        // Diagnostics: keep Mi Cloner's own crashes (with stack trace) for Settings → Diagnostics.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            runCatching { com.milad.micloner.core.DiagnosticsLog.event(this, "crash", "uncaught in ${th.name}", e) }
            previous?.uncaughtException(th, e)
        }
        graph = AppGraph(this)
        // v1.5.0 #89: re-open the root channel the user switched on (su prompt only the first time)
        if (graph.v150.root.value) com.milad.micloner.installer.Privileged.setRootEnabled(true)
        // UI language: "Phone default" (empty app-locale list) unless the user picked one in Settings.
        // v1.0.0 forced "fa" on first run; that silently overrode the phone language, so undo it once.
        val prefs = getSharedPreferences("boot", MODE_PRIVATE)
        if (!prefs.getBoolean("locale_v101", false)) {
            if (prefs.getBoolean("locale_init", false)) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
            }
            prefs.edit().putBoolean("locale_v101", true).apply()
        }
        // v1.3.1 cold start (Milad's report: "Skipped 51 frames"): nothing below needs to finish before the first
        // frame, so binder-heavy setup runs on a background thread and Shizuku waits for the main thread to go idle.
        graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.milad.micloner.core.Notifications.createChannels(this@MiClonerApp) }
            runCatching {
                val st = graph.settings.settings.first()
                com.milad.micloner.core.UpdateMonitor.schedule(this@MiClonerApp, st.autoUpdate, st.autoUpdateUnmetered, st.autoUpdateCharging)
            }
            runCatching { com.milad.micloner.core.LauncherIcons.apply(this@MiClonerApp, graph, graph.v150.launcherIcon.value) }
            // v1.7.2: remove what the Virtual engine left behind, sweep shortcuts of clones that are gone
            runCatching { com.milad.micloner.core.LegacyCleanup.run(this@MiClonerApp, graph) }
        }
        android.os.Looper.getMainLooper().queue.addIdleHandler {
            runCatching { com.milad.micloner.installer.ShizukuBridge.init(this) }
            false
        }
        graph.scope.launch { delay(1500); runCatching { graph.updates.refresh(notify = true) } }
        // v1.3: device profiles live inside the installed clones; take them back into the records if needed.
        graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { delay(2500); runCatching { com.milad.micloner.core.identity.IdentityRegistry.sync(graph) } }
        // v1.3.2 (research/10): find every clone we made (marker / legacy), match keys, keep vault + state backup current.
        graph.recovery.onAppStart()
    }
}

class MainActivity : AppCompatActivity() {
    /** An APK opened from a file manager ("Open with Mi Cloner"). */
    private var incomingApk by mutableStateOf<Uri?>(null)
    /** Deep link from a notification ("updates" / "progress"). */
    private var openRequest by mutableStateOf<String?>(null)
    /** 1.2.2: flips when the splash starts its exit; the home content then slides up + fades in. */
    private var revealed by mutableStateOf(false)
    /** Set as soon as the system hands us the splash for its exit (none is shown e.g. on an in-app relaunch). */
    @Volatile private var exitStarted = false

    override fun onResume() {
        super.onResume(); com.milad.micloner.core.AppVisibility.resumed++
        // v2.3.0 clones uninstalled outside Mi Cloner while it was away (missed broadcasts) leave the list
        val app = application as MiClonerApp
        if (app.isGraphReady) app.graph.scope.launch { runCatching { com.milad.micloner.core.CloneAutoRemove.reconcile(app.graph, "resume") } }
    }
    override fun onPause() { com.milad.micloner.core.AppVisibility.resumed--; super.onPause() }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 12 splash (back-ported to 26+). Animated "clone" icon on 31+ (1.3.0: AVD 420 ms, interruptible), static below.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val graph = (application as MiClonerApp).graph
        // "Remove animations" (animator duration scale 0) → no exit animation, content shown as-is.
        val motion = ValueAnimator.areAnimatorsEnabled()
        if (savedInstanceState != null || !motion) revealed = true
        // 1.3.0: no minimum on-screen time. Hold the splash only while the cached app list is not published yet
        // (usually a few ms on a warm start); capped so a first run without a cache never stalls on it.
        val shownAt = SystemClock.uptimeMillis()
        splash.setKeepOnScreenCondition { graph.apps.apps.value == null && SystemClock.uptimeMillis() - shownAt < 500 }
        splash.setOnExitAnimationListener { provider ->
            exitStarted = true
            com.milad.micloner.ui.SplashExit.run(provider, motion) { revealed = true }
        }
        incomingApk = incomingUri(intent)
        if (savedInstanceState == null) openRequest = intent?.getStringExtra(com.milad.micloner.core.Notifications.EXTRA_OPEN)
        setContent {
            val settings by graph.settings.settings.collectAsStateWithLifecycle(AppSettings())
            // v1.5.0 #69 theme presets / My themes, #70 in-app text size
            val themeId by graph.v150.theme.collectAsStateWithLifecycle()
            val myThemes by graph.v150.myThemes.collectAsStateWithLifecycle()
            val textScale by graph.v150.textScale.collectAsStateWithLifecycle()
            val appsLayout by graph.v150.appsLayout.collectAsStateWithLifecycle()
            val density by graph.v150.density.collectAsStateWithLifecycle()
            val corners by graph.v150.corners.collectAsStateWithLifecycle()
            val cards by graph.v150.cards.collectAsStateWithLifecycle()
            val layout = androidx.compose.runtime.remember(appsLayout, density, corners, cards) {
                com.milad.micloner.ui.theme.MiLayout(density, corners, cards, appsLayout == "list")
            }
            // v2.1.0 contrast, motion and font
            val contrast by graph.v150.contrast.collectAsStateWithLifecycle()
            val motion by graph.v150.motion.collectAsStateWithLifecycle()
            val font by graph.v150.font.collectAsStateWithLifecycle()
            val bubbles by graph.v150.bubbles.collectAsStateWithLifecycle()
            val bubbleLevel by graph.v150.bubbleLevel.collectAsStateWithLifecycle()
            val appearance = androidx.compose.runtime.remember(contrast, motion, font, bubbles, bubbleLevel) {
                com.milad.micloner.ui.theme.MiAppearance(contrast, motion, font, bubbles, bubbleLevel)
            }
            MiClonerTheme(settings, themeId, myThemes, textScale, layout, appearance) {
                val dark = LocalMiExtras.current.isDark
                LaunchedEffect(dark) {
                    enableEdgeToEdge(
                        statusBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, Brand.Midnight.toArgb()),
                        navigationBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, Brand.Midnight.toArgb()),
                    )
                }
                // Safety net: no splash was shown (or an OEM never calls the exit listener) → show the content anyway.
                LaunchedEffect(Unit) {
                    val t0 = SystemClock.uptimeMillis()
                    while (graph.apps.apps.value == null && SystemClock.uptimeMillis() - t0 < 500) delay(16)
                    delay(120)
                    if (!exitStarted) revealed = true
                }
                val reveal by animateFloatAsState(
                    targetValue = if (revealed) 1f else 0f,
                    animationSpec = tween(com.milad.micloner.ui.SplashExit.CONTENT_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
                    label = "splashReveal",
                )
                CompositionLocalProvider(LocalGraph provides graph) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            alpha = reveal
                            translationY = (1f - reveal) * 24.dp.toPx()
                        }
                    ) {
                        MiClonerRoot(
                            settings = settings,
                            incomingApk = incomingApk,
                            onIncomingConsumed = { incomingApk = null },
                            openRequest = openRequest,
                            onOpenConsumed = { openRequest = null },
                        )
                    }
                }
            }
        }
    }

    /** v1.3.1 S5: "Open with" (VIEW) or the share sheet (SEND with one stream). */
    private fun incomingUri(i: Intent?): Uri? = when (i?.action) {
        Intent.ACTION_VIEW -> i.data
        Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
        else -> null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incomingUri(intent)?.let { incomingApk = it }
        intent.getStringExtra(com.milad.micloner.core.Notifications.EXTRA_OPEN)?.let { openRequest = it }
    }
}
