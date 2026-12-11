package com.milad.micloner.ui.data

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.LockShortcuts
import com.milad.micloner.core.data.DataKind
import com.milad.micloner.core.data.DataPhase
import com.milad.micloner.core.data.ImportPlan
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.theme.LocalMiExtras

/**
 * v1.4.1 #24 — "Create a clone from a data file": pick a `.mcdata`, enter its password, see what it contains and which
 * clone will be made, then build + install the clone and restore the data in one guided run (removed again if the
 * restore fails).
 */
@Composable
fun CreateFromDataScreen(onBack: () -> Unit, onOpenClones: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    val job by graph.data.job.collectAsState()
    val records by graph.clones.clones.collectAsState(emptyList())
    val mine = job?.takeIf { it.kind == DataKind.CREATE_FROM }
    val otherBusy = job?.running == true && mine == null
    var picked by remember { mutableStateOf<Uri?>(null) }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) picked = uri }

    BackHandler(enabled = mine != null && !mine.running) { graph.data.dismiss(); onBack() }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.4f to c.background))) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 32.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), { if (mine?.running != true) graph.data.dismiss(); onBack() })
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.mkd_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            AnimatedContent(
                targetState = when {
                    mine == null -> 0
                    mine.phase == DataPhase.AWAITING_CONFIRM -> 1
                    else -> 2
                },
                transitionSpec = { (fadeIn() + slideInVertically { it / 10 }).togetherWith(fadeOut()) },
                label = "mkd",
            ) { stage ->
                when (stage) {
                    0 -> IntroCard(otherBusy) { openDoc.launch(arrayOf("application/octet-stream", "*/*")) }
                    1 -> mine?.plan?.let { plan ->
                        PlanCard(plan, onCreate = { graph.data.confirmCreate() }, onCancel = { graph.data.cancel(); graph.data.dismiss() })
                    }
                    else -> mine?.let { j ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            DataProgressCard(
                                j,
                                onClose = { graph.data.dismiss(); if (j.phase == DataPhase.DONE) onOpenClones() },
                                onOpen = { graph.data.dismiss(); LockShortcuts.open(context, records.firstOrNull { it.clonePackage == j.clonePackage }, j.clonePackage) },
                            )
                            if (j.phase == DataPhase.FAILED && j.rolledBack != null) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    stringResource(if (j.rolledBack) R.string.mkd_rolled_back else R.string.mkd_not_rolled_back),
                                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    picked?.let { uri ->
        PasswordDialog(confirm = false, onDismiss = { picked = null }) { pw ->
            picked = null
            graph.data.startCreateCheck(uri, pw)
        }
    }
}

@Composable
private fun IntroCard(busy: Boolean, onPick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionCard(null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_restore_page), null, tint = c.onPrimaryContainer, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.mkd_intro), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
            listOf(R.string.mkd_step1, R.string.mkd_step2, R.string.mkd_step3).forEachIndexed { i, s ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                        Text(toLocal(i + 1), style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(s), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = onPick, enabled = !busy, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(painterResource(R.drawable.ms_folder_open), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.mkd_pick))
            }
            if (busy) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.mkd_busy), style = MaterialTheme.typography.bodySmall, color = c.error)
            }
        }
        SectionCard(stringResource(R.string.mkd_safe_title), icon = R.drawable.ms_verified_user) {
            Text(stringResource(R.string.mkd_safe_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun toLocal(n: Int): String = String.format(java.util.Locale.getDefault(), "%d", n)

@Composable
private fun PlanCard(plan: ImportPlan, onCreate: () -> Unit, onCancel: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val cp = plan.create ?: return
    val blocked = plan.blocks.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(color = c.surfaceContainerLow, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(plan.originalPackage, 56.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(plan.sourceLabel, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LtrText(plan.originalPackage)
                    }
                    Icon(painterResource(if (blocked) R.drawable.ms_warning else R.drawable.ms_verified_user), null,
                        tint = if (blocked) c.error else c.tertiary)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.data_plan_verified, String.format(java.util.Locale.getDefault(), "%,d", plan.files), Formatter.formatShortFileSize(context, plan.bytes)),
                    style = MaterialTheme.typography.bodyMedium, color = c.tertiary,
                )
                Spacer(Modifier.height(10.dp))
                Row2(stringResource(R.string.mkd_new_pkg), cp.targetPackage, ltr = true)
                Row2(stringResource(R.string.mkd_pkg_kind), stringResource(if (cp.samePackage) R.string.mkd_pkg_same else R.string.mkd_pkg_new))
                Row2(stringResource(R.string.mkd_options), stringResource(if (cp.source.hasRecord) R.string.mkd_options_file else R.string.mkd_options_default))
                Row2(stringResource(R.string.data_plan_version), plan.sourceVersionName ?: plan.sourceVersionCode.toString())
                if (plan.device.isNotBlank()) Row2(stringResource(R.string.data_plan_device), plan.device + if (plan.sameDevice) " ✓" else "")
                if (plan.createdAt.isNotBlank()) Row2(stringResource(R.string.data_plan_date), plan.createdAt.replace('T', ' ').removeSuffix("Z"), ltr = true)
            }
        }
        plan.blocks.forEach { b ->
            Surface(color = c.errorContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Text(mkdBlockText(b), Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium, color = c.onErrorContainer)
            }
        }
        plan.warnings.forEach { w ->
            Surface(color = LocalMiExtras.current.saffron.copy(alpha = 0.2f), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Text(mkdWarnText(w), Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!blocked) Text(stringResource(R.string.mkd_confirm_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onCancel, shape = CircleShape, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.cancel)) }
            if (!blocked) Button(onClick = onCreate, shape = CircleShape, modifier = Modifier.weight(1.6f).height(52.dp)) {
                Icon(painterResource(R.drawable.ms_restore_page), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.mkd_create), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Row2(k: String, v: String, ltr: Boolean = false) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(k, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(112.dp))
        if (ltr) LtrText(v, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
        else Text(v, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun mkdBlockText(code: String) = stringResource(
    when (code) {
        "original_missing" -> R.string.mkd_block_original
        "older_version" -> R.string.mkd_block_older
        "no_name" -> R.string.mkd_block_no_name
        "needs_android9" -> R.string.data_os_too_old
        "no_space" -> R.string.data_block_no_space
        else -> R.string.data_err_io
    }
)

@Composable
private fun mkdWarnText(code: String) = when (code) {
    "new_package" -> stringResource(R.string.mkd_warn_new_package)
    "no_options" -> stringResource(R.string.mkd_warn_no_options)
    else -> warnText(code)
}
