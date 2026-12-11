package com.milad.micloner.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.milad.micloner.R
import com.milad.micloner.data.AppSettings
import com.milad.micloner.installer.ShizukuBridge
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.StatusPill
import com.milad.micloner.ui.components.SwitchRow
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Settings → Shizuku: status, permission, install method and the HyperOS guide. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShizukuSection(settings: AppSettings) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val status by ShizukuBridge.status.collectAsState()
    var guide by remember { mutableStateOf(ShizukuBridge.isXiaomi) }
    var tick by remember { mutableIntStateOf(0) }
    // Re-check when coming back from the Shizuku app.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { ShizukuBridge.refresh(); tick++ } }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val prefs = remember { context.getSharedPreferences("shizuku", Context.MODE_PRIVATE) }
    var restricted by remember(tick) { mutableStateOf(prefs.getBoolean("shell_restricted", false)) }

    SectionCard(stringResource(R.string.shizuku_section), icon = R.drawable.ms_bolt, trailing = {
        val (txt, bg, fg) = when (status) {
            ShizukuBridge.Status.READY -> Triple(stringResource(R.string.shizuku_status_ready, if (ShizukuBridge.isRoot()) " · root" else ""), c.tertiaryContainer, c.onTertiaryContainer)
            ShizukuBridge.Status.NO_PERMISSION -> Triple(stringResource(R.string.shizuku_status_no_permission), LocalMiExtras.current.saffron.copy(alpha = 0.3f), c.onSurface)
            ShizukuBridge.Status.NOT_RUNNING -> Triple(stringResource(R.string.shizuku_status_not_running), c.surfaceContainerHighest, c.onSurfaceVariant)
            ShizukuBridge.Status.NOT_INSTALLED -> Triple(stringResource(R.string.shizuku_status_not_installed), c.surfaceContainerHighest, c.onSurfaceVariant)
            ShizukuBridge.Status.UNSUPPORTED -> Triple(stringResource(R.string.shizuku_status_unsupported), c.errorContainer, c.onErrorContainer)
        }
        StatusPill(txt, bg, fg)
    }) {
        Text(stringResource(R.string.shizuku_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status) {
                ShizukuBridge.Status.NO_PERMISSION -> Button(onClick = { ShizukuBridge.requestPermission() }, shape = CircleShape) {
                    Icon(painterResource(R.drawable.ms_key), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.shizuku_grant))
                }
                ShizukuBridge.Status.NOT_INSTALLED -> Button(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, shape = CircleShape) {
                    Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.shizuku_get))
                }
                else -> {}
            }
            if (status != ShizukuBridge.Status.NOT_INSTALLED) FilledTonalButton(onClick = { ShizukuBridge.openManager(context) }, shape = CircleShape) {
                Icon(painterResource(R.drawable.ms_open_in_new), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.shizuku_open))
            }
        }
        Spacer(Modifier.height(4.dp))
        // v1.7.5 #12: "Use Shizuku" turns on only when Shizuku can really be used — granted now, or after the
        // permission dialog was answered with Allow; denied / not running leaves it off and says why
        var waitingGrant by remember { mutableStateOf(false) }
        SwitchRow(stringResource(R.string.shizuku_use), stringResource(R.string.shizuku_use_desc), settings.useShizuku, { v ->
            if (!v) { scope.launch { graph.settings.setUseShizuku(false) }; com.milad.micloner.core.FollowUp.log(context, "shizuku", "use=off") }
            else when (com.milad.micloner.installer.ShizukuBridge.status.value) {
                ShizukuBridge.Status.READY -> { scope.launch { graph.settings.setUseShizuku(true) }; com.milad.micloner.core.FollowUp.log(context, "shizuku", "use=on applied") }
                ShizukuBridge.Status.NO_PERMISSION -> {
                    waitingGrant = true
                    scope.launch {
                        val granted = kotlinx.coroutines.withTimeoutOrNull(120_000) { ShizukuBridge.permissionResults.first() } == true
                        waitingGrant = false
                        if (granted) graph.settings.setUseShizuku(true)
                        else android.widget.Toast.makeText(context, R.string.fu_shizuku_denied, android.widget.Toast.LENGTH_LONG).show()
                        com.milad.micloner.core.FollowUp.log(context, "shizuku", if (granted) "use=on applied (permission granted)" else "use=on reverted (permission not granted)")
                    }
                    ShizukuBridge.requestPermission()
                }
                else -> {
                    android.widget.Toast.makeText(context, R.string.fu_shizuku_not_running, android.widget.Toast.LENGTH_LONG).show()
                    com.milad.micloner.core.FollowUp.log(context, "shizuku", "use=on reverted (Shizuku not running)")
                }
            }
        }, R.drawable.ms_bolt, enabled = !waitingGrant)
        AnimatedVisibility(settings.useShizuku, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.shizuku_mode), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val modes = listOf("auto" to R.string.shizuku_mode_auto, "shell" to R.string.shizuku_mode_shell, "approve" to R.string.shizuku_mode_approve)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (m, res) ->
                        SegmentedButton(
                            selected = settings.shizukuMode == m,
                            onClick = { scope.launch { graph.settings.setShizukuMode(m) } },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        ) { Text(stringResource(res), maxLines = 1) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.shizuku_mode_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                if (restricted && settings.shizukuMode == "auto") {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = LocalMiExtras.current.saffron.copy(alpha = 0.2f), shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                            prefs.edit().putBoolean("shell_restricted", false).apply(); restricted = false
                        },
                    ) { Text(stringResource(R.string.shizuku_reset_restricted), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        // ---- v1.5.0 #89 root channel (libsu) ---------------------------------------------------------
        Spacer(Modifier.height(4.dp))
        val rootOn by graph.v150.root.collectAsState()
        val rootGranted by com.milad.micloner.installer.Privileged.rootGranted.collectAsState()
        // v1.7.5 #12: root turns on only after su answered with a root shell; denied leaves it off
        var askingRoot by remember { mutableStateOf(false) }
        SwitchRow(stringResource(R.string.root_use), stringResource(R.string.root_use_desc), rootOn, { v ->
            if (!v) { graph.v150.setRoot(false); com.milad.micloner.installer.Privileged.setRootEnabled(false); com.milad.micloner.core.FollowUp.log(context, "root", "use=off") }
            else if (!askingRoot) {
                askingRoot = true
                scope.launch {
                    val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.milad.micloner.installer.Privileged.requestRootBlocking() }
                    askingRoot = false
                    if (ok) { graph.v150.setRoot(true); com.milad.micloner.installer.Privileged.setRootEnabled(true) }
                    else android.widget.Toast.makeText(context, R.string.fu_root_denied, android.widget.Toast.LENGTH_LONG).show()
                    com.milad.micloner.core.FollowUp.log(context, "root", if (ok) "use=on applied (root granted)" else "use=on reverted (root not granted)")
                }
            }
        }, R.drawable.ms_developer_mode, enabled = !askingRoot)
        AnimatedVisibility(rootOn, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.padding(start = 48.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(stringResource(if (rootGranted) R.string.root_granted else R.string.root_waiting),
                    if (rootGranted) c.tertiaryContainer else LocalMiExtras.current.saffron.copy(alpha = 0.3f),
                    if (rootGranted) c.onTertiaryContainer else c.onSurface)
                if (!rootGranted) androidx.compose.material3.TextButton(onClick = { com.milad.micloner.installer.Privileged.refreshRoot() }) { Text(stringResource(R.string.root_retry)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        // HyperOS / MIUI guide (expanded by default on Xiaomi phones).
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { guide = !guide }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ms_usb), null, tint = c.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.shizuku_hyperos_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(painterResource(if (guide) R.drawable.ms_arrow_up else R.drawable.ms_arrow_down), null, tint = c.onSurfaceVariant)
        }
        AnimatedVisibility(guide, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.shizuku_hyperos_1, R.string.shizuku_hyperos_2, R.string.shizuku_hyperos_3, R.string.shizuku_hyperos_4, R.string.shizuku_hyperos_5)
                    .forEachIndexed { i, res ->
                        Row {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                                Text(String.format(java.util.Locale.getDefault(), "%d", i + 1), style = MaterialTheme.typography.labelMedium, color = c.onPrimaryContainer)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                        }
                    }
                FilledTonalButton(onClick = {
                    runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, shape = CircleShape) {
                    Icon(painterResource(R.drawable.ms_settings), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.shizuku_dev_options))
                }
            }
        }
    }
}
