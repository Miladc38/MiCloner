package com.milad.micloner.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.ManifestTweaks
import com.milad.micloner.engine.TrackerComponents

/**
 * v1.5.0 #41 privacy report card for one installed clone. Everything is read locally from PackageManager and the
 * clone's saved options (Inure / App Manager show the same raw facts on separate pages; TwinnDroid shows a
 * hardening table — here they become one score with plain-language findings).
 *
 * Score: starts at 100, findings subtract (capped per kind), grade A ≥ 85 · B ≥ 70 · C ≥ 55 · D ≥ 40 · E.
 */
object PrivacyReport {
    enum class Kind { GOOD, WARN }
    data class Finding(val kind: Kind, val icon: Int, val title: Int, val detail: String? = null, val penalty: Int = 0)
    data class Report(
        val score: Int,
        val grade: String,
        val findings: List<Finding>,
        val dangerousRequested: List<String>,
        val dangerousGranted: List<String>,
        val exported: Int,
        val trackersActive: List<String>,
        val trackerComponentsOff: Int,
    )

    private const val FLAGS = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS

    fun build(ctx: Context, r: CloneRecord): Report? {
        val pm = ctx.packageManager
        val pi: PackageInfo = runCatching { pm.getPackageInfo(r.clonePackage, FLAGS) }.getOrNull() ?: return null
        val ai = pi.applicationInfo ?: return null
        val o = CloneOptions.fromJson(r.optionsJson) ?: CloneOptions.LEGACY
        val f = ArrayList<Finding>()

        // permissions
        val req = pi.requestedPermissions?.toList().orEmpty()
        val flags = pi.requestedPermissionsFlags
        val dangerous = req.filter { p ->
            runCatching {
                val info = pm.getPermissionInfo(p, 0)
                val base = if (Build.VERSION.SDK_INT >= 28) info.protection else (info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE)
                base == PermissionInfo.PROTECTION_DANGEROUS
            }.getOrDefault(false)
        }
        val granted = dangerous.filter { p ->
            val i = req.indexOf(p)
            flags != null && i in flags.indices && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
        }
        if (granted.isNotEmpty()) f += Finding(Kind.WARN, R.drawable.ms_key, R.string.pr_perms_granted, granted.size.toString(), minOf(30, granted.size * 4))
        else if (dangerous.isNotEmpty()) f += Finding(Kind.GOOD, R.drawable.ms_key, R.string.pr_perms_none_granted)
        if (r.removedPermissions.isNotEmpty() || o.revokePerms.isNotEmpty() || o.denyOps.isNotEmpty())
            f += Finding(Kind.GOOD, R.drawable.ms_shield, R.string.pr_perms_trimmed, (r.removedPermissions.size + o.revokePerms.size + o.denyOps.size).toString())

        // trackers
        val comps: List<ComponentInfo> = (pi.activities.orEmpty().toList() + pi.services.orEmpty() + pi.receivers.orEmpty() + pi.providers.orEmpty())
        fun enabled(c: ComponentInfo): Boolean {
            val st = runCatching { pm.getComponentEnabledSetting(android.content.ComponentName(c.packageName, c.name)) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            return when (st) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> c.enabled
                else -> false
            }
        }
        val hits = TrackerComponents.find(comps.map { it.name })
        val byName = comps.associateBy { it.name }
        val activeHits = hits.filter { h -> byName[h.component]?.let(::enabled) == true }
        val activeTrackers = activeHits.map { it.tracker }.distinct()
        val off = hits.size - activeHits.size
        if (activeTrackers.isNotEmpty()) f += Finding(Kind.WARN, R.drawable.ms_policy, R.string.pr_trackers_active, activeTrackers.joinToString(", "), minOf(30, activeTrackers.size * 7))
        if (off > 0) f += Finding(Kind.GOOD, R.drawable.ms_verified_user, R.string.pr_trackers_off, off.toString())
        if (o.analyticsOff) f += Finding(Kind.GOOD, R.drawable.ms_bar_chart, R.string.pr_analytics_off)

        // exported components (reachable by other apps), launcher entry excluded
        val exported = comps.count { it.exportedSafe() && enabled(it) } - 1
        if (exported > 3) f += Finding(Kind.WARN, R.drawable.ms_hub, R.string.pr_exported, exported.toString(), minOf(10, exported))
        if (o.privateComponents) f += Finding(Kind.GOOD, R.drawable.ms_hub, R.string.pr_private_components)

        // network
        val internet = "android.permission.INTERNET" in req
        if (!internet) f += Finding(Kind.GOOD, R.drawable.ms_wifi_off, R.string.pr_no_internet)
        else {
            val cleartext = Build.VERSION.SDK_INT < 23 || (ai.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0
            if (o.blockCleartext || !cleartext) f += Finding(Kind.GOOD, R.drawable.ms_encrypted, R.string.pr_cleartext_blocked)
            else f += Finding(Kind.WARN, R.drawable.ms_public, R.string.pr_cleartext, null, 5)
        }
        // backup
        if ((ai.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0) f += Finding(Kind.WARN, R.drawable.ms_backup, R.string.pr_backup_on, null, 5)
        else f += Finding(Kind.GOOD, R.drawable.ms_backup, R.string.pr_backup_off)
        // links
        if (r.linkMode == ManifestTweaks.LINKS_KEEP) f += Finding(Kind.WARN, R.drawable.ms_open_in_new, R.string.pr_links_kept, null, 2)
        else f += Finding(Kind.GOOD, R.drawable.ms_open_in_new, R.string.pr_links_stripped)
        // identity
        if (r.keyId != null || r.keyKind == "derived-v1" || r.keyKind == "random") f += Finding(Kind.GOOD, R.drawable.ms_badge, R.string.pr_own_id)
        else f += Finding(Kind.WARN, R.drawable.ms_badge, R.string.pr_shared_id, null, 10)
        if (r.identityJson != null) f += Finding(Kind.GOOD, R.drawable.ms_phonelink_lock, R.string.pr_profile)
        // can it see every app?
        if ("android.permission.QUERY_ALL_PACKAGES" in req) f += Finding(Kind.WARN, R.drawable.ms_apps, R.string.pr_sees_apps, null, 8)
        else if (o.hideOtherApps) f += Finding(Kind.GOOD, R.drawable.ms_visibility_off, R.string.pr_hides_apps)
        // screen & lock
        if (o.noScreenshots) f += Finding(Kind.GOOD, R.drawable.ms_screenshot_monitor, R.string.pr_no_screenshots)
        if (o.lockActive || r.lock != null) f += Finding(Kind.GOOD, R.drawable.ms_shield_lock, R.string.pr_locked)
        if (o.disguiseActive) f += Finding(Kind.GOOD, R.drawable.ms_calculate, R.string.pr_disguised)
        if (o.incognito) f += Finding(Kind.GOOD, R.drawable.ms_domino_mask, R.string.pr_incognito)
        if (o.noAutofill) f += Finding(Kind.GOOD, R.drawable.ms_keyboard, R.string.pr_no_autofill)
        if (AD_ID_PERM in req) f += Finding(Kind.WARN, R.drawable.ms_sell, R.string.pr_ad_id, null, 4)

        val score = (100 - f.sumOf { it.penalty }).coerceIn(0, 100)
        val grade = when { score >= 85 -> "A"; score >= 70 -> "B"; score >= 55 -> "C"; score >= 40 -> "D"; else -> "E" }
        return Report(score, grade, f.sortedBy { it.kind != Kind.WARN }, dangerous, granted, exported.coerceAtLeast(0), activeTrackers, off)
    }

    private const val AD_ID_PERM = "com.google.android.gms.permission.AD_ID"

    private fun ComponentInfo.exportedSafe(): Boolean = runCatching { this.exported }.getOrDefault(false)
}
