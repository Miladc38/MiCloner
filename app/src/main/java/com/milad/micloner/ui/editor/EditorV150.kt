package com.milad.micloner.ui.editor

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.milad.micloner.R
import com.milad.micloner.core.CloneOptions
import com.milad.micloner.ui.components.SetPatternFlow
import com.milad.micloner.ui.components.SetVariablePinFlow
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras

/** Reason a helper-based (stub) option can't be used for this clone, or null. */
@Composable
fun stubBlocked(o: CloneOptions): String? = when {
    android.os.Build.VERSION.SDK_INT < 28 -> stringResource(R.string.chip_android9)
    o.manifestOnly -> stringResource(R.string.chip_manifest_only)
    else -> null
}

/** v1.5.0 privacy rows (#14 #15 #27), shown at the end of the Privacy section. */
@Composable
fun PrivacyV150Rows(o: CloneOptions, set: (CloneOptions) -> Unit) {
    val blocked = stubBlocked(o)
    // v1.7.7: done in the clone's code (any Android version); the helper adds a run-time fallback on Android 9+
    OptRow(R.string.opt_allow_shots, R.string.opt_allow_shots_desc, o.allowScreenshots,
        { set(o.copy(allowScreenshots = it, noScreenshots = if (it) false else o.noScreenshots)) },
        blocked = if (o.manifestOnly) stringResource(R.string.chip_manifest_only) else null)
    OptRow(R.string.opt_hide_recents_preview, R.string.opt_hide_recents_preview_desc, o.hideRecentsPreview,
        { set(o.copy(hideRecentsPreview = it)) }, blocked = blocked)
    OptRow(R.string.opt_no_autofill, R.string.opt_no_autofill_desc, o.noAutofill, { set(o.copy(noAutofill = it)) }, blocked = blocked)
}

/** v1.5.0 #24 incognito row for the Storage section. */
@Composable
fun IncognitoRow(o: CloneOptions, set: (CloneOptions) -> Unit) {
    OptRow(R.string.opt_incognito, R.string.opt_incognito_desc, o.incognito, { set(o.copy(incognito = it, clearCache = if (it) false else o.clearCache)) },
        blocked = stubBlocked(o), warn = stringResource(R.string.opt_incognito_warn).takeIf { o.incognito })
}

/** v1.5.0 Behaviour section: #23 close on screen off (default off), #25 clear notifications on exit. */
@Composable
fun BehaviourSection(o: CloneOptions, set: (CloneOptions) -> Unit) {
    val blocked = stubBlocked(o)
    val dexBlocked = stringResource(R.string.chip_manifest_only).takeIf { o.manifestOnly }
    val changed = o.exitOnScreenOff || o.clearNotifsOnExit || o.makeDebuggable || o.disableVibration ||
        o.disableLogcat || o.muteOnStart || o.startVolume >= 0 || o.disableAudioFocus ||
        o.welcomeMessage.isNotBlank() || o.exitTimerMinutes > 0
    CollapsibleSection("behaviour", stringResource(R.string.sec_behaviour), R.drawable.ms_power_settings_new, changed) {
        OptRow(R.string.opt_exit_screen_off, R.string.opt_exit_screen_off_desc, o.exitOnScreenOff, { set(o.copy(exitOnScreenOff = it)) }, blocked = blocked)
        OptRow(R.string.opt_clear_notifs, R.string.opt_clear_notifs_desc, o.clearNotifsOnExit, { set(o.copy(clearNotifsOnExit = it)) }, blocked = blocked)
        OptRow(R.string.opt_disable_vibration, R.string.opt_disable_vibration_desc, o.disableVibration, { set(o.copy(disableVibration = it)) },
            blocked = dexBlocked,
            warn = stringResource(R.string.opt_disable_vibration_warn).takeIf { o.disableVibration && !o.manifestOnly })
        OptRow(R.string.opt_disable_logcat, R.string.opt_disable_logcat_desc, o.disableLogcat, { set(o.copy(disableLogcat = it)) }, blocked = dexBlocked)
        OptRow(R.string.opt_mute_on_start, R.string.opt_mute_on_start_desc, o.muteOnStart,
            { set(o.copy(muteOnStart = it, startVolume = if (it) -1 else o.startVolume)) }, blocked = blocked)
        androidx.compose.material3.OutlinedTextField(
            value = if (o.startVolume >= 0) o.startVolume.toString() else "",
            onValueChange = { s ->
                val v = s.filter(Char::isDigit).take(3).toIntOrNull()
                set(o.copy(startVolume = v?.coerceIn(0, 100) ?: -1, muteOnStart = false))
            },
            enabled = blocked == null && !o.muteOnStart,
            label = { Text(stringResource(R.string.opt_start_volume)) },
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        OptRow(R.string.opt_disable_audio_focus, R.string.opt_disable_audio_focus_desc, o.disableAudioFocus,
            { set(o.copy(disableAudioFocus = it)) },
            blocked = dexBlocked,
            warn = stringResource(R.string.opt_disable_audio_focus_warn).takeIf { o.disableAudioFocus && !o.manifestOnly })
        androidx.compose.material3.OutlinedTextField(
            value = o.welcomeMessage,
            onValueChange = { set(o.copy(welcomeMessage = it.take(200))) },
            enabled = blocked == null,
            label = { Text(stringResource(R.string.opt_welcome_message)) },
            supportingText = { Text(stringResource(R.string.opt_welcome_message_desc)) },
            placeholder = { Text(stringResource(R.string.opt_welcome_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        androidx.compose.material3.OutlinedTextField(
            value = if (o.exitTimerMinutes > 0) o.exitTimerMinutes.toString() else "",
            onValueChange = { s ->
                val m = s.filter(Char::isDigit).take(4).toIntOrNull() ?: 0
                set(o.copy(exitTimerMinutes = m.coerceIn(0, 1440)))
            },
            enabled = blocked == null,
            label = { Text(stringResource(R.string.opt_exit_timer)) },
            supportingText = { Text(stringResource(R.string.opt_exit_timer_desc)) },
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        OptRow(R.string.opt_make_debuggable, R.string.opt_make_debuggable_desc, o.makeDebuggable, { set(o.copy(makeDebuggable = it)) })
    }
}

/**
 * v1.5.0 #38 in-clone lock + #39 calculator disguise, reworked in v1.6.0: the lock type (none / PIN / pattern) and
 * the calculator disguise are independent, each with its own secret, all stored per clone (hashed with PBKDF2 and
 * baked into this clone's helper), so the clone locks itself even without Mi Cloner.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InAppLockSection(
    o: CloneOptions,
    set: (CloneOptions) -> Unit,
    onUseCalculatorLook: () -> Unit,
    onDisguiseOn: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val blocked = stubBlocked(o)
    // which secret the dialog is choosing: "pin", "pattern", "code" (calculator), or null
    var ask by remember { mutableStateOf<String?>(null) }
    var askThenType by remember { mutableStateOf(false) }
    val active = o.lockActive || o.disguiseActive
    CollapsibleSection("inapplock", stringResource(R.string.ial_title), R.drawable.ms_shield_lock, active,
        summary = listOfNotNull(
            if (o.lockActive) stringResource(if (o.lockType == "pattern") R.string.lk_type_pattern else R.string.ial_pin) else null,
            if (o.disguiseActive) stringResource(R.string.calc_title) else null,
        ).joinToString(" · ").ifEmpty { null }) {
        Text(stringResource(R.string.lk_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        blocked?.let { SmallChip(it) }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.lk_type), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        val types = listOf(Triple("", R.string.ial_off, R.drawable.ms_lock_open), Triple("pin", R.string.ial_pin, R.drawable.ms_password), Triple("pattern", R.string.lk_type_pattern, R.drawable.ms_pattern))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            types.forEachIndexed { i, (v, res, icon) ->
                val sel = if (v.isEmpty()) !o.lockActive else o.lockActive && o.lockType == v
                SegmentedButton(selected = sel, enabled = blocked == null, shape = SegmentedButtonDefaults.itemShape(i, types.size),
                    icon = { Icon(painterResource(icon), null, Modifier.size(18.dp)) },
                    onClick = {
                        when {
                            v.isEmpty() -> set(o.copy(lockType = ""))
                            v == "pin" && o.lockPinHash == null -> { askThenType = true; ask = "pin" }
                            v == "pattern" && o.lockPatternHash == null -> { askThenType = true; ask = "pattern" }
                            else -> set(o.copy(lockType = v))
                        }
                    }) { Text(stringResource(res), maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
        AnimatedVisibility(o.lockActive, enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(top = 10.dp)) {
                val isPattern = o.lockType == "pattern"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ms_check), null, tint = c.tertiary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (isPattern) R.string.lk_pattern_set else R.string.ial_pin_set), style = MaterialTheme.typography.labelLarge, color = c.tertiary)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { askThenType = false; ask = if (isPattern) "pattern" else "pin" }) {
                        Icon(painterResource(if (isPattern) R.drawable.ms_pattern else R.drawable.ms_password), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (isPattern) R.string.lk_pattern_change else R.string.ial_change_pin))
                    }
                }
                // v1.7.5 #12: only on when this phone has a fingerprint / face enrolled
                val ctx = androidx.compose.ui.platform.LocalContext.current
                var bioMissing by remember { mutableStateOf(false) }
                OptRow(R.string.lk_bio, R.string.lk_bio_desc, o.lockBio, { on ->
                    if (on && !com.milad.micloner.core.FollowUp.canUseBiometric(ctx)) bioMissing = true else set(o.copy(lockBio = on))
                })
                if (bioMissing) com.milad.micloner.ui.components.BiometricUnavailableDialog { bioMissing = false }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.ial_after), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val times = listOf(0, 60, 300, 900, 3600)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    times.forEach { t ->
                        val label = when (t) {
                            0 -> stringResource(R.string.ial_every_time)
                            3600 -> stringResource(R.string.ial_hour)
                            else -> stringResource(R.string.ial_min, toLocalDigits(t / 60))
                        }
                        FilterChip(selected = o.lockTimeoutSec == t, onClick = { set(o.copy(lockTimeoutSec = t)) }, label = { Text(label) }, shape = CircleShape)
                    }
                }
                OptRow(R.string.ial_screen_off, null, o.lockOnScreenOff, { set(o.copy(lockOnScreenOff = it)) })
            }
        }

        // ---- #39 calculator disguise (its own code) -------------------------------------------------------
        Spacer(Modifier.height(10.dp))
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = if (o.calcDisguise) c.tertiaryContainer.copy(alpha = 0.55f) else c.surfaceContainer,
            modifier = Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.9f, stiffness = 420f)),
        ) {
            Column(Modifier.padding(14.dp)) {
                OptRow(R.string.calc_title, R.string.lk_calc_desc, o.disguiseActive, { on ->
                    if (on && o.gateCodeHash == null) { askThenType = true; ask = "code" }
                    else { set(o.copy(calcDisguise = on)); if (on) onDisguiseOn() }
                }, blocked = blocked, chip = stringResource(R.string.calc_exclusive).takeIf { o.disguiseActive })
                AnimatedVisibility(o.disguiseActive, enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ms_check), null, tint = c.tertiary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.lk_code_set), style = MaterialTheme.typography.labelLarge, color = c.tertiary)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { askThenType = false; ask = "code" }) {
                                Icon(painterResource(R.drawable.ms_calculate), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.lk_code_change))
                            }
                        }
                        CalculatorPreview(Modifier.width(196.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(if (o.lockActive) R.string.lk_calc_then_lock else R.string.lk_calc_hint), style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(onClick = onUseCalculatorLook, shape = CircleShape) {
                            Icon(painterResource(R.drawable.ms_calculate), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.calc_use_look))
                        }
                    }
                }
            }
        }
    }

    val which = ask
    if (which != null) {
        Dialog(onDismissRequest = { ask = null; askThenType = false }) {
            Surface(shape = RoundedCornerShape(32.dp), color = c.surfaceContainerLow) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    when (which) {
                        "pattern" -> SetPatternFlow { enc ->
                            var n = o.copy(lockPatternHash = CloneOptions.hashClonePattern(enc))
                            if (askThenType || o.lockType == "pattern") n = n.copy(lockType = "pattern")
                            set(n); ask = null; askThenType = false
                        }
                        "code" -> SetVariablePinFlow(
                            title = stringResource(R.string.lk_code_title), confirmTitle = stringResource(R.string.ial_pin_confirm),
                            mismatch = stringResource(R.string.lk_code_mismatch), min = CloneOptions.PIN_MIN, max = CloneOptions.PIN_MAX,
                            subtitle = stringResource(R.string.lk_code_sub),
                        ) { p ->
                            set(o.copy(gateCodeHash = CloneOptions.hashClonePin(p), calcDisguise = true))
                            if (!o.disguiseActive) onDisguiseOn()
                            ask = null; askThenType = false
                        }
                        else -> SetVariablePinFlow(
                            title = stringResource(R.string.ial_pin_title), confirmTitle = stringResource(R.string.ial_pin_confirm),
                            mismatch = stringResource(R.string.lock_pin_mismatch), min = CloneOptions.PIN_MIN, max = CloneOptions.PIN_MAX,
                        ) { p ->
                            var n = o.copy(lockPinHash = CloneOptions.hashClonePin(p))
                            if (askThenType || o.lockType == "pin") n = n.copy(lockType = "pin")
                            set(n); ask = null; askThenType = false
                        }
                    }
                }
            }
        }
    }
}

/** A miniature of the calculator the clone opens with ("۱۲۳۴ =" glowing on the "=" key). */
@Composable
fun CalculatorPreview(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val bg = scheme.surfaceContainerLowest
    val key = scheme.surfaceContainer
    val op = scheme.primaryContainer
    val fn = scheme.secondaryContainer
    val txt = scheme.onSurface
    val glow = rememberInfiniteTransition(label = "glow")
    val pulse by glow.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "p")
    val appear = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 300f)) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier.graphicsLayer { scaleX = appear.value; scaleY = appear.value }
                .clip(RoundedCornerShape(26.dp)).background(bg)
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(26.dp))
                .padding(12.dp),
        ) {
            Text("1234", color = txt, fontSize = 26.sp, fontWeight = FontWeight.Light, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
            Spacer(Modifier.height(6.dp))
            val rows = listOf(listOf("C", "( )", "%", "÷"), listOf("7", "8", "9", "×"), listOf("4", "5", "6", "−"), listOf("1", "2", "3", "+"), listOf("±", "0", ".", "="))
            rows.forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    r.forEach { k ->
                        val isEq = k == "="
                        val col = when {
                            isEq -> scheme.primary
                            k in listOf("÷", "×", "−", "+") -> op
                            k in listOf("C", "( )", "%") -> fn
                            else -> key
                        }
                        val fg = when {
                            isEq -> scheme.onPrimary
                            col == op -> scheme.onPrimaryContainer
                            col == fn -> scheme.onSecondaryContainer
                            else -> txt
                        }
                        Box(
                            Modifier.weight(1f).aspectRatio(1.25f).padding(vertical = 2.5.dp)
                                .graphicsLayer { if (isEq) { val s = 1f + 0.06f * pulse; scaleX = s; scaleY = s } }
                                .clip(RoundedCornerShape(50)).background(col),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(k, color = fg, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Decoy calculator icon (192 px), drawn in the same palette as the disguise. */
fun calculatorIcon(): Bitmap {
    val s = 192
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val cv = android.graphics.Canvas(bmp)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    p.shader = android.graphics.LinearGradient(0f, 0f, s.toFloat(), s.toFloat(), 0xFF2B3140.toInt(), 0xFF12151C.toInt(), android.graphics.Shader.TileMode.CLAMP)
    cv.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
    p.shader = null
    val pad = s * 0.2f; val gap = s * 0.06f
    val cell = (s - pad * 2 - gap) / 2
    val colors = intArrayOf(0xFF3A4152.toInt(), 0xFF14A39A.toInt(), 0xFFF0A43A.toInt(), 0xFF3A4152.toInt())
    val glyphs = arrayOf("+", "−", "×", "=")
    val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE; textAlign = android.graphics.Paint.Align.CENTER
        textSize = cell * 0.62f; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    for (i in 0 until 4) {
        val x = pad + (i % 2) * (cell + gap); val y = pad + (i / 2) * (cell + gap)
        p.color = colors[i]
        cv.drawRoundRect(android.graphics.RectF(x, y, x + cell, y + cell), cell * 0.32f, cell * 0.32f, p)
        val fm = tp.fontMetrics
        cv.drawText(glyphs[i], x + cell / 2, y + cell / 2 - (fm.ascent + fm.descent) / 2, tp)
    }
    return bmp
}

/**
 * v1.7.7 "Remove ads" (research/18): one switch, with the ad networks found in the app's code next to it. The build
 * ends every ad request through the SDK's own failure callback, switches ad screens off, blocks ad hosts inside the
 * clone and collapses ad views; the result line on the progress screen says what was done.
 */
@Composable
fun AdsQuickCard(sourcePackage: String?, sourceApk: String?, o: CloneOptions, set: (CloneOptions) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = MaterialTheme.colorScheme
    val found by androidx.compose.runtime.produceState<List<com.milad.micloner.core.AdScan.Found>?>(null, sourcePackage, sourceApk) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.milad.micloner.core.AdScan.scan(ctx, sourcePackage, sourceApk) }.getOrDefault(emptyList())
        }
    }
    val blocked = o.manifestOnly
    val on = o.removeAds && !blocked
    val tint = if (on) c.tertiary else if (!found.isNullOrEmpty()) LocalMiExtras.current.saffron else c.outline
    Surface(shape = MaterialTheme.shapes.medium, color = c.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).animateContentSize()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (on) R.drawable.ms_verified_user else R.drawable.ms_policy), null, tint = tint, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ads_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        when {
                            blocked -> stringResource(R.string.chip_manifest_only)
                            found == null -> stringResource(R.string.ads_scanning)
                            found!!.isEmpty() -> stringResource(R.string.ads_none)
                            else -> androidx.compose.ui.res.pluralStringResource(R.plurals.ads_found, found!!.size, found!!.size)
                        },
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(checked = on, onCheckedChange = { set(o.copy(removeAds = it)) }, enabled = !blocked)
            }
            val list = found.orEmpty()
            if (list.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { n ->
                        Surface(shape = CircleShape, color = (if (n.iran) LocalMiExtras.current.saffron else c.secondary).copy(alpha = 0.16f)) {
                            Text(n.name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.ads_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

/**
 * v1.5.0 #40 one-tap "Disable trackers": the tracker components found in the original (see
 * [com.milad.micloner.engine.TrackerComponents]) are switched off in the clone's manifest, and the SDKs' own
 * "collection off" flags are set. Push, sign-in and start-up components are never touched.
 */
@Composable
fun TrackersQuickCard(sourcePackage: String?, sourceApk: String?, o: CloneOptions, set: (CloneOptions) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = MaterialTheme.colorScheme
    val scan by androidx.compose.runtime.produceState<com.milad.micloner.core.TrackerScan.Result?>(null, sourcePackage, sourceApk) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.milad.micloner.core.TrackerScan.scan(ctx, sourcePackage, sourceApk) }.getOrNull()
        }
    }
    val hits = remember(scan) { scan?.let { s -> com.milad.micloner.engine.TrackerComponents.find(s.components.map { it.name }) }.orEmpty() }
    val names = remember(hits, scan) {
        (hits.map { it.tracker } + scan?.libraries.orEmpty().filter { it.tracker }.map { it.name }).distinct()
    }
    val allOff = hits.isNotEmpty() && hits.all { it.component in o.disabledComponents }
    var open by remember { mutableStateOf(false) }
    val tint = if (allOff) c.tertiary else if (hits.isNotEmpty()) LocalMiExtras.current.saffron else c.outline
    Surface(shape = MaterialTheme.shapes.medium, color = c.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).animateContentSize()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (allOff) R.drawable.ms_verified_user else R.drawable.ms_policy), null, tint = tint, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.trk_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        when {
                            scan == null -> stringResource(R.string.trk_scanning)
                            hits.isEmpty() && names.isEmpty() -> stringResource(R.string.trk_none)
                            hits.isEmpty() -> stringResource(R.string.trk_code_only, names.size)
                            allOff -> stringResource(R.string.trk_done, hits.size)
                            else -> stringResource(R.string.trk_found, hits.size, names.size)
                        },
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    )
                }
                if (hits.isNotEmpty()) {
                    androidx.compose.material3.Button(
                        onClick = {
                            val comps = hits.map { it.component }.toSet()
                            set(if (allOff) o.copy(disabledComponents = o.disabledComponents - comps)
                                else o.copy(disabledComponents = o.disabledComponents + comps, analyticsOff = true))
                        },
                        shape = CircleShape,
                        colors = if (allOff) androidx.compose.material3.ButtonDefaults.filledTonalButtonColors() else androidx.compose.material3.ButtonDefaults.buttonColors(),
                    ) { Text(stringResource(if (allOff) R.string.trk_restore else R.string.trk_disable)) }
                }
            }
            if (names.isNotEmpty()) {
                TextButton(onClick = { open = !open }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(if (open) R.string.trk_hide_list else R.string.trk_show_list), style = MaterialTheme.typography.labelMedium)
                }
            }
            AnimatedVisibility(open) {
                Column {
                    names.forEach { n ->
                        val comps = hits.filter { it.tracker == n }
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            val off = comps.isNotEmpty() && comps.all { it.component in o.disabledComponents }
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (off) c.tertiary else c.error))
                            Spacer(Modifier.width(10.dp))
                            Text(n, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(if (comps.isEmpty()) stringResource(R.string.trk_code_lib) else stringResource(R.string.lib_components_n, comps.size),
                                style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.trk_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        }
    }
}
