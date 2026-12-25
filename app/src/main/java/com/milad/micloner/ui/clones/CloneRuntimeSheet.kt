package com.milad.micloner.ui.clones

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.core.DiagnosticsLog
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.core.data.HelperClient
import com.milad.micloner.core.data.HelperState
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.editor.LocationPickerDialog
import com.milad.micloner.ui.editor.formatCoord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * v2.8.0 #26: Live CloneRt overlay sheet. Writes `no_backup/micloner/rt_overlay.properties` inside the clone
 * through its helper so Fake Location, User-Agent, Android ID, Battery, Operator, and Clock offset update
 * without rebuilding the APK. Only affects hooks that were baked into the clone at build time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloneRuntimeSheet(record: CloneRecord, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    val initial = remember(record) { CloneOptions.fromJson(record.optionsJson) ?: CloneOptions() }

    var fakeLat by remember { mutableDoubleStateOf(initial.fakeLat) }
    var fakeLng by remember { mutableDoubleStateOf(initial.fakeLng) }
    var locOn by remember { mutableStateOf(initial.fakeLocation) }
    var showMap by remember { mutableStateOf(false) }

    var userAgent by remember { mutableStateOf(initial.userAgent) }
    var androidId by remember { mutableStateOf("") }
    var batLevel by remember { mutableStateOf(initial.fakeBatteryLevel.toString()) }
    var batCharging by remember { mutableStateOf(initial.fakeBatteryCharging) }
    var batTemp by remember { mutableStateOf(initial.fakeBatteryTemp.toString()) }
    var opMcc by remember { mutableStateOf(initial.fakeOpMcc) }
    var opMnc by remember { mutableStateOf(initial.fakeOpMnc) }
    var opName by remember { mutableStateOf(initial.fakeOpName) }
    var opCountry by remember { mutableStateOf(initial.fakeOpCountry) }
    var timeOffset by remember { mutableStateOf(initial.fakeTimeOffsetHours.toString()) }
    var timeFreeze by remember { mutableStateOf(initial.fakeTimeFreeze) }
    var busy by remember { mutableStateOf(false) }

    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = c.surfaceContainerLow) {
        Column(
            Modifier.navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.rt_live_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.rt_live_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)

            // Fake Location picker
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.opt_fake_location), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (locOn) "${formatCoord(fakeLat)}, ${formatCoord(fakeLng)}" else stringResource(R.string.opt_fake_location_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (locOn) c.primary else c.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = { showMap = true }, shape = CircleShape) {
                    Text(stringResource(R.string.rt_pick_location))
                }
            }

            OutlinedTextField(
                value = userAgent,
                onValueChange = { userAgent = it },
                label = { Text(stringResource(R.string.opt_user_agent)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            )
            OutlinedTextField(
                value = androidId,
                onValueChange = { androidId = it.filter { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' }.take(16) },
                label = { Text(stringResource(R.string.rt_android_id)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            )

            // Battery
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = batLevel,
                    onValueChange = { batLevel = it.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(R.string.opt_bat_level)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = batTemp,
                    onValueChange = { batTemp = it.filter { ch -> ch.isDigit() || ch == '-' }.take(3) },
                    label = { Text(stringResource(R.string.opt_bat_temp)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = batCharging,
                    onClick = { batCharging = !batCharging },
                    label = { Text(stringResource(R.string.opt_bat_charging)) },
                    shape = CircleShape,
                )
            }

            // Operator
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = opMcc,
                    onValueChange = { opMcc = it.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(R.string.opt_op_mcc)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = opMnc,
                    onValueChange = { opMnc = it.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(R.string.opt_op_mnc)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = opCountry,
                    onValueChange = { opCountry = it.filter(Char::isLetter).take(2).lowercase(Locale.US) },
                    label = { Text(stringResource(R.string.opt_op_country)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = opName,
                onValueChange = { opName = it },
                label = { Text(stringResource(R.string.opt_op_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // Time offset
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = timeOffset,
                    onValueChange = { timeOffset = it.filter { ch -> ch.isDigit() || ch == '-' }.take(6) },
                    label = { Text(stringResource(R.string.opt_time_offset_h)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = timeFreeze,
                    onClick = { timeFreeze = !timeFreeze },
                    label = { Text(stringResource(R.string.opt_time_freeze)) },
                    shape = CircleShape,
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (HelperClient.state(context, record.clonePackage) != HelperState.READY) false
                                    else HelperClient(context, record.clonePackage).use { it.rtClear().getBoolean("ok", false) }
                                }.getOrDefault(false)
                            }
                            busy = false
                            Toast.makeText(context, if (ok) R.string.rt_live_cleared else R.string.rt_live_no_helper, Toast.LENGTH_LONG).show()
                            if (ok) {
                                DiagnosticsLog.event(context, "rt", "${record.clonePackage} overlay cleared")
                                onDismiss()
                            }
                        }
                    },
                ) { Text(stringResource(R.string.rt_live_reset)) }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = !busy,
                    shape = CircleShape,
                    onClick = {
                        val lv = batLevel.toIntOrNull()?.coerceIn(0, 100) ?: initial.fakeBatteryLevel
                        val tm = batTemp.toIntOrNull()?.coerceIn(-20, 80) ?: initial.fakeBatteryTemp
                        val offH = timeOffset.toIntOrNull() ?: 0
                        val props = buildMap<String, String> {
                            if (locOn) {
                                put("loc.lat", String.format(Locale.US, "%.6f", fakeLat))
                                put("loc.lng", String.format(Locale.US, "%.6f", fakeLng))
                            }
                            if (userAgent.isNotBlank()) put("net.userAgent", userAgent.replace('\r', ' ').replace('\n', ' ').trim())
                            if (androidId.length == 16) put("id.android", androidId.lowercase(Locale.US))
                            if (initial.fakeBattery) {
                                put("bat.level", lv.toString())
                                put("bat.charging", if (batCharging) "1" else "0")
                                put("bat.temp", tm.toString())
                            }
                            if (initial.fakeOperator) {
                                put("op.mcc", opMcc.trim().ifEmpty { "310" })
                                put("op.mnc", opMnc.trim().ifEmpty { "260" })
                                put("op.name", opName.trim().ifEmpty { "Carrier" })
                                put("op.country", opCountry.trim().lowercase(Locale.US).ifEmpty { "us" })
                            }
                            if (initial.fakeTime) {
                                put("time.offsetMs", (offH.toLong() * 3600_000L).toString())
                                put("time.freeze", if (timeFreeze) "1" else "0")
                            }
                        }
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (HelperClient.state(context, record.clonePackage) != HelperState.READY) false
                                    else HelperClient(context, record.clonePackage).use { it.rtSet(props).getBoolean("ok", false) }
                                }.getOrDefault(false)
                            }
                            busy = false
                            if (ok) {
                                val updated = initial.copy(
                                    fakeLocation = locOn, fakeLat = fakeLat, fakeLng = fakeLng,
                                    userAgent = userAgent.trim(),
                                    fakeBatteryLevel = lv, fakeBatteryCharging = batCharging, fakeBatteryTemp = tm,
                                    fakeOpMcc = opMcc.trim(), fakeOpMnc = opMnc.trim(), fakeOpName = opName.trim(), fakeOpCountry = opCountry.trim(),
                                    fakeTimeOffsetHours = offH, fakeTimeFreeze = timeFreeze,
                                )
                                graph.clones.update(record.clonePackage) { it.copy(optionsJson = updated.toJson()) }
                                DiagnosticsLog.event(context, "rt", "${record.clonePackage} overlay applied (${props.keys.joinToString()})")
                                Toast.makeText(context, R.string.rt_live_saved, Toast.LENGTH_LONG).show()
                                onDismiss()
                            } else {
                                Toast.makeText(context, R.string.rt_live_no_helper, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                ) {
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.rt_live_save))
                }
            }
        }
    }

    if (showMap) {
        LocationPickerDialog(
            current = if (locOn) (fakeLat to fakeLng) else null,
            onDismiss = { showMap = false },
            onOk = { picked ->
                showMap = false
                if (picked == null) locOn = false
                else { locOn = true; fakeLat = picked.first; fakeLng = picked.second }
            },
        )
    }
}
