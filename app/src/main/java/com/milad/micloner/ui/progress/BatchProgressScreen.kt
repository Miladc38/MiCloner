package com.milad.micloner.ui.progress

import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.milad.micloner.core.BuildProgress
import com.milad.micloner.ui.components.BackdropMood
import com.milad.micloner.ui.components.BuildBackdrop
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.BatchKind
import com.milad.micloner.core.BatchState
import com.milad.micloner.core.CloneJobState
import com.milad.micloner.core.JobPhase
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.theme.LocalMiExtras

private fun digits(n: Int) = String.format(java.util.Locale.getDefault(), "%d", n)

/** Sequential queue (batch clone / update clones / restore): overall progress + one row per clone. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BatchProgressScreen(b: BatchState, onClose: () -> Unit) {
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    val overall by animateFloatAsState(if (b.finished) 1f else b.overall, spring(stiffness = 120f), label = "o")
    val list = rememberLazyListState()
    LaunchedEffect(b.current) { if (!b.finished) runCatching { list.animateScrollToItem(b.current) } }
    val waiting = b.items.getOrNull(b.current)?.phase == JobPhase.WAITING_USER
    var askStop by remember { mutableStateOf(false) }
    KeepScreenOn(!b.finished)

    Box(Modifier.fillMaxSize().background(c.background)) {
    BuildBackdrop(
        when {
            b.finished && b.failedCount == 0 -> BackdropMood.DONE
            b.finished -> BackdropMood.FAILED
            waiting -> BackdropMood.IDLE
            else -> BackdropMood.WORKING
        },
    )
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow.copy(alpha = glow.alpha * 0.6f), 0.35f to Color.Transparent))
            .statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(28.dp))
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            CircularWavyProgressIndicator(
                progress = { overall }, modifier = Modifier.size(150.dp),
                color = if (b.finished && b.failedCount == 0) c.tertiary else c.primary,
                trackColor = c.primary.copy(alpha = 0.14f),
            )
            AnimatedContent(
                targetState = if (b.finished) -1 else b.current,
                transitionSpec = { (scaleIn(spring(dampingRatio = 0.55f, stiffness = 500f)) + fadeIn()).togetherWith(scaleOut() + fadeOut()) },
                label = "center",
            ) { idx ->
                if (idx == -1) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(if (b.failedCount == 0) c.tertiary else c.errorContainer), contentAlignment = Alignment.Center) {
                        Icon(
                            painterResource(if (b.failedCount == 0) R.drawable.ms_check else R.drawable.ms_warning), null,
                            tint = if (b.failedCount == 0) c.onTertiary else c.onErrorContainer, modifier = Modifier.size(44.dp),
                        )
                    }
                } else ItemIcon(b.items[idx], 84.dp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            when {
                b.finished -> stringResource(R.string.batch_done_title)
                b.inInstallPhase -> stringResource(R.string.batch_installing)
                b.kind == BatchKind.UPDATE -> stringResource(R.string.batch_updating)
                b.kind == BatchKind.RESTORE -> stringResource(R.string.batch_restoring)
                else -> stringResource(R.string.batch_cloning)
            },
            style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                b.finished -> stringResource(R.string.batch_done_body, b.doneCount, b.items.size)
                b.inInstallPhase -> stringResource(R.string.batch_install_notif_title, b.current + 1, b.items.size)
                else -> stringResource(R.string.batch_notif_title, b.current + 1, b.items.size)
            },
            style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant,
        )
        if (b.finished && b.notInstalledCount > 0) {
            Text(stringResource(R.string.batch_not_installed_n, b.notInstalledCount), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        AnimatedVisibility(waiting, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Surface(color = c.tertiaryContainer, shape = RoundedCornerShape(24.dp), modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.batch_tap_install), color = c.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    // v2.3.1 only when the install window is waiting but not on screen (after ~3 s back in Mi Cloner)
                    ShowInstallerAgain(waiting)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(b.items, key = { i, it -> "$i-${it.params.clonePackage}" }) { i, item ->
                val top = if (i == 0) 24.dp else 8.dp
                val bottom = if (i == b.items.lastIndex) 24.dp else 8.dp
                ItemRow(item, i, i == b.current && !b.finished, b.finished, RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
            }
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (b.finished) {
                if (b.notInstalledCount > 1) {
                    Button(onClick = { graph.coordinator.installAllRemaining() }, shape = CircleShape) {
                        Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.batch_install_remaining, b.notInstalledCount), maxLines = 1)
                    }
                }
                if (b.failedCount > 0) {
                    OutlinedButton(onClick = { graph.coordinator.retryFailed() }, shape = CircleShape) {
                        Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.batch_retry_failed, b.failedCount), maxLines = 1)
                    }
                }
                Button(
                    onClick = { graph.coordinator.clear(); onClose() }, shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
                ) { Text(stringResource(R.string.done)) }
            } else {
                TextButton(onClick = onClose) { Text(stringResource(R.string.batch_background)) }
                OutlinedButton(onClick = { askStop = true }, shape = CircleShape) { Text(stringResource(R.string.batch_stop)) }
            }
        }
    }
    }
    if (askStop && !b.finished) {
        AlertDialog(
            onDismissRequest = { askStop = false },
            icon = { Icon(painterResource(R.drawable.ms_warning), null) },
            title = { Text(stringResource(R.string.cancel_build_title)) },
            text = { Text(stringResource(R.string.cancel_build_body, b.items.getOrNull(b.current)?.params?.label.orEmpty())) },
            confirmButton = { TextButton(onClick = { askStop = false; graph.coordinator.cancel(); onClose() }) { Text(stringResource(R.string.cancel_build_stop), color = c.error) } },
            dismissButton = { Button(onClick = { askStop = false }, shape = CircleShape) { Text(stringResource(R.string.cancel_build_keep)) } },
        )
    }
}

@Composable
private fun ItemIcon(item: CloneJobState, size: androidx.compose.ui.unit.Dp) {
    val icon = item.params.icon
    when {
        icon != null -> Image(icon.asImageBitmap(), null, Modifier.size(size))
        // Batch icons are rendered lazily during the build; once installed, show the clone's real icon.
        item.phase == JobPhase.DONE -> AppIcon(item.params.clonePackage, size)
        else -> com.milad.micloner.ui.components.SourceIcon(item.params.sourcePackage, item.params.fromFile, item.params.sourceApks, size)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ItemRow(item: CloneJobState, index: Int, active: Boolean, batchFinished: Boolean, shape: RoundedCornerShape) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (active) c.secondaryContainer else c.surfaceContainerLow, spring(stiffness = 600f), label = "bg")
    Surface(color = bg, shape = shape, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ItemIcon(item, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.params.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                when (item.phase) {
                    JobPhase.BUILDING, JobPhase.INSTALLING, JobPhase.WAITING_USER -> {
                        // v2.2.0 eased through long stages + the stage in words
                        val shown = rememberShownProgress(item)
                        LinearWavyProgressIndicator(progress = { shown.floatValue }, modifier = Modifier.fillMaxWidth().height(8.dp), color = c.primary, trackColor = c.primary.copy(alpha = 0.14f))
                        Spacer(Modifier.height(4.dp))
                        val ctx = LocalContext.current
                        Text(
                            BuildProgress.stageLine(ctx, item),
                            style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // v2.2.1 built, install cancelled: not a failure; Install / Save right on the row once the queue is done
                    JobPhase.NOT_INSTALLED -> {
                        Text(stringResource(R.string.batch_item_not_installed), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        if (batchFinished) NotInstalledActions(item, index, onClose = null, compact = true)
                    }
                    JobPhase.FAILED -> {
                        Text(
                            stringResource(errorTitleRes(item.errorCode)),
                            style = MaterialTheme.typography.bodySmall,
                            color = c.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        item.errorDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                            Text(
                                detail,
                                style = MaterialTheme.typography.labelSmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                                color = c.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    else -> Text(
                        stringResource(
                            when (item.phase) {
                                JobPhase.QUEUED -> R.string.batch_queued
                                JobPhase.BUILT -> R.string.batch_built_waiting
                                JobPhase.DONE -> R.string.batch_item_done
                                else -> R.string.progress_failed
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.phase == JobPhase.BUILT) c.primary else c.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                when (item.phase) {
                    JobPhase.DONE -> Box(Modifier.size(26.dp).clip(CircleShape).background(c.tertiary), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ms_check), null, tint = c.onTertiary, modifier = Modifier.size(16.dp))
                    }
                    JobPhase.BUILT -> Box(Modifier.size(26.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimaryContainer, modifier = Modifier.size(16.dp))
                    }
                    JobPhase.FAILED -> Icon(painterResource(R.drawable.ms_warning), null, tint = c.error)
                    JobPhase.NOT_INSTALLED -> Icon(painterResource(R.drawable.ms_info), null, tint = c.onSurfaceVariant)
                    JobPhase.QUEUED -> Text(digits((item.params.index)), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    else -> Text(stringResource(R.string.notif_progress_sub, (item.itemProgress * 100).toInt().coerceIn(0, 100)), style = MaterialTheme.typography.labelSmall, color = c.primary)
                }
            }
        }
    }
}
