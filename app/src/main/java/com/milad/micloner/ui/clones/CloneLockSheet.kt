package com.milad.micloner.ui.clones

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.milad.micloner.R
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.core.DiagnosticsLog
import com.milad.micloner.core.data.HelperClient
import com.milad.micloner.core.data.HelperState
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.SetPatternFlow
import com.milad.micloner.ui.components.SetVariablePinFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v1.7.1 #3: lock settings of an installed clone. PIN / pattern on, off or changed goes straight into the clone through
 * its helper (no rebuild; the clone picks it up at its next start). When the clone's helper can't take it (older
 * build) or for the calculator disguise, which changes the launcher entry, the editor opens with the new settings for
 * a quick rebuild that keeps the data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloneLockSheet(record: CloneRecord, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val ui = LocalCloneUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var opts by remember(record) { mutableStateOf(CloneOptions.fromJson(record.optionsJson) ?: CloneOptions()) }
    var ask by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // v1.7.5 #12: what the clone can really do now. "Fingerprint or face too" needs USE_BIOMETRIC in the clone's
    // manifest; without it the switch shows off, whatever was saved before.
    val bioDeclared = remember(record) { com.milad.micloner.core.FollowUp.cloneDeclares(context, record.clonePackage, "android.permission.USE_BIOMETRIC") }
    var needsRebuild by remember { mutableStateOf<Pair<CloneOptions, String>?>(null) }
    var bioUnavailable by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(record.clonePackage) {
        // 1.7.4 could save "biometric on" without the rebuild it needs: show and keep the real state
        if (opts.lockBio && !bioDeclared) {
            val fixed = opts.copy(lockBio = false)
            graph.clones.update(record.clonePackage) { it.copy(optionsJson = fixed.toJson()) }
            opts = fixed
            DiagnosticsLog.event(context, "lock", "${record.clonePackage} biometric reverted (saved without the rebuild it needs)")
        }
    }

    fun props(o: CloneOptions): Map<String, String> = buildMap {
        put("lock.type", if (o.lockActive) o.lockType else "")
        if (o.lockActive && o.lockType == "pin") put("lock.pin", o.lockPinHash!!)
        if (o.lockActive && o.lockType == "pattern") put("lock.pattern", o.lockPatternHash!!)
        if (o.lockActive && o.lockBio) put("lock.bio", "1")
        put("lock.timeoutSec", o.lockTimeoutSec.coerceAtLeast(0).toString())
        if (o.lockOnScreenOff) put("lock.onScreenOff", "1")
    }

    /**
     * Opens the editor with [o] as a draft. Nothing is saved here: the clone's record (and this sheet) change only when
     * that rebuild is installed; Back in the editor leaves everything as it is.
     */
    fun rebuild(o: CloneOptions, what: String?) {
        scope.launch {
            val fresh = graph.clones.snapshot().firstOrNull { it.clonePackage == record.clonePackage } ?: record
            what?.let { com.milad.micloner.core.FollowUpPending.expect(context, record.clonePackage, it) }
            Toast.makeText(context, R.string.lks_rebuild_note, Toast.LENGTH_LONG).show()
            onDismiss(); ui.edit(fresh.copy(optionsJson = o.toJson()))
        }
    }

    fun describe(o: CloneOptions): String = when {
        o.lockBio != opts.lockBio -> "biometric=" + (if (o.lockBio) "on" else "off")
        else -> "lock=" + (if (o.lockActive) o.lockType else "off")
    }

    fun apply(o: CloneOptions) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (HelperClient.state(context, record.clonePackage) != HelperState.READY) false
                    else HelperClient(context, record.clonePackage).use { h -> h.lockSet(props(o)).getBoolean("ok", false) }
                }.getOrDefault(false)
            }
            busy = false
            if (ok) {
                graph.clones.update(record.clonePackage) { it.copy(optionsJson = o.toJson()) }
                DiagnosticsLog.event(context, "lock", "${record.clonePackage} ${describe(o)} applied via helper")
                opts = o
                Toast.makeText(context, R.string.lks_saved, Toast.LENGTH_SHORT).show()
            } else {
                // the switch / choice stays as it was; the user decides whether to rebuild
                DiagnosticsLog.event(context, "lock", "${record.clonePackage} ${describe(o)} not applied (helper unavailable), asking for a rebuild")
                needsRebuild = o to describe(o)
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 24.dp).animateContentSize(spring(stiffness = 500f))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(record.clonePackage, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.lks_title), style = MaterialTheme.typography.titleLarge)
                    Text(record.label, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.lk_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Surface(color = c.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        when {
                            !opts.lockActive -> stringResource(R.string.lks_state_off)
                            opts.lockType == "pattern" -> stringResource(R.string.lk_pattern_set)
                            else -> stringResource(R.string.ial_pin_set)
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { ask = "pin" }, enabled = !busy, shape = CircleShape) {
                            Icon(painterResource(R.drawable.ms_lock), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ial_pin), maxLines = 1)
                        }
                        FilledTonalButton(onClick = { ask = "pattern" }, enabled = !busy, shape = CircleShape) {
                            Text(stringResource(R.string.lk_type_pattern), maxLines = 1)
                        }
                        if (opts.lockActive) OutlinedButton(onClick = { apply(opts.copy(lockType = "")) }, enabled = !busy, shape = CircleShape) {
                            Text(stringResource(R.string.lks_off), maxLines = 1)
                        }
                    }
                    if (opts.lockActive) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.lk_bio), style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(R.string.lk_bio_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                            }
                            // fingerprint needs USE_BIOMETRIC in the manifest, so turning it on rebuilds unless it is there
                            // v1.7.5 #12: commits only after the step it needs succeeded (enrolled biometric, then the helper
                            // or an installed rebuild); Back / Cancel / failure leave it off
                            Switch(checked = opts.lockBio && bioDeclared, enabled = !busy, onCheckedChange = { on ->
                                val n = opts.copy(lockBio = on)
                                when {
                                    on && !com.milad.micloner.core.FollowUp.canUseBiometric(context) -> {
                                        DiagnosticsLog.event(context, "lock", "${record.clonePackage} biometric not turned on (no fingerprint or face enrolled)")
                                        bioUnavailable = true
                                    }
                                    on && !bioDeclared -> needsRebuild = n to "biometric=on"
                                    else -> apply(n)
                                }
                            })
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Surface(color = c.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.lks_calc), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.lks_calc_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    TextButton(onClick = { rebuild(opts, null) }) { Text(stringResource(R.string.action_edit), maxLines = 1) }
                }
            }
        }
    }

    needsRebuild?.let { (o, what) ->
        com.milad.micloner.ui.components.NeedsRebuildDialog(
            title = stringResource(R.string.fu_rebuild_title),
            body = stringResource(if (what.startsWith("biometric")) R.string.fu_rebuild_bio_body else R.string.fu_rebuild_lock_body),
            onDismiss = {
                if (needsRebuild != null) DiagnosticsLog.event(context, "lock", "${record.clonePackage} $what reverted (cancelled)")
                needsRebuild = null
            },
            onContinue = { needsRebuild = null; rebuild(o, what) },
        )
    }
    if (bioUnavailable) com.milad.micloner.ui.components.BiometricUnavailableDialog { bioUnavailable = false }

    ask?.let { which ->
        Dialog(onDismissRequest = { ask = null }) {
            Surface(shape = RoundedCornerShape(32.dp), color = c.surfaceContainerLow) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (which == "pattern") SetPatternFlow { enc ->
                        ask = null
                        apply(opts.copy(lockType = "pattern", lockPatternHash = CloneOptions.hashClonePattern(enc)))
                    } else SetVariablePinFlow(
                        title = stringResource(R.string.ial_pin_title), confirmTitle = stringResource(R.string.ial_pin_confirm),
                        mismatch = stringResource(R.string.lock_pin_mismatch), min = CloneOptions.PIN_MIN, max = CloneOptions.PIN_MAX,
                    ) { p ->
                        ask = null
                        apply(opts.copy(lockType = "pin", lockPinHash = CloneOptions.hashClonePin(p)))
                    }
                }
            }
        }
    }
}
