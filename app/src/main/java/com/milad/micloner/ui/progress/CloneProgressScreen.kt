package com.milad.micloner.ui.progress

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import kotlinx.coroutines.launch
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.milad.micloner.core.BuildProgress
import com.milad.micloner.core.CloneJobState
import com.milad.micloner.engine.CloneStage
import com.milad.micloner.ui.components.BackdropMood
import com.milad.micloner.ui.components.BuildBackdrop
import kotlinx.coroutines.delay
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.milad.micloner.R
import com.milad.micloner.core.JobPhase
import com.milad.micloner.engine.CloneStep
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.theme.LocalMiExtras
import androidx.compose.material3.toPath
import kotlin.math.cos
import kotlin.math.sin

/** Clip shape that morphs between two expressive polygons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress)
        val m = Matrix(); m.scale(size.width, size.height)
        path.transform(m)
        return Outline.Generic(path)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CloneProgressScreen(onClose: () -> Unit) {
    val graph = LocalGraph.current
    val job by graph.coordinator.job.collectAsState()
    val batch by graph.coordinator.batch.collectAsState()
    val state = job
    val c = MaterialTheme.colorScheme
    if (state == null) { LaunchedEffect(Unit) { onClose() }; return }
    val b = batch
    if (b != null && !b.isSingle) { BatchProgressScreen(b, onClose); return }
    val p = state.params
    val done = state.phase == JobPhase.DONE
    val failed = state.phase == JobPhase.FAILED
    // v2.2.1 built fine, the user cancelled the system install dialog: neutral, with Install again / Save
    val notInstalled = state.phase == JobPhase.NOT_INSTALLED
    val building = !done && !failed && !notInstalled
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val context = LocalContext.current
    var askCancel by remember { mutableStateOf(false) }
    KeepScreenOn(building)

    // --- the hero: original grows, then splits into its twin ------------------------------------
    val grow = remember { Animatable(0.6f) }
    val split = remember { Animatable(0f) }
    val morphT = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        grow.animateTo(1.12f, spring(dampingRatio = 0.55f, stiffness = 380f))
        grow.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 380f))
        split.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 200f))
    }
    LaunchedEffect(split.value > 0.6f) { if (split.value > 0.6f) morphT.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 120f)) }
    val celebrate = remember { Animatable(0f) }
    LaunchedEffect(done) { if (done) celebrate.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val shownProgress = rememberShownProgress(state)
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val saffron = LocalMiExtras.current.saffron
    val glow = LocalMiExtras.current.glow

    Box(Modifier.fillMaxSize().background(c.background)) {
    // v2.2.0 soft drifting light behind the twin (theme colours; rests with "Remove animations" / calm motion)
    BuildBackdrop(
        when {
            done -> BackdropMood.DONE
            failed -> BackdropMood.FAILED
            notInstalled || state.phase == JobPhase.WAITING_USER || state.phase == JobPhase.QUEUED -> BackdropMood.IDLE
            else -> BackdropMood.WORKING
        },
    )
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to glow.copy(alpha = glow.alpha * 0.6f), 0.35f to Color.Transparent))
            .statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
            val dir = if (rtl) -1f else 1f
            val spread = 74f * split.value
            // saffron sparks on success
            if (celebrate.value > 0f) {
                Canvas(Modifier.size(260.dp)) {
                    val center = Offset(size.width / 2 + dir * spread.dp.toPx(), size.height / 2)
                    val t = celebrate.value
                    for (i in 0 until 12) {
                        val a = Math.toRadians(i * 30.0 + 15).toFloat()
                        val r = (70.dp.toPx() + 60.dp.toPx() * t)
                        drawCircle(
                            color = (if (i % 3 == 0) c.tertiary else saffron).copy(alpha = (1f - t).coerceIn(0f, 1f)),
                            radius = (5.dp.toPx() * (1f - t * 0.6f)),
                            center = Offset(center.x + cos(a) * r, center.y + sin(a) * r),
                        )
                    }
                }
            }
            // original (moves toward the start side)
            Box(
                Modifier.offset(x = (-spread).dp).graphicsLayer {
                    scaleX = grow.value; scaleY = grow.value; alpha = 1f - 0.25f * split.value
                }
            ) { com.milad.micloner.ui.components.SourceIcon(p.sourcePackage, p.fromFile, p.sourceApks, 96.dp) }
            // twin (emerges from behind, moves toward the end side, mask morphs circle -> cookie)
            Box(
                Modifier.offset(x = spread.dp).graphicsLayer {
                    val s = grow.value * (0.85f + 0.15f * split.value) * (1f + 0.08f * celebrate.value * (1f - celebrate.value) * 4f)
                    scaleX = s; scaleY = s; alpha = split.value.coerceIn(0f, 1f)
                    rotationZ = (1f - split.value) * -18f
                },
                contentAlignment = Alignment.Center,
            ) {
                if (building) {
                    CircularWavyProgressIndicator(
                        progress = { shownProgress.floatValue },
                        modifier = Modifier.size(138.dp),
                        color = c.tertiary,
                        trackColor = c.tertiary.copy(alpha = 0.16f),
                    )
                }
                Box(
                    Modifier.size(104.dp).clip(MorphShape(morph, morphT.value)).background(c.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    val icon = p.icon
                    if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(84.dp))
                    else com.milad.micloner.ui.components.SourceIcon(p.sourcePackage, p.fromFile, p.sourceApks, 84.dp)
                }
                val checkScale by animateFloatAsState(if (done) 1f else 0f, spring(dampingRatio = 0.4f, stiffness = 600f), label = "check")
                if (checkScale > 0.01f) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).graphicsLayer { scaleX = checkScale; scaleY = checkScale }
                            .size(36.dp).clip(CircleShape).background(c.tertiary),
                        contentAlignment = Alignment.Center,
                    ) { Icon(painterResource(R.drawable.ms_check), null, tint = c.onTertiary, modifier = Modifier.size(22.dp)) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        AnimatedContent(
            targetState = state.phase,
            transitionSpec = { fadeIn(spring(stiffness = 800f)).togetherWith(fadeOut(spring(stiffness = 1600f))) },
            label = "title",
        ) { phase ->
            Text(
                stringResource(
                    when (phase) {
                        JobPhase.QUEUED, JobPhase.BUILDING, JobPhase.INSTALLING -> R.string.progress_building
                        JobPhase.WAITING_USER -> R.string.progress_waiting
                        JobPhase.DONE -> R.string.progress_done
                        JobPhase.FAILED -> R.string.progress_failed
                        JobPhase.NOT_INSTALLED -> R.string.progress_built
                    }
                ),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                color = if (phase == JobPhase.FAILED) c.error else c.onBackground,
            )
        }
        Spacer(Modifier.height(6.dp))
        if (done) {
            Text(stringResource(R.string.progress_done_sub, p.label), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            // v1.7.7 short result of "Remove ads" / "Allow screenshots"
            state.code?.let { r ->
                Spacer(Modifier.height(10.dp))
                val lines = buildList {
                    if (r.adsAsked) add(when {
                        !r.ok -> stringResource(R.string.res_ads_partial)
                        r.adEntries + r.adComponents == 0 -> stringResource(R.string.res_ads_nothing)
                        else -> stringResource(R.string.res_ads_done, r.networks.joinToString().ifEmpty { "—" }, r.adEntries, r.adComponents)
                    })
                    if (r.adsAsked && r.ok && r.adWaitSites > 0) add(stringResource(R.string.res_ads_wait_removed))
                    if (r.shotsAsked) add(if (r.shotSites > 0) stringResource(R.string.res_shots_done, r.shotSites) else stringResource(R.string.res_shots_runtime))
                }
                lines.forEach { l ->
                    Text(l, style = MaterialTheme.typography.bodyMedium, color = if (r.ok) c.tertiary else c.error, textAlign = TextAlign.Center)
                }
            }
        } else {
            LtrText(p.clonePackage)
        }
        if (building) {
            // v2.2.1: the stage chip is gone (the stage list below says the same, without the overlapping cross-fade)
            Spacer(Modifier.height(16.dp))
            BuildStats(state, shownProgress)
        }
        Spacer(Modifier.height(if (building) 16.dp else 28.dp))

        if (failed) {
            ErrorCard(state.errorCode, state.errorDetail, state.needBytes, state.freeBytes)
        } else if (notInstalled) {
            NotInstalledCard()
        } else {
            Steps(state)
        }
        Spacer(Modifier.height(28.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                done -> {
                    OutlinedButton(onClick = { graph.coordinator.clear(); onClose() }, shape = CircleShape) { Text(stringResource(R.string.done)) }
                    Button(
                        onClick = { graph.apps.launch(p.clonePackage); graph.coordinator.clear(); onClose() },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
                    ) {
                        Icon(painterResource(R.drawable.ms_open_in_new), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.open_clone))
                    }
                }
                notInstalled -> NotInstalledActions(state, index = 0, onClose = { graph.coordinator.clear(); onClose() })
                failed -> {
                    OutlinedButton(onClick = { graph.coordinator.clear(); onClose() }, shape = CircleShape) { Text(stringResource(R.string.done)) }
                    Button(onClick = { graph.coordinator.start(p) }, shape = CircleShape) {
                        Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.retry))
                    }
                }
                else -> {
                    TextButton(onClick = { askCancel = true }) { Text(stringResource(R.string.cancel)) }
                    if (state.phase == JobPhase.WAITING_USER) {
                        Button(onClick = { com.milad.micloner.installer.PendingConfirm.reopen(context) }, shape = CircleShape) {
                            Text(stringResource(R.string.open_installer))
                        }
                    } else {
                        // v2.2.0: a long build keeps running in the background (notification shows the stage)
                        FilledTonalButton(onClick = onClose, shape = CircleShape) { Text(stringResource(R.string.progress_hide)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
    }

    if (askCancel) {
        AlertDialog(
            onDismissRequest = { askCancel = false },
            icon = { Icon(painterResource(R.drawable.ms_warning), null) },
            title = { Text(stringResource(R.string.cancel_build_title)) },
            text = { Text(stringResource(R.string.cancel_build_body, p.label)) },
            confirmButton = {
                TextButton(onClick = { askCancel = false; graph.coordinator.cancel(); onClose() }) {
                    Text(stringResource(R.string.cancel_build_stop), color = c.error)
                }
            },
            dismissButton = { Button(onClick = { askCancel = false }, shape = CircleShape) { Text(stringResource(R.string.cancel_build_keep)) } },
        )
    }
    // the build finished while the question was open: nothing left to stop
    LaunchedEffect(building) { if (!building) askCancel = false }
}

/** v2.2.0 keeps the display awake while a build is on screen (the foreground service keeps the work itself alive). */
@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        if (on) view.keepScreenOn = true
        onDispose { if (on) view.keepScreenOn = false }
    }
}

/**
 * v2.2.0 the bar as drawn: real progress eased forward through a long stage ([BuildProgress.shown]), never moving
 * back while the same build runs. Read it only inside draw / progress lambdas so the screen does not recompose per frame.
 */
@Composable
internal fun rememberShownProgress(job: CloneJobState): MutableFloatState {
    val latest by rememberUpdatedState(job)
    val shown = remember(job.params.clonePackage, job.startedAt) { mutableFloatStateOf(job.progress) }
    LaunchedEffect(job.params.clonePackage, job.startedAt) {
        while (true) {
            withFrameMillis { }
            val j = latest
            val target = BuildProgress.shown(j)
            shown.floatValue = when (j.phase) {
                JobPhase.FAILED -> shown.floatValue
                JobPhase.DONE, JobPhase.NOT_INSTALLED -> shown.floatValue + (1f - shown.floatValue) * 0.2f
                else -> maxOf(shown.floatValue, shown.floatValue + (target - shown.floatValue) * 0.16f)
            }
            // settled: stop ticking (a retry is a new build → new key → a fresh loop)
            if (j.phase == JobPhase.FAILED || ((j.phase == JobPhase.DONE || j.phase == JobPhase.NOT_INSTALLED) && shown.floatValue > 0.999f)) break
            delay(33)
        }
    }
    return shown
}

/** v2.2.0 progress · speed · time left, refreshed once a second (time left smoothed so it doesn't jump around). */
@Composable
private fun BuildStats(job: CloneJobState, shown: MutableFloatState) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val latest by rememberUpdatedState(job)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var eta by remember(job.startedAt) { mutableStateOf<Long?>(null) }
    LaunchedEffect(job.startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            val raw = BuildProgress.etaMs(latest, now)
            eta = when {
                raw == null -> null
                eta == null -> raw
                else -> ((eta!! - 1000L).coerceAtLeast(0L) * 0.65 + raw * 0.35).toLong()
            }
            delay(1000)
        }
    }
    val speed = BuildProgress.bytesPerSecond(job, now)
    Surface(color = c.surfaceContainerLow.copy(alpha = 0.82f), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(vertical = 14.dp, horizontal = 8.dp)) {
            Stat(stringResource(R.string.stat_progress), Modifier.weight(1f)) {
                // reads the eased bar value in its own scope: only this text recomposes per frame
                val pct = (shown.floatValue * 100f).toInt().coerceIn(0, 100)
                Text(stringResource(R.string.notif_progress_sub, pct),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1)
            }
            StatDivider()
            Stat(stringResource(R.string.stat_speed), Modifier.weight(1f)) {
                Text(
                    speed?.let { stringResource(R.string.speed_per_second, BuildProgress.size(context, it)) }
                        ?: if (job.bytesTotal > 0) BuildProgress.size(context, job.bytesTotal) else "—",
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1,
                )
            }
            StatDivider()
            Stat(stringResource(R.string.stat_left), Modifier.weight(1f)) {
                AnimatedContent(targetState = BuildProgress.etaText(context, eta) ?: "…", transitionSpec = { fadeIn(tween(250)).togetherWith(fadeOut(tween(150))) }, label = "eta") { t ->
                    Text(t, style = MaterialTheme.typography.titleSmall, maxLines = 2, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, modifier: Modifier, value: @Composable () -> Unit) {
    Column(modifier.padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        value()
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun StatDivider() {
    Box(Modifier.padding(vertical = 4.dp).width(1.dp).height(34.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)))
}

@Composable
private fun Steps(job: CloneJobState) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val items = listOf(
        R.string.step_prepare, R.string.step_patch, R.string.step_resources, R.string.step_code,
        R.string.step_write, R.string.step_sign_align, R.string.step_install,
    )
    val current = when {
        job.phase == JobPhase.DONE -> items.size
        job.phase == JobPhase.INSTALLING || job.phase == JobPhase.WAITING_USER -> 6
        else -> when (job.stage) {
            null, CloneStage.ANALYSE -> 0
            CloneStage.MANIFEST -> 1
            CloneStage.RESOURCES -> 2
            CloneStage.CODE, CloneStage.NATIVE -> 3
            CloneStage.WRITE -> 4
            CloneStage.SIGN -> 5
        }
    }
    Surface(color = c.surfaceContainerLow.copy(alpha = 0.86f), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            items.forEachIndexed { i, res ->
                val reached = i < current
                val active = i == current
                val dot by animateColorAsState(
                    when { reached -> c.tertiary; active -> c.primary; else -> c.outlineVariant },
                    spring(stiffness = 800f), label = "dot",
                )
                Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    // v2.2.1 the current stage breathes gently (still with "Remove animations", slower with calm motion)
                    val breath = if (active && job.phase != JobPhase.DONE) rememberBreath() else null
                    Box(
                        Modifier.size(22.dp)
                            .graphicsLayer {
                                val b = breath?.value ?: 1f
                                scaleX = 0.9f + 0.1f * b; scaleY = 0.9f + 0.1f * b
                                alpha = 0.55f + 0.45f * b
                            }
                            .clip(CircleShape).background(dot),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (reached) Icon(painterResource(R.drawable.ms_check), null, tint = c.onTertiary, modifier = Modifier.size(14.dp))
                        else if (active) Box(Modifier.size(8.dp).clip(CircleShape).background(c.onPrimary))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        stringResource(res),
                        style = if (active) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                        color = if (reached || active) c.onSurface else c.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (active) BuildProgress.apkOf(context, job)?.let { Text(BuildProgress.line(context, it), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(code: String?, detail: String?, needBytes: Long = 0L, freeBytes: Long = 0L) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val res = when (code) {
        "key" -> R.string.err_key
        "key_missing" -> R.string.err_key_missing
        "source" -> R.string.err_source
        "engine_bad_input" -> R.string.err_engine_bad_input
        "engine_parse" -> R.string.err_engine_parse
        "engine_patch" -> R.string.err_engine_patch
        "engine_sign" -> R.string.err_engine_sign
        "engine_io" -> R.string.err_engine_io
        "engine_storage" -> R.string.err_engine_storage
        "engine_memory" -> R.string.err_engine_memory
        "engine_cancelled" -> R.string.err_engine_cancelled
        "install_conflicting_provider" -> R.string.err_install_conflicting_provider
        "install_duplicate_permission" -> R.string.err_install_duplicate_permission
        "install_update_incompatible" -> R.string.err_install_update_incompatible
        "install_deprecated_sdk" -> R.string.err_install_deprecated_sdk
        "install_storage" -> R.string.err_install_storage
        "install_aborted" -> R.string.err_install_aborted
        "install_blocked" -> R.string.err_install_blocked
        "install_incompatible" -> R.string.err_install_incompatible
        "install_conflict" -> R.string.err_install_conflict
        "install_invalid" -> R.string.err_install_invalid
        else -> R.string.err_install_failure
    }
    val storage = code == "engine_storage" || code == "install_storage"
    // v2.2.0 what to do about it, in words (the raw detail stays behind "Details")
    val advice = when {
        code == "engine_storage" && needBytes > 0 && freeBytes > 0 ->
            stringResource(R.string.err_storage_detail, BuildProgress.size(context, needBytes), BuildProgress.size(context, freeBytes))
        storage -> stringResource(R.string.err_storage_generic)
        code == "engine_memory" -> stringResource(R.string.err_memory_detail)
        else -> null
    }
    Surface(color = c.errorContainer, contentColor = c.onErrorContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_warning), null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(res), style = MaterialTheme.typography.titleSmall)
            }
            if (advice != null) {
                Spacer(Modifier.height(8.dp))
                Text(advice, style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (storage) {
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text(stringResource(R.string.free_up_space)) }
                }
                if (!detail.isNullOrBlank()) TextButton(onClick = { expanded = !expanded }) { Text(stringResource(R.string.details)) }
            }
            if (!detail.isNullOrBlank()) {
                AnimatedVisibility(expanded) {
                    Text(detail, style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
                }
            }
        }
    }
}

/**
 * v2.2.1 a slow 0→1→0 breath for the current stage's dot. Android's "Remove animations" (animator scale 0) keeps it
 * still at full strength; the calm motion setting breathes slower and shallower. Read the value only in a draw /
 * graphicsLayer lambda so the row does not recompose per frame.
 */
@Composable
internal fun rememberBreath(): androidx.compose.runtime.State<Float> {
    val context = LocalContext.current
    val calm = com.milad.micloner.ui.theme.LocalMiAppearance.current.motion == "standard"
    val still = remember(context) {
        runCatching { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
    val v = remember { mutableStateOf(1f) }
    if (still) return v
    val t = rememberInfiniteTransition(label = "breath")
    val a = t.animateFloat(
        initialValue = if (calm) 0.45f else 0.2f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (calm) 1500 else 950, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathValue",
    )
    return a
}

/** v2.2.1 built fine, install cancelled: a calm card (not an error) that says what can be done next. */
@Composable
private fun NotInstalledCard() {
    val c = MaterialTheme.colorScheme
    Surface(color = c.secondaryContainer.copy(alpha = 0.85f), contentColor = c.onSecondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_info), null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.err_install_aborted), style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.install_cancelled_hint), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * v2.2.1 Close · Install · Save for a clone that was built but not installed. Install opens the system dialog again
 * with the APK(s) already built; Save asks where to put the file (system file picker) and writes .apk / .apks there.
 */
@Composable
internal fun NotInstalledActions(job: CloneJobState, index: Int, onClose: (() -> Unit)?, compact: Boolean = false) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pkg = job.params.clonePackage
    var saving by remember(pkg) { mutableStateOf(false) }
    val onPicked: (android.net.Uri?) -> Unit = { uri ->
        if (uri != null) {
            saving = true
            scope.launch {
                val ok = graph.coordinator.saveBuilt(pkg, uri)
                saving = false
                val name = graph.coordinator.keptApks(pkg)?.let { com.milad.micloner.engine.BuiltCloneExport.fileName(job.params.label, it) } ?: job.params.label
                android.widget.Toast.makeText(
                    context,
                    if (ok) context.getString(R.string.save_clone_done, name) else context.getString(R.string.save_clone_failed),
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val saveApk = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/vnd.android.package-archive"), onPicked,
    )
    val saveApks = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"), onPicked,
    )
    val save: () -> Unit = {
        val apks = graph.coordinator.keptApks(pkg)
        if (apks == null) {
            android.widget.Toast.makeText(context, R.string.save_clone_gone, android.widget.Toast.LENGTH_LONG).show()
        } else {
            val name = com.milad.micloner.engine.BuiltCloneExport.fileName(job.params.label, apks)
            runCatching { if (apks.size <= 1) saveApk.launch(name) else saveApks.launch(name) }
        }
    }
    val install: () -> Unit = {
        if (graph.coordinator.keptApks(pkg) == null) android.widget.Toast.makeText(context, R.string.save_clone_gone, android.widget.Toast.LENGTH_LONG).show()
        else graph.coordinator.installAgain(index)
    }
    if (compact) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = install, enabled = !saving) { Text(stringResource(R.string.action_install)) }
            TextButton(onClick = save, enabled = !saving) { Text(stringResource(if (saving) R.string.saving_clone else R.string.save)) }
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onClose != null) OutlinedButton(onClick = onClose, shape = CircleShape, enabled = !saving) { Text(stringResource(R.string.close)) }
        Button(onClick = install, shape = CircleShape, enabled = !saving) {
            Icon(painterResource(R.drawable.ms_system_update), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_install))
        }
        FilledTonalButton(onClick = save, shape = CircleShape, enabled = !saving) {
            if (saving) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.onSecondaryContainer)
            else Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(if (saving) R.string.saving_clone else R.string.save))
        }
    }
}
