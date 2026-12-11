package com.milad.micloner.core

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import com.milad.micloner.core.data.HelperClient
import com.milad.micloner.core.data.HelperState
import com.milad.micloner.engine.StubInjector
import com.milad.micloner.installer.Privileged
import com.milad.micloner.installer.ShizukuShell
import java.util.Calendar

/**
 * v1.5.0 #49 usage & storage per clone (the facts Inure / App Manager / Parallel Space show), and "clear cache".
 * Storage + screen time come from StorageStatsManager / UsageStatsManager (usage access, grantable through
 * Shizuku/root or in system settings); without it, sizes come from the clone's own helper. Cache is cleared by the
 * helper (clones built with 1.5.0+), else `pm clear --cache-only` through Shizuku/root — always after the user
 * confirmed in the UI.
 */
object CloneUsage {
    data class Storage(val appBytes: Long, val dataBytes: Long, val cacheBytes: Long, val fromHelper: Boolean)
    data class Usage(val last7Ms: Long, val lastUsed: Long, val daily: List<Long>, val dayStarts: List<Long>)

    fun hasUsageAccess(ctx: Context): Boolean = runCatching {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** Grants Mi Cloner usage access with the privileged channel (fixed verb, names Mi Cloner itself). */
    fun grantUsageAccess(ctx: Context): Boolean = runCatching {
        ShizukuShell.run(listOf("cmd", "appops", "set", ctx.packageName, "GET_USAGE_STATS", "allow"), ctx.packageName).code == 0
    }.getOrDefault(false) && hasUsageAccess(ctx)

    fun storage(ctx: Context, pkg: String): Storage? {
        if (hasUsageAccess(ctx)) runCatching {
            val ssm = ctx.getSystemService(StorageStatsManager::class.java)
            val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
            return Storage(s.appBytes, (s.dataBytes - s.cacheBytes).coerceAtLeast(0), s.cacheBytes, false)
        }
        // helper fallback (no permission needed): data + cache as the helper sees them; app size from the APKs
        return runCatching {
            if (HelperClient.state(ctx, pkg) != HelperState.READY) return null
            val info = HelperClient(ctx, pkg).use { it.info() }
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            val app = (listOfNotNull(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).sumOf { java.io.File(it).length() }
            Storage(app, info.bytes, info.cacheBytes, true)
        }.getOrNull()
    }

    fun usage(ctx: Context, pkg: String): Usage? {
        if (!hasUsageAccess(ctx)) return null
        return runCatching {
            val usm = ctx.getSystemService(UsageStatsManager::class.java)
            val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
            val now = System.currentTimeMillis()
            val starts = ArrayList<Long>(); val daily = ArrayList<Long>()
            cal.add(Calendar.DAY_OF_YEAR, -6)
            repeat(7) {
                val s = cal.timeInMillis
                cal.add(Calendar.DAY_OF_YEAR, 1)
                val e = minOf(cal.timeInMillis, now)
                starts += s
                daily += usm.queryAndAggregateUsageStats(s, e)[pkg]?.totalTimeInForeground ?: 0L
            }
            val last = usm.queryAndAggregateUsageStats(now - 30L * 86_400_000L, now)[pkg]?.lastTimeUsed ?: 0L
            Usage(daily.sum(), last, daily, starts)
        }.getOrNull()
    }

    /** @return bytes freed (helper) / -1 freed by the shell (size unknown) / null when no route exists. */
    fun clearCache(ctx: Context, pkg: String): Long? {
        val pm = ctx.packageManager
        val v = runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData?.get(StubInjector.META_STUB_VERSION)?.toString()?.toIntOrNull() ?: 0 }.getOrDefault(0)
        if (v >= 4 && HelperClient.state(ctx, pkg) == HelperState.READY) {
            runCatching { return HelperClient(ctx, pkg).use { it.clearCache() } }
        }
        if (Privileged.ready) {
            val r = runCatching { ShizukuShell.run(listOf("pm", "clear", "--cache-only", pkg), pkg) }.getOrNull()
            if (r != null && r.code == 0 && !r.output.contains("Error", true) && !r.output.contains("Unknown option", true)) return -1
        }
        return null
    }
}
