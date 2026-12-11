package com.milad.micloner.ui.clones

import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.micloner.R
import com.milad.micloner.core.CloneUsage
import com.milad.micloner.core.PrivacyReport
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.AppOpsHistory
import com.milad.micloner.installer.Privileged
import com.milad.micloner.installer.ShizukuShell
import com.milad.micloner.ui.LocalCloneUi
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** v1.5.0 #41 #49 #42 — one sheet per clone: privacy report card, usage & storage, permission timeline. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloneInsightsSheet(r: CloneRecord, startTab: Int = 0, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var tab by remember { mutableIntStateOf(startTab) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().heightIn(min = 520.dp).navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(r.clonePackage, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.ins_title), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            PillTabs(listOf(R.string.ins_tab_privacy to R.drawable.ms_privacy_tip, R.string.ins_tab_usage to R.drawable.ms_data_usage,
                R.string.ins_tab_perms to R.drawable.ms_timeline), tab) { tab = it }
            Spacer(Modifier.height(8.dp))
            AnimatedContent(tab, transitionSpec = { fadeIn(spring(stiffness = 600f)).togetherWith(fadeOut(spring(stiffness = 1200f))) }, label = "ins") { t ->
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    when (t) {
                        0 -> PrivacyTab(r, onDismiss)
                        1 -> UsageTab(r)
                        else -> PermsTab(r)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** Segmented pill tabs with a sliding indicator (spring). */
@Composable
fun PillTabs(items: List<Pair<Int, Int>>, selected: Int, onSelect: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(46.dp).clip(CircleShape).background(c.surfaceContainerHighest)) {
        val w = maxWidth / items.size
        val x by animateDpAsState(w * selected, spring(dampingRatio = 0.72f, stiffness = 520f), label = "x")
        Box(Modifier.offset(x = x).width(w).fillMaxHeight().padding(4.dp).clip(CircleShape).background(c.primary))
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            items.forEachIndexed { i, (label, icon) ->
                val sel = i == selected
                val fg = if (sel) c.onPrimary else c.onSurfaceVariant
                Row(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { onSelect(i) }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(label), color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

// =================================================================================================== privacy (#41)

@Composable
private fun gradeColor(grade: String): Color = when (grade) {
    "A" -> Brand.Firouzeh
    "B" -> Color(0xFF4F8DF5)
    "C" -> LocalMiExtras.current.saffron
    "D" -> Color(0xFFE8833A)
    else -> MaterialTheme.colorScheme.error
}

@Composable
private fun PrivacyTab(r: CloneRecord, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val ui = LocalCloneUi.current
    val rep by produceState<PrivacyReport.Report?>(null, r) { value = withContext(Dispatchers.IO) { runCatching { PrivacyReport.build(ctx, r) }.getOrNull() } }
    val report = rep
    if (report == null) {
        Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        return
    }
    val col = gradeColor(report.grade)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        ScoreRing(report.score, report.grade, col)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(when (report.grade) { "A" -> R.string.pr_grade_a; "B" -> R.string.pr_grade_b; "C" -> R.string.pr_grade_c; else -> R.string.pr_grade_d }),
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(stringResource(R.string.pr_counts, report.dangerousGranted.size, report.dangerousRequested.size, report.trackersActive.size, report.exported),
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    Spacer(Modifier.height(18.dp))
    val warn = report.findings.filter { it.kind == PrivacyReport.Kind.WARN }
    val good = report.findings.filter { it.kind == PrivacyReport.Kind.GOOD }
    if (warn.isNotEmpty()) {
        Text(stringResource(R.string.pr_worth_a_look), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        warn.forEachIndexed { i, f -> FindingRow(f, i) }
        Spacer(Modifier.height(14.dp))
    }
    if (good.isNotEmpty()) {
        Text(stringResource(R.string.pr_protecting), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        good.forEachIndexed { i, f -> FindingRow(f, i + warn.size) }
    }
    Spacer(Modifier.height(16.dp))
    Button(onClick = { onDismiss(); ui.edit(r) }, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Icon(painterResource(R.drawable.ms_tune), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.pr_improve))
    }
}

/** Animated arc gauge: sweeps to the score with a spring, grade letter pops in. */
@Composable
fun ScoreRing(score: Int, grade: String, color: Color, size: androidx.compose.ui.unit.Dp = 168.dp) {
    val c = MaterialTheme.colorScheme
    val sweep = remember { Animatable(0f) }
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(score) {
        sweep.animateTo(score / 100f, spring(dampingRatio = 0.75f, stiffness = 60f))
    }
    LaunchedEffect(grade) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
            val stroke = this.size.minDimension * 0.085f
            val inset = stroke / 2 + 4f
            val arcSize = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(c.surfaceContainerHighest, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            rotate(0f) {
                drawArc(
                    Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color, color)),
                    135f, 270f * sweep.value, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            // soft glow dot at the arc head
            val a = Math.toRadians((135f + 270f * sweep.value).toDouble())
            val rr = arcSize.width / 2
            val cx = this.size.width / 2 + (rr * kotlin.math.cos(a)).toFloat()
            val cy = this.size.height / 2 + (rr * kotlin.math.sin(a)).toFloat()
            drawCircle(color.copy(alpha = 0.25f), stroke * 1.1f, Offset(cx, cy))
            drawCircle(Color.White, stroke * 0.28f, Offset(cx, cy))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(grade, fontSize = 56.sp, fontWeight = FontWeight.ExtraBold, color = color, modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value })
            Text(String.format(java.util.Locale.getDefault(), "%d/100", (sweep.value * 100).toInt()), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun FindingRow(f: PrivacyReport.Finding, index: Int) {
    val c = MaterialTheme.colorScheme
    val good = f.kind == PrivacyReport.Kind.GOOD
    val tint = if (good) c.tertiary else LocalMiExtras.current.saffron
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(40L * index.coerceAtMost(12)); appear.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 420f)) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).graphicsLayer { alpha = appear.value; translationY = (1 - appear.value) * 24f }
            .clip(RoundedCornerShape(18.dp)).background(c.surfaceContainer).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(f.icon), null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(f.title), style = MaterialTheme.typography.bodyMedium)
            f.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
        Icon(painterResource(if (good) R.drawable.ms_check else R.drawable.ms_warning), null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

// =================================================================================================== usage (#49)

@Composable
private fun UsageTab(r: CloneRecord) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    // v1.7.5 #12: re-checked on return from Android's usage-access page
    val resume = rememberResumeTick()
    val access by produceState(CloneUsage.hasUsageAccess(ctx), tick, resume) { value = CloneUsage.hasUsageAccess(ctx) }
    val storage by produceState<CloneUsage.Storage?>(null, r, tick, access) { value = withContext(Dispatchers.IO) { CloneUsage.storage(ctx, r.clonePackage) } }
    val usage by produceState<CloneUsage.Usage?>(null, r, tick, access) { value = withContext(Dispatchers.IO) { CloneUsage.usage(ctx, r.clonePackage) } }
    var confirm by remember { mutableStateOf(false) }

    if (!access) {
        Surface(shape = RoundedCornerShape(24.dp), color = c.primaryContainer.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ms_insights), null, tint = c.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.us_access_title), style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.us_access_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (Privileged.ready) Button(onClick = {
                        scope.launch { val ok = withContext(Dispatchers.IO) { CloneUsage.grantUsageAccess(ctx) }; if (ok) tick++ else Toast.makeText(ctx, R.string.us_grant_failed, Toast.LENGTH_SHORT).show() }
                    }, shape = CircleShape) { Text(stringResource(R.string.us_grant_shizuku)) }
                    FilledTonalButton(onClick = {
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }, shape = CircleShape) { Text(stringResource(R.string.us_open_settings)) }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    // ---- storage -----------------------------------------------------------------------------------------
    Text(stringResource(R.string.us_storage), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    val s = storage
    if (s == null) Text(stringResource(R.string.us_storage_unknown), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    else {
        val total = (s.appBytes + s.dataBytes + s.cacheBytes).coerceAtLeast(1)
        val parts = listOf(Triple(R.string.us_app, s.appBytes, c.primary), Triple(R.string.us_data, s.dataBytes, Brand.Firouzeh), Triple(R.string.us_cache, s.cacheBytes, LocalMiExtras.current.saffron))
        val grow = remember(s) { Animatable(0f) }
        LaunchedEffect(s) { grow.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
        Row(Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).background(c.surfaceContainerHighest)) {
            parts.forEach { (_, b, col) ->
                val w = (b.toFloat() / total) * grow.value
                if (w > 0.002f) Box(Modifier.weight(w).fillMaxHeight().background(col))
            }
            val rest = 1f - grow.value
            if (rest > 0.002f) Spacer(Modifier.weight(rest))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            parts.forEach { (label, b, col) ->
                Surface(shape = RoundedCornerShape(18.dp), color = c.surfaceContainer, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(col)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                        }
                        Text(Formatter.formatShortFileSize(ctx, b), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = { confirm = true }, shape = CircleShape, enabled = s.cacheBytes > 0 || s.fromHelper.not(),
            modifier = Modifier.fillMaxWidth()) {
            Icon(painterResource(R.drawable.ms_cleaning_services), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.us_clear_cache))
        }
    }

    // ---- screen time -------------------------------------------------------------------------------------
    Spacer(Modifier.height(18.dp))
    Text(stringResource(R.string.us_screen_time), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    val u = usage
    if (u == null) Text(stringResource(if (access) R.string.us_loading else R.string.us_needs_access), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    else {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(fmtDuration(u.last7Ms), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.us_last7), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
        }
        Text(if (u.lastUsed > 0) stringResource(R.string.us_last_used, DateUtils.getRelativeTimeSpanString(u.lastUsed).toString()) else stringResource(R.string.us_never),
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        WeekBars(u)
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(painterResource(R.drawable.ms_cleaning_services), null) },
            title = { Text(stringResource(R.string.us_clear_q, r.label)) },
            text = { Text(stringResource(R.string.us_clear_body, s?.let { Formatter.formatShortFileSize(ctx, it.cacheBytes) } ?: "")) },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    scope.launch {
                        val freed = withContext(Dispatchers.IO) { CloneUsage.clearCache(ctx, r.clonePackage) }
                        when {
                            freed == null -> {
                                Toast.makeText(ctx, R.string.us_clear_manual, Toast.LENGTH_LONG).show()
                                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${r.clonePackage}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                            freed >= 0 -> Toast.makeText(ctx, ctx.getString(R.string.us_cleared_n, Formatter.formatShortFileSize(ctx, freed)), Toast.LENGTH_SHORT).show()
                            else -> Toast.makeText(ctx, R.string.us_cleared, Toast.LENGTH_SHORT).show()
                        }
                        tick++
                    }
                }, shape = CircleShape, colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) { Text(stringResource(R.string.us_clear_yes)) }
            },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun fmtDuration(ms: Long): String {
    val m = ms / 60_000
    return if (m >= 60) stringResource(R.string.us_hm, (m / 60).toInt(), (m % 60).toInt()) else stringResource(R.string.us_m, m.toInt())
}

@Composable
private fun WeekBars(u: CloneUsage.Usage) {
    val c = MaterialTheme.colorScheme
    val max = (u.daily.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val fmt = remember { java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()) }
    Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        u.daily.forEachIndexed { i, v ->
            val h = remember { Animatable(0f) }
            LaunchedEffect(v) { kotlinx.coroutines.delay(50L * i); h.animateTo(v.toFloat() / max, spring(dampingRatio = 0.6f, stiffness = 220f)) }
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(h.value.coerceIn(0.02f, 1f)).clip(RoundedCornerShape(10.dp))
                        .background(Brush.verticalGradient(listOf(Brand.Firouzeh, c.primary))))
                }
                Spacer(Modifier.height(4.dp))
                Text(fmt.format(java.util.Date(u.dayStarts[i])), style = MaterialTheme.typography.labelSmall, color = if (i == 6) c.primary else c.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

// =================================================================================================== permissions (#42)

private val OP_ICONS = mapOf(
    "camera" to R.drawable.ms_photo_camera, "mic" to R.drawable.ms_mic, "location" to R.drawable.ms_location_on,
    "contacts" to R.drawable.ms_contacts, "calendar" to R.drawable.ms_calendar_month, "phone" to R.drawable.ms_call,
    "sms" to R.drawable.ms_sms, "clipboard" to R.drawable.ms_content_copy, "storage" to R.drawable.ms_perm_media,
    "sensors" to R.drawable.ms_sensors, "nearby" to R.drawable.ms_bluetooth, "notifications" to R.drawable.ms_notifications,
    "overlay" to R.drawable.ms_select_window, "other" to R.drawable.ms_tune,
)
private val OP_LABELS = mapOf(
    "camera" to R.string.op_camera, "mic" to R.string.op_mic, "location" to R.string.op_location, "contacts" to R.string.op_contacts,
    "calendar" to R.string.op_calendar, "phone" to R.string.op_phone, "sms" to R.string.op_sms, "clipboard" to R.string.op_clipboard,
    "storage" to R.string.op_storage, "sensors" to R.string.op_sensors, "nearby" to R.string.op_nearby,
    "notifications" to R.string.op_notifications, "overlay" to R.string.op_overlay, "other" to R.string.op_other,
)

@Composable
private fun PermsTab(r: CloneRecord) {
    val c = MaterialTheme.colorScheme
    val ready by Privileged.status.collectAsStateCompat()
    var all by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    if (!ready) {
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ms_history_toggle_off), null, tint = c.onSecondaryContainer, modifier = Modifier.size(48.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.op_needs_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.op_needs_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        return
    }
    val entries by produceState<List<AppOpsHistory.Entry>?>(null, r, tick) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val out = ShizukuShell.run(listOf("cmd", "appops", "get", r.clonePackage), r.clonePackage).output
                AppOpsHistory.parse(out, System.currentTimeMillis())
            }.getOrNull()
        }
    }
    val list = entries
    if (list == null) { Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }; return }
    val tl = AppOpsHistory.timeline(list, includeOther = all)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.op_timeline), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
        FilterChip(selected = all, onClick = { all = !all }, label = { Text(stringResource(R.string.op_show_all)) }, shape = CircleShape)
        TextButton(onClick = { tick++ }) { Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp)) }
    }
    if (tl.isEmpty()) {
        Text(stringResource(R.string.op_empty), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 20.dp))
        return
    }
    val pulse = rememberInfiniteTransition(label = "run").animateFloat(0.4f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "p")
    tl.forEachIndexed { i, e ->
        val la = e.lastAccess; val lr = e.lastReject
        val denied = lr != null && (la == null || lr > la)
        val tint = if (denied) c.error else if (e.group in setOf("camera", "mic", "location")) LocalMiExtras.current.saffron else c.primary
        Row(Modifier.fillMaxWidth()) {
            // rail
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(40.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(OP_ICONS[e.group] ?: R.drawable.ms_tune), null, tint = tint, modifier = Modifier.size(18.dp))
                }
                if (i < tl.lastIndex) Box(Modifier.width(2.dp).height(34.dp).background(c.outlineVariant))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(top = 2.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (e.group == "other") e.op else stringResource(OP_LABELS.getValue(e.group)), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
                    if (e.running) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(8.dp).graphicsLayer { alpha = pulse.value }.clip(CircleShape).background(c.error))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.op_running), style = MaterialTheme.typography.labelSmall, color = c.error)
                    }
                }
                val t = maxOf(e.lastAccess ?: 0L, e.lastReject ?: 0L)
                val rel = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                Text(
                    (if (denied) stringResource(R.string.op_denied, rel) else stringResource(R.string.op_used, rel)) +
                        (e.durationMs?.takeIf { it >= 1000 && !denied }?.let { " · " + stringResource(R.string.op_for, DateUtils.formatElapsedTime(it / 1000)) } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                )
                if (e.group != "other") Text(e.op, style = MaterialTheme.typography.labelSmall, color = c.outline)
            }
        }
    }
}

@Composable
private fun kotlinx.coroutines.flow.StateFlow<com.milad.micloner.installer.ShizukuBridge.Status>.collectAsStateCompat(): androidx.compose.runtime.State<Boolean> {
    val s by this.let { f -> androidx.compose.runtime.produceState(f.value, f) { f.collect { value = it } } }
    return remember(s) { mutableStateOf(s == com.milad.micloner.installer.ShizukuBridge.Status.READY) }
}
