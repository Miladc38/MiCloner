package com.milad.micloner.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.R
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.Notifications
import com.milad.micloner.core.update.SelfUpdater
import com.milad.micloner.ui.components.Markdown
import kotlinx.coroutines.launch

/** v1.4.0: launch check (12 h throttle) + the "update available" dialog. */
@Composable
fun SelfUpdatePrompt(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { runCatching { SelfUpdater.maybeCheckOnLaunch(graph) } }
    val rel by SelfUpdater.prompt.collectAsState()
    val st by SelfUpdater.state.collectAsState()
    val r = rel ?: return
    val busy = st is SelfUpdater.State.Downloading || st is SelfUpdater.State.Installing
    AlertDialog(
        onDismissRequest = { if (!busy) scope.launch { SelfUpdater.later(graph) } },
        icon = { Icon(painterResource(R.drawable.ms_system_update), null) },
        title = { Text(stringResource(R.string.upd_dialog_title, r.version)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.upd_dialog_current, BuildConfigShim.versionName(ctx)) +
                        (if (r.apkSize > 0) " · " + android.text.format.Formatter.formatShortFileSize(ctx, r.apkSize) else ""),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(4.dp))
                Box(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (r.notes.isBlank()) Text(stringResource(R.string.upd_no_notes)) else Markdown(r.notes)
                }
                when (val s = st) {
                    is SelfUpdater.State.Downloading -> {
                        Spacer(Modifier.padding(4.dp))
                        Text(stringResource(R.string.upd_downloading, (s.fraction * 100).toInt()), style = MaterialTheme.typography.labelMedium)
                        LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    is SelfUpdater.State.Installing -> {
                        Spacer(Modifier.padding(4.dp))
                        Text(stringResource(R.string.upd_installing), style = MaterialTheme.typography.labelMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    is SelfUpdater.State.Failed -> {
                        Spacer(Modifier.padding(4.dp))
                        Text(stringResource(R.string.upd_failed, s.reason), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            Button(enabled = !busy && r.apkUrl != null, shape = CircleShape, onClick = {
                if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                } else scope.launch { SelfUpdater.downloadAndInstall(graph, r) }
            }) { Text(stringResource(R.string.upd_download)) }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !busy, onClick = { scope.launch { SelfUpdater.skip(graph, r.tag) } }) { Text(stringResource(R.string.upd_skip)) }
                TextButton(enabled = !busy, onClick = { scope.launch { SelfUpdater.later(graph) } }) { Text(stringResource(R.string.upd_later)) }
            }
        },
    )
}

/**
 * v1.4.0: first-launch card that explains why Mi Cloner wants to post notifications, then asks for
 * POST_NOTIFICATIONS (Android 13+). Shown once; Settings → Notifications offers it again.
 */
@Composable
fun NotificationOnboardingCard(graph: AppGraph, modifier: Modifier = Modifier, force: Boolean = false, onDone: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by graph.settings.settings.collectAsState(initial = null)
    val s = settings ?: return
    val granted = Notifications.canPost(ctx)
    if (!force && (s.notifAsked || granted)) return
    if (force && granted) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Android shows the system dialog at most twice; after that it returns false at once -> open the settings page
        if (!ok && force) openNotifSettings(ctx)
        scope.launch { graph.settings.setNotifAsked(true) }; onDone()
    }
    val c = MaterialTheme.colorScheme
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = c.primaryContainer),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.primary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_notification), null, tint = c.onPrimary, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.notif_onb_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = c.onPrimaryContainer)
            }
            Spacer(Modifier.padding(4.dp))
            Text(stringResource(R.string.notif_onb_body), style = MaterialTheme.typography.bodyMedium, color = c.onPrimaryContainer)
            Spacer(Modifier.padding(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (!force) TextButton(onClick = { scope.launch { graph.settings.setNotifAsked(true) }; onDone() }) { Text(stringResource(R.string.notif_onb_not_now)) }
                Button(shape = CircleShape, onClick = {
                    val perm = Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (Build.VERSION.SDK_INT >= 33 && !perm) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else { openNotifSettings(ctx); scope.launch { graph.settings.setNotifAsked(true) }; onDone() }
                }) { Text(stringResource(R.string.notif_onb_allow)) }
            }
        }
    }
}

private fun openNotifSettings(ctx: android.content.Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
