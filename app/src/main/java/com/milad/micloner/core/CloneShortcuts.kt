package com.milad.micloner.core

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.milad.micloner.R
import com.milad.micloner.lock.LockGateActivity
import java.io.File

/**
 * v1.7.2 #4: every home-screen shortcut Mi Cloner made for a clone (lock gate `lock_<pkg>`, activity shortcuts
 * `act_<pkg>_*`, and the old Virtual `virtual_*` / Sandbox `sandbox_*` ones) is retired when that clone goes away.
 *
 * Android lets the publisher disable a pinned shortcut and remove dynamic / long-lived ones; a disabled pinned
 * shortcut is greyed by the launcher and, when tapped, shows [R.string.sc_removed_message]. Launchers that still
 * accept the legacy UNINSTALL_SHORTCUT broadcast drop the icon outright.
 */
object CloneShortcuts {
    private const val UNINSTALL_SHORTCUT = "com.android.launcher.action.UNINSTALL_SHORTCUT"

    /** The shortcut belongs to [pkg]: by id, or because its intent opens that package / its lock gate. */
    fun belongsTo(id: String, intentPackage: String?, gateExtra: String?, pkg: String): Boolean =
        id == "lock_$pkg" || id.startsWith("act_${pkg}_") || intentPackage == pkg || gateExtra == pkg

    private fun all(context: Context): List<ShortcutInfoCompat> {
        val flags = ShortcutManagerCompat.FLAG_MATCH_PINNED or ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or
            (if (Build.VERSION.SDK_INT >= 30) ShortcutManagerCompat.FLAG_MATCH_CACHED else 0)
        return runCatching { ShortcutManagerCompat.getShortcuts(context, flags) }.getOrDefault(emptyList())
    }

    private fun target(s: ShortcutInfoCompat): Pair<String?, String?> {
        val i = runCatching { s.intent }.getOrNull()
        return (i?.component?.packageName?.takeIf { it != s.`package` } ?: i?.`package`) to i?.getStringExtra(LockGateActivity.EXTRA_PKG)
    }

    /** Retires every Mi Cloner shortcut of [pkg]. Returns how many were found. */
    fun forget(context: Context, pkg: String, label: String? = null): Int {
        val app = context.applicationContext
        val ids = all(app).filter { s -> val (p, g) = target(s); belongsTo(s.id, p, g, pkg) }.map { it.id }.distinct()
        retire(app, ids)
        legacyUninstall(app, pkg, label)
        runCatching { ClonesWidgetProvider.refresh(app) }
        if (ids.isNotEmpty()) DiagnosticsLog.event(app, "shortcuts", "$pkg: retired ${ids.size} shortcut(s)")
        return ids.size
    }

    private fun retire(app: Context, ids: List<String>) {
        if (ids.isEmpty()) return
        runCatching { ShortcutManagerCompat.disableShortcuts(app, ids, app.getString(R.string.sc_removed_message)) }
        runCatching { ShortcutManagerCompat.removeDynamicShortcuts(app, ids) }
        if (Build.VERSION.SDK_INT >= 30) runCatching { ShortcutManagerCompat.removeLongLivedShortcuts(app, ids) }
    }

    @Suppress("DEPRECATION")
    private fun legacyUninstall(app: Context, pkg: String, label: String?) {
        if (label.isNullOrBlank()) return
        runCatching {
            val launch = app.packageManager.getLaunchIntentForPackage(pkg) ?: Intent(Intent.ACTION_MAIN).setPackage(pkg)
            app.sendBroadcast(Intent(UNINSTALL_SHORTCUT).putExtra(Intent.EXTRA_SHORTCUT_NAME, label)
                .putExtra(Intent.EXTRA_SHORTCUT_INTENT, launch).putExtra("duplicate", false))
        }
    }

    /**
     * Start-up sweep: shortcuts whose clone is no longer installed (removed outside Mi Cloner, or while it was not
     * running) and every old Virtual / Sandbox shortcut.
     */
    fun sweep(context: Context, isInstalled: (String) -> Boolean): Int {
        val app = context.applicationContext
        val dead = all(app).filter { s ->
            if (!s.isEnabled) return@filter false
            if (s.id.startsWith("virtual_") || s.id.startsWith("sandbox_")) return@filter true
            val (p, g) = target(s)
            val pkg = g ?: p ?: when {
                s.id.startsWith("lock_") -> s.id.removePrefix("lock_")
                s.id.startsWith("act_") -> s.id.removePrefix("act_").substringBeforeLast('_')
                else -> null
            }
            pkg != null && pkg != app.packageName && !isInstalled(pkg)
        }.map { it.id }
        retire(app, dead)
        if (dead.isNotEmpty()) { DiagnosticsLog.event(app, "shortcuts", "sweep retired ${dead.size}: ${dead.joinToString()}"); runCatching { ClonesWidgetProvider.refresh(app) } }
        return dead.size
    }
}

/** v1.7.2: one-time removal of what the Virtual engine (1.7.0–1.7.1) left in Mi Cloner's own storage. */
object LegacyCleanup {
    private const val KEY = "legacy_cleanup_v172"

    fun run(context: Context, graph: AppGraph) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("boot", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY, false)) {
            var freed = 0L
            val dirs = listOfNotNull(
                File(app.dataDir, "blackbox"), app.getExternalFilesDir("blackbox"),
                File(app.filesDir, "virtual"), File(app.cacheDir, "virtual"), File(app.cacheDir, "export/sandbox"),
                File(app.filesDir, "health"), // 1.7.1 health-check logs (feature removed in 1.7.2)
            )
            for (d in dirs) if (d.exists()) { freed += d.walkBottomUp().filter { it.isFile }.sumOf { it.length() }; d.deleteRecursively() }
            // the engine's own shared prefs / databases (named after it)
            File(app.dataDir, "shared_prefs").listFiles()?.filter { it.name.contains("blackbox", true) || it.name.startsWith("virtual") }?.forEach { freed += it.length(); it.delete() }
            File(app.dataDir, "databases").listFiles()?.filter { it.name.contains("blackbox", true) }?.forEach { freed += it.length(); it.delete() }
            prefs.edit().putBoolean(KEY, true).apply()
            DiagnosticsLog.event(app, "cleanup", "1.7.2 legacy cleanup: ${freed / 1024} KB of virtual-engine data removed")
        }
        // every start: retire shortcuts of clones that are gone (cheap, a few shortcuts at most)
        // a frozen / hidden clone still counts as present: only a package that is really gone loses its shortcuts
        CloneShortcuts.sweep(app) { pkg -> present(app, pkg) }
    }

    @Suppress("DEPRECATION")
    fun present(app: Context, pkg: String): Boolean = runCatching {
        val flags = android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS or android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES
        val info = app.packageManager.getApplicationInfo(pkg, flags)
        // MATCH_UNINSTALLED_PACKAGES also returns packages removed with "keep data": those are gone for the user
        (info.flags and android.content.pm.ApplicationInfo.FLAG_INSTALLED) != 0
    }.getOrDefault(false)
}

/**
 * v1.7.2 #4: a package was removed (also when Mi Cloner was not running) → retire its shortcuts.
 * v2.3.0: and when it is a clone Mi Cloner installed, drop it from the list ([CloneAutoRemove]). Updates
 * (EXTRA_REPLACING) are ignored. PACKAGE_REMOVED / PACKAGE_FULLY_REMOVED are exempt from the implicit-broadcast limits.
 */
class PackageRemovedReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
        val pending = goAsync()
        Thread {
            try {
                runCatching { CloneShortcuts.forget(context, pkg) }
                val graph = (context.applicationContext as? com.milad.micloner.MiClonerApp)?.takeIf { it.isGraphReady }?.graph
                if (graph != null) runCatching {
                    kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(8_000) { CloneAutoRemove.onPackageRemoved(graph, pkg) } }
                }
            } finally { pending.finish() }
        }.start()
    }
}
