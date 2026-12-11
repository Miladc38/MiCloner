package com.milad.micloner.core

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import com.milad.micloner.installer.ShizukuBridge
import com.milad.micloner.installer.ShizukuShell

/**
 * v1.3 post-install options through Shizuku (research/08 §2.1 #22–24): battery mode, same runtime permissions as
 * the original, deny silently (App Ops "ignore"). Runs after each install/update and from "Re-apply"; every result
 * goes to the Diagnostics event log; nothing here can fail the clone itself.
 */
object PostInstall {
    fun available(): Boolean = com.milad.micloner.installer.Privileged.ready

    fun apply(graph: AppGraph, clone: String, source: String, o: CloneOptions, previous: CloneOptions?): String {
        val ctx = graph.context
        if (!available()) {
            DiagnosticsLog.event(ctx, "shizuku", "$clone: after-install options skipped (Shizuku not connected)")
            return "no shizuku"
        }
        val log = StringBuilder()
        fun sh(vararg a: String) {
            val r = runCatching { ShizukuShell.run(a.toList(), clone) }
            log.append(a.joinToString(" ")).append(" → ").append(r.fold({ "${it.code} ${it.output.take(120)}" }, { "error ${it.message}" })).append('\n')
        }
        // battery
        when (o.battery) {
            "restricted" -> { sh("cmd", "appops", "set", clone, "RUN_ANY_IN_BACKGROUND", "ignore"); sh("cmd", "deviceidle", "whitelist", "-$clone") }
            "unrestricted" -> { sh("cmd", "appops", "set", clone, "RUN_ANY_IN_BACKGROUND", "allow"); sh("cmd", "deviceidle", "whitelist", "+$clone") }
            "optimized" -> if (previous?.battery != "optimized" && !previous?.battery.isNullOrEmpty()) {
                sh("cmd", "appops", "set", clone, "RUN_ANY_IN_BACKGROUND", "allow"); sh("cmd", "deviceidle", "whitelist", "-$clone")
            }
            "" -> if (!previous?.battery.isNullOrEmpty() && previous?.battery != "optimized") {
                sh("cmd", "appops", "set", clone, "RUN_ANY_IN_BACKGROUND", "allow"); sh("cmd", "deviceidle", "whitelist", "-$clone")
            }
        }
        // deny silently; ops no longer chosen go back to the default
        val now = o.denyOps.flatMap { CloneOptions.DENY_GROUPS[it].orEmpty() }.toSet()
        val before = previous?.denyOps.orEmpty().flatMap { CloneOptions.DENY_GROUPS[it].orEmpty() }.toSet()
        for (op in now) sh("cmd", "appops", "set", clone, op, "ignore")
        for (op in before - now) sh("cmd", "appops", "set", clone, op, "default")
        // same runtime permissions as the original
        if (o.samePermissions) runCatching {
            val pm = ctx.packageManager
            val orig = pm.getPackageInfo(source, PackageManager.GET_PERMISSIONS)
            val mine = pm.getPackageInfo(clone, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet().orEmpty()
            for (perm in granted(orig)) {
                if (perm !in mine || perm == "android.permission.POST_NOTIFICATIONS" || perm in o.revokePerms) continue
                val dangerous = runCatching {
                    val pi = pm.getPermissionInfo(perm, 0)
                    (if (Build.VERSION.SDK_INT >= 28) pi.protection else pi.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS
                }.getOrDefault(false)
                if (dangerous) sh("pm", "grant", clone, perm)
            }
        }
        // v1.7.2 App Cloner "Auto-grant permissions": every dangerous permission the clone requests (chosen revokes excepted)
        if (o.grantAllPerms) runCatching {
            val pm = ctx.packageManager
            val mine = pm.getPackageInfo(clone, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
            for (perm in mine.distinct()) {
                if (perm in o.revokePerms) continue
                val dangerous = runCatching {
                    val pi = pm.getPermissionInfo(perm, 0)
                    (if (Build.VERSION.SDK_INT >= 28) pi.protection else pi.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS
                }.getOrDefault(false)
                if (dangerous) sh("pm", "grant", clone, perm)
            }
        }
        // v1.4.0: revoke chosen runtime permissions (manifest untouched); never when "same permissions as original" re-grants them.
        if (o.revokePerms.isNotEmpty()) runCatching {
            val mine = ctx.packageManager.getPackageInfo(clone, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet().orEmpty()
            for (perm in o.revokePerms) if (perm in mine) sh("pm", "revoke", clone, perm)
        }
        val text = log.toString().ifEmpty { "nothing to do\n" }
        DiagnosticsLog.event(ctx, "shizuku", "$clone after-install options:\n$text")
        return text
    }

    private fun granted(pi: PackageInfo): List<String> {
        val names = pi.requestedPermissions ?: return emptyList()
        val flags = pi.requestedPermissionsFlags ?: return emptyList()
        return names.indices.filter { flags[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }.map { names[it] }
    }

    /** "Turn notifications off" (Android 13+). */
    fun notificationsOff(clone: String): Boolean = runCatching { ShizukuShell.run(listOf("pm", "revoke", clone, "android.permission.POST_NOTIFICATIONS"), clone).code == 0 }.getOrDefault(false)

    /** Special access by App Ops (only for permissions the clone declares). */
    fun allowOp(clone: String, op: String): Boolean = runCatching { ShizukuShell.run(listOf("cmd", "appops", "set", clone, op, "allow"), clone).code == 0 }.getOrDefault(false)
}
