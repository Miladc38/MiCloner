package com.milad.micloner.ui.progress

import androidx.compose.animation.AnimatedContent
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
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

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
    val shownProgress by animateFloatAsState(state.progress, spring(stiffness = 200f), label = "p")
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val saffron = LocalMiExtras.current.saffron
    val glow = LocalMiExtras.current.glow

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to glow, 0.5f to c.background))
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
                if (!done && !failed) {
                    CircularWavyProgressIndicator(
                        progress = { shownProgress },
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
        Spacer(Modifier.height(28.dp))

        if (failed) {
            ErrorCard(state.errorCode, state.errorDetail)
        } else {
            Steps(state.step, state.phase)
        }
        Spacer(Modifier.height(28.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
                failed -> {
                    OutlinedButton(onClick = { graph.coordinator.clear(); onClose() }, shape = CircleShape) { Text(stringResource(R.string.done)) }
                    Button(onClick = { graph.coordinator.start(p) }, shape = CircleShape) {
                        Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.retry))
                    }
                }
                else -> {
                    TextButton(onClick = { graph.coordinator.cancel(); onClose() }) { Text(stringResource(R.string.cancel)) }
                    if (state.phase == JobPhase.WAITING_USER) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        Button(onClick = { com.milad.micloner.installer.PendingConfirm.reopen(ctx) }, shape = CircleShape) {
                            Text(stringResource(R.string.open_installer))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Steps(step: CloneStep, phase: JobPhase) {
    val c = MaterialTheme.colorScheme
    val items = listOf(
        R.string.step_prepare, R.string.step_patch, R.string.step_icon, R.string.step_write, R.string.step_sign, R.string.step_install,
    )
    val current = when {
        phase == JobPhase.DONE -> items.size
        phase == JobPhase.INSTALLING || phase == JobPhase.WAITING_USER -> 5
        else -> when (step) {
            CloneStep.PREPARE -> 0; CloneStep.PATCH -> 1; CloneStep.ICON -> 2; CloneStep.WRITE -> 3; CloneStep.SIGN -> 4; CloneStep.DONE -> 5
        }
    }
    Surface(color = c.surfaceContainerLow, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            items.forEachIndexed { i, res ->
                val reached = i < current
                val active = i == current
                val dot by animateColorAsState(
                    when { reached -> c.tertiary; active -> c.primary; else -> c.outlineVariant },
                    spring(stiffness = 800f), label = "dot",
                )
                Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(dot), contentAlignment = Alignment.Center) {
                        if (reached) Icon(painterResource(R.drawable.ms_check), null, tint = c.onTertiary, modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        stringResource(res),
                        style = if (active) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                        color = if (reached || active) c.onSurface else c.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(code: String?, detail: String?) {
    val c = MaterialTheme.colorScheme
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
    Surface(color = c.errorContainer, contentColor = c.onErrorContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_warning), null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(res), style = MaterialTheme.typography.titleSmall)
            }
            if (!detail.isNullOrBlank()) {
                TextButton(onClick = { expanded = !expanded }) { Text(stringResource(R.string.details)) }
                AnimatedVisibility(expanded) {
                    Text(detail, style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
                }
            }
        }
    }
}
