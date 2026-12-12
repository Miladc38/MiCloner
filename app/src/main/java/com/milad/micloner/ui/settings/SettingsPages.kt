package com.milad.micloner.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.R
import com.milad.micloner.core.Notifications
import com.milad.micloner.core.update.SelfUpdater
import com.milad.micloner.data.AppSettings
import com.milad.micloner.engine.SelfUpdate
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.SwitchRow
import kotlinx.coroutines.launch

data class SettingsCategory(val key: String, val title: Int, val subtitle: Int, val icon: Int, val tint: Color)

val SETTINGS_CATEGORIES = listOf(
    SettingsCategory("appearance", R.string.settings_appearance, R.string.cat_appearance_sub, R.drawable.ms_palette, Color(0xFF7C4DFF)),
    SettingsCategory("notifications", R.string.cat_notifications, R.string.cat_notifications_sub, R.drawable.ms_notifications, Color(0xFFFFB300)),
    SettingsCategory("updates", R.string.cat_updates, R.string.cat_updates_sub, R.drawable.ms_system_update, Color(0xFF00B686)),
    SettingsCategory("network", R.string.sec_network, R.string.cat_network_sub, R.drawable.ms_public, Color(0xFF14B8A6)),
    SettingsCategory("privacy", R.string.section_privacy, R.string.cat_privacy_sub, R.drawable.ms_shield, Color(0xFF2F80ED)),
    SettingsCategory("recovery", R.string.rec_section, R.string.cat_recovery_sub, R.drawable.ms_backup, Color(0xFFFF6D3A)),
    SettingsCategory("shizuku", R.string.cat_shizuku, R.string.cat_shizuku_sub, R.drawable.ms_bolt, Color(0xFF3D5AFE)),
    SettingsCategory("diagnostics", R.string.diag_title, R.string.cat_diagnostics_sub, R.drawable.ms_bug_report, Color(0xFF00897B)),
    SettingsCategory("advanced", R.string.cat_advanced, R.string.cat_advanced_sub, R.drawable.ms_tune, Color(0xFF64748B)),
    SettingsCategory("about", R.string.settings_about, R.string.cat_about_sub, R.drawable.ms_info, Color(0xFFE5484D)),
)

/** Category list with larger icons (v1.4.0, Milad: "make the category icons a bit larger"). */
@Composable
fun SettingsCategories(settings: AppSettings, onOpen: (String) -> Unit) {
    val update by SelfUpdater.state.collectAsState()
    // v2.0.0: M3 Expressive segmented list — one connected group, large outer corners, tight inner ones
    val l = com.milad.micloner.ui.theme.LocalMiLayout.current
    val outer = l.r(28.dp); val inner = l.r(8.dp)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        SETTINGS_CATEGORIES.forEachIndexed { i, cat ->
            val badge = cat.key == "updates" && update is SelfUpdater.State.Available
            val top = if (i == 0) outer else inner
            val bottom = if (i == SETTINGS_CATEGORIES.lastIndex) outer else inner
            CategoryRow(cat, badge, RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)) { onOpen(cat.key) }
        }
    }
}

@Composable
private fun CategoryRow(cat: SettingsCategory, badge: Boolean, shape: androidx.compose.ui.graphics.Shape, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val l = com.milad.micloner.ui.theme.LocalMiLayout.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(dampingRatio = 0.55f, stiffness = 900f), label = "press")
    Row(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape)
            .background(if (l.outlined) c.surfaceContainerLowest else c.surfaceContainerLow)
            .then(if (l.outlined) Modifier.border(1.dp, c.outlineVariant.copy(alpha = 0.7f), shape) else Modifier)
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
            .heightIn(min = l.sp(76.dp)).padding(horizontal = 14.dp, vertical = l.sp(12.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(l.r(18.dp))).background(cat.tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(cat.icon), null, tint = cat.tint, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(cat.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(cat.subtitle), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2)
        }
        if (badge) Box(Modifier.size(10.dp).clip(CircleShape).background(c.error))
        Spacer(Modifier.width(6.dp))
        // v1.7.6: the vector is autoMirrored, so no extra flip (the old graphicsLayer flip turned it back in Persian)
        Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onSurfaceVariant)
    }
}

@Composable
fun SettingsPageHeader(key: String, onBack: () -> Unit) {
    val cat = SETTINGS_CATEGORIES.firstOrNull { it.key == key } ?: return
    Row(
        Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), onBack)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(16.dp)).background(cat.tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(cat.icon), null, tint = cat.tint, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(stringResource(cat.title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    }
}

// ---- Notifications ---------------------------------------------------------------------------------------------

@Composable
fun NotificationsPage(settings: AppSettings) {
    val ctx = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    // v1.7.5 #12: re-read when coming back from the system settings, so the state shown is the real one
    val resume = com.milad.micloner.ui.clones.rememberResumeTick()
    val allowed = remember(tick, resume) { Notifications.canPost(ctx) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++; scope.launch { graph.settings.setNotifAsked(true) }
        com.milad.micloner.core.FollowUp.log(ctx, "notifications", if (ok) "permission granted" else "permission not granted")
        if (!ok) openAppNotificationSettings(ctx) // Android stops showing its dialog after two denials
    }
    SectionCard(stringResource(R.string.cat_notifications), icon = R.drawable.ms_notifications) {
        Text(stringResource(R.string.notif_why), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(if (allowed) R.string.notif_state_on else R.string.notif_state_off), style = MaterialTheme.typography.labelLarge,
            color = if (allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!allowed) Button(onClick = {
                if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                else openAppNotificationSettings(ctx)
            }, shape = CircleShape) { Text(stringResource(R.string.notif_allow)) }
            FilledTonalButton(onClick = { openAppNotificationSettings(ctx) }, shape = CircleShape) { Text(stringResource(R.string.notif_channels)) }
        }
    }
    LaunchedEffect(Unit) { tick++ }
}

fun openAppNotificationSettings(ctx: android.content.Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

// ---- Updates ---------------------------------------------------------------------------------------------------

@Composable
fun UpdatesPage(settings: AppSettings) {
    val graph = LocalGraph.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by SelfUpdater.state.collectAsState()
    SectionCard(stringResource(R.string.upd_self_title), icon = R.drawable.ms_system_update) {
        Text(stringResource(R.string.about_version, BuildConfigShim.versionName(ctx)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        SwitchRow(stringResource(R.string.upd_checks), stringResource(R.string.upd_checks_desc), settings.updateChecks,
            { scope.launch { graph.settings.setUpdateChecks(it) } }, R.drawable.ms_public)
        Spacer(Modifier.height(8.dp))
        val (label, busy) = when (val s = st) {
            SelfUpdater.State.Checking -> stringResource(R.string.upd_checking) to true
            SelfUpdater.State.UpToDate -> stringResource(R.string.upd_up_to_date) to false
            is SelfUpdater.State.Available -> stringResource(R.string.upd_available, s.release.version) to false
            is SelfUpdater.State.Downloading -> stringResource(R.string.upd_downloading, (s.fraction * 100).toInt()) to true
            is SelfUpdater.State.Installing -> stringResource(R.string.upd_installing) to true
            is SelfUpdater.State.Failed -> stringResource(R.string.upd_failed, s.reason) to false
            SelfUpdater.State.Idle -> (if (settings.lastUpdateCheck > 0) stringResource(R.string.upd_last_checked,
                android.text.format.DateUtils.getRelativeTimeSpanString(settings.lastUpdateCheck).toString()) else "") to false
        }
        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.bodyMedium)
        (st as? SelfUpdater.State.Downloading)?.let { LinearProgressIndicator(progress = { it.fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = { scope.launch { SelfUpdater.check(graph, manual = true) } }, shape = CircleShape) {
                Text(stringResource(R.string.upd_check_now))
            }
            (st as? SelfUpdater.State.Available)?.let { a ->
                FilledTonalButton(onClick = { SelfUpdater.prompt.value = a.release }, shape = CircleShape) { Text(stringResource(R.string.upd_show)) }
            }
        }
        settings.skippedUpdate?.let { skipped -> TextButton(onClick = { scope.launch { graph.settings.setSkippedUpdate(null) } }) {
            Text(stringResource(R.string.upd_unskip, skipped))
        } }
    }
    SectionCard(stringResource(R.string.upd_clones_title), icon = R.drawable.ms_refresh) {
        SwitchRow(stringResource(R.string.rec_auto_update), stringResource(R.string.rec_auto_update_desc), settings.autoUpdate,
            { scope.launch { graph.settings.setAutoUpdate(it) } }, R.drawable.ms_refresh)
        if (settings.autoUpdate) {
            SwitchRow(stringResource(R.string.rec_auto_update_wifi), null, settings.autoUpdateUnmetered,
                { scope.launch { graph.settings.setAutoUpdateUnmetered(it) } }, R.drawable.ms_refresh)
            SwitchRow(stringResource(R.string.rec_auto_update_charging), null, settings.autoUpdateCharging,
                { scope.launch { graph.settings.setAutoUpdateCharging(it) } }, R.drawable.ms_bolt)
        }
        SwitchRow(stringResource(R.string.rollback_keep), stringResource(R.string.rollback_keep_desc), settings.keepRollback,
            { scope.launch { graph.settings.setKeepRollback(it) } }, R.drawable.ms_backup)
        if (android.os.Build.VERSION.SDK_INT >= 34) SwitchRow(stringResource(R.string.owner_title), stringResource(R.string.owner_desc), settings.updateOwnership,
            { scope.launch { graph.settings.setUpdateOwnership(it) } }, R.drawable.ms_shield)
    }
}

// ---- Network ---------------------------------------------------------------------------------------------------

@Composable
fun NetworkPage(settings: AppSettings) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    SectionCard(stringResource(R.string.net_mi_title), icon = R.drawable.ms_public) {
        Text(stringResource(R.string.net_mi_body), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        SwitchRow(stringResource(R.string.upd_checks), stringResource(R.string.upd_checks_desc), settings.updateChecks,
            { scope.launch { graph.settings.setUpdateChecks(it) } }, R.drawable.ms_system_update)
    }
    SectionCard(stringResource(R.string.net_clone_title), icon = R.drawable.ms_network_check) {
        Text(stringResource(R.string.net_clone_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PrivacyNote() {
    SectionCard(stringResource(R.string.privacy_note_title), icon = R.drawable.ms_verified_user) {
        Text(stringResource(R.string.privacy_note_body), style = MaterialTheme.typography.bodyMedium)
    }
}

// ---- Advanced --------------------------------------------------------------------------------------------------

@Composable
fun AdvancedPage(settings: AppSettings) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    SectionCard(stringResource(R.string.adv_hints), icon = R.drawable.ms_tips_and_updates) {
        Text(stringResource(R.string.adv_hints_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { scope.launch { graph.settings.resetHints() } }) { Text(stringResource(R.string.adv_hints_reset)) }
    }
    SectionCard(stringResource(R.string.adv_experimental), icon = R.drawable.ms_science) {
        SwitchRow(stringResource(R.string.adv_antisplit), stringResource(R.string.adv_antisplit_desc), settings.experimentalAntisplit,
            { scope.launch { graph.settings.setExperimentalAntisplit(it) } }, R.drawable.ms_layers)
    }
}

// ---- About -----------------------------------------------------------------------------------------------------

private data class Credit(val name: String, val license: String, val url: String)

private val CREDITS = listOf(
    Credit("REAndroid ARSCLib", "Apache-2.0", "https://github.com/REAndroid/ARSCLib"),
    Credit("REAndroid APKEditor", "Apache-2.0", "https://github.com/REAndroid/APKEditor"),
    Credit("LSPosed AndroidHiddenApiBypass", "Apache-2.0", "https://github.com/LSPosed/AndroidHiddenApiBypass"),
    Credit("libsu (topjohnwu)", "Apache-2.0", "https://github.com/topjohnwu/libsu"),
    Credit("zstd-jni (luben)", "BSD-2-Clause", "https://github.com/luben/zstd-jni"),
    Credit("Bouncy Castle (Argon2, BLAKE2b)", "MIT (BC)", "https://github.com/bcgit/bc-java"),
    Credit("AOSP ExactCalculator", "Apache-2.0", "https://android.googlesource.com/platform/packages/apps/ExactCalculator"),
    Credit("AOSP LockPatternView (pattern lock)", "Apache-2.0", "https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/com/android/internal/widget/LockPatternView.java"),
    Credit("AOSP Launcher3 (folder icon layout, item order, folder background)", "Apache-2.0", "https://android.googlesource.com/platform/packages/apps/Launcher3/+/refs/heads/main/src/com/android/launcher3/folder/"),
    Credit("java-diff-utils", "Apache-2.0", "https://github.com/java-diff-utils/java-diff-utils"),
    Credit("smali / dexlib2 (Google, JesusFreke)", "BSD-3-Clause", "https://github.com/google/smali"),
    Credit("apk-ad-remover (anxkhn) — ad SDK lists", "MIT", "https://github.com/anxkhn/apk-ad-remover"),
    Credit("APK-Purifier (bidhata) — ad classes and hosts", "MIT", "https://github.com/bidhata/APK-Purifier"),
    Credit("ApkPatcher (TechnoIndian) — ad and screenshot patterns", "MIT", "https://github.com/TechnoIndian/ApkPatcher"),
    Credit("ApkPatcher (rehuux) — screenshot patch", "MIT", "https://github.com/rehuux/ApkPatcher"),
    Credit("ApkAdRemoverEditor (sillycats) — dexlib2 ad removal", "MIT", "https://github.com/sillycats/ApkAdRemoverEditor"),
    Credit("Remove-Android-app-ads (KenDvD) — 46 ad networks list", "data list", "https://github.com/KenDvD/Remove-Android-app-ads-"),
    Credit("ads-remover (pdev-labs) — technique", "GPL-3.0 (not copied)", "https://github.com/pdev-labs/ads-remover"),
    Credit("DisableFlagSecure (LSPosed) — technique", "GPL-3.0 (not copied)", "https://github.com/LSPosed/DisableFlagSecure"),
    Credit("bypass-flag-secure-android (LeoAristocrat)", "Apache-2.0", "https://github.com/LeoAristocrat/bypass-flag-secure-android"),
    Credit("lspatch_disable_flag_secure (George-Seven)", "reference", "https://github.com/George-Seven/lspatch_disable_flag_secure"),
    Credit("Ads-Regex-Official, ads_remover, ads-remover-bot, adskiller", "reference", "https://github.com/ramanveerji/Ads-Regex-Official"),
    Credit("Material Color Utilities", "Apache-2.0", "https://github.com/material-foundation/material-color-utilities"),
    Credit("Google apksig", "Apache-2.0", "https://android.googlesource.com/platform/tools/apksig"),
    Credit("Jetpack Compose / AndroidX", "Apache-2.0", "https://developer.android.com/jetpack/androidx"),
    Credit("Material 3 Expressive", "Apache-2.0", "https://m3.material.io"),
    Credit("Haze (Chris Banes)", "Apache-2.0", "https://github.com/chrisbanes/haze"),
    Credit("Accompanist DrawablePainter", "Apache-2.0", "https://github.com/google/accompanist"),
    Credit("Kotlin Coroutines", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    Credit("Shizuku API (RikkaApps)", "Apache-2.0", "https://github.com/RikkaApps/Shizuku-API"),
    Credit("HiddenApiBypass (LSPosed)", "Apache-2.0", "https://github.com/LSPosed/AndroidHiddenApiBypass"),
    Credit("Material Symbols", "Apache-2.0", "https://github.com/google/material-design-icons"),
    Credit("Simple Icons (brand logos)", "CC0-1.0", "https://simpleicons.org"),
    Credit("Vazirmatn font (Saber Rastikerdar)", "SIL OFL 1.1", "https://github.com/rastikerdar/vazirmatn"),
    Credit("Google Play supported devices list", "public list", "https://support.google.com/googleplay/answer/1727131"),
    Credit("KHwang9883/MobileModels (Huawei model codes)", "CC BY-NC-SA 4.0", "https://github.com/KHwang9883/MobileModels"),
)

@Composable
fun AboutPage() {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    fun open(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    SectionCard(null) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.splash_icon_static), null, Modifier.size(96.dp))
            Text("Mi Cloner", style = MaterialTheme.typography.headlineMedium, color = c.primary, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.about_version, BuildConfigShim.versionName(ctx)) + " · " + BuildConfigShim.versionCode(ctx),
                style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodyMedium)
        }
    }
    SectionCard(stringResource(R.string.about_developer)) {
        // v1.4.3: developer photo (Real-ESRGAN ×4, then 512 px WebP in drawable-nodpi) instead of the person icon
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.about_avatar_milad), contentDescription = "Milad",
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(64.dp).clip(CircleShape)
                    .border(2.dp, c.primary.copy(alpha = 0.35f), CircleShape),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Milad", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.about_developer_role), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(8.dp))
        LinkRow(R.drawable.ms_code, "GitHub", "github.com/Miladx75") { open("https://github.com/Miladx75") }
        LinkRow(R.drawable.ms_android, stringResource(R.string.about_repo), "github.com/Miladx75/MiCloner") { open("https://github.com/Miladx75/MiCloner") }
        LinkRow(R.drawable.ms_sms, "Telegram", "@Miladz") { open("https://t.me/Miladz") }
    }
    SectionCard(stringResource(R.string.about_changelog), icon = R.drawable.ms_history) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { com.milad.micloner.ui.WhatsNew.open.value = true }, shape = CircleShape) { Text(stringResource(R.string.wn_title)) }
            TextButton(onClick = { open(SelfUpdate.RELEASES_PAGE) }) { Text(stringResource(R.string.about_all_releases)) }
        }
    }
    SectionCard(stringResource(R.string.about_privacy), icon = R.drawable.ms_verified_user) {
        Text(stringResource(R.string.net_mi_body), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.about_limits), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    }
    SectionCard(stringResource(R.string.about_license), icon = R.drawable.ms_gavel) {
        Text(stringResource(R.string.about_license_body), style = MaterialTheme.typography.bodyMedium)
    }
    SectionCard(stringResource(R.string.licenses), icon = R.drawable.ms_volunteer_activism) {
        CREDITS.forEach { cr ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open(cr.url) }.padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(cr.name, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr), modifier = Modifier.weight(1f))
                Text(cr.license, style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr), color = c.primary,
                    modifier = Modifier.clip(CircleShape).background(c.primaryContainer.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
    }
}

@Composable
private fun LinkRow(icon: Int, title: String, value: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, tint = c.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = c.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ms_open_in_new), null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}


/** v1.7.2: shown only while a work profile made by an older Mi Cloner (Sandbox) still exists; removes it on request. */
@Composable
fun LegacyProfileCard() {
    val graph = LocalGraph.current
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var exists by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val tick = com.milad.micloner.ui.clones.rememberResumeTick()
    LaunchedEffect(tick) { exists = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { graph.legacyProfile.exists() } }
    if (!exists) return
    SectionCard(stringResource(R.string.lp_title), icon = R.drawable.ms_work) {
        Text(stringResource(R.string.lp_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        androidx.compose.material3.OutlinedButton(onClick = { ask = true }, shape = CircleShape) {
            Text(stringResource(R.string.lp_button), color = c.error)
        }
    }
    if (ask) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(stringResource(R.string.lp_confirm)) },
        text = { Text(stringResource(R.string.lp_desc)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                ask = false
                val act = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
                if (act != null) graph.legacyProfile.requestRemoval(act)
            }) { Text(stringResource(R.string.lp_button), color = c.error) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { ask = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
