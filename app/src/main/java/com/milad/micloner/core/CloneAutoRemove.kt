package com.milad.micloner.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.milad.micloner.engine.CloneReconcile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * v2.3.0 a clone Mi Cloner built and installed, then uninstalled outside Mi Cloner (system settings, the launcher's
 * "Uninstall"), leaves Mi Cloner's list by itself: its record and everything Mi Cloner kept for it go, exactly like
 * "Delete" inside the app ([ClonePurge]: record, edited icon, rollback copies, build scratch, cached exports, pre-import
 * safety copies, shortcuts, folder / pin state, activity lines). Files the user saved elsewhere through the file picker
 * (SAF exports, .micloner / .mcdata backups) are never touched.
 *
 * Two paths, both idempotent and serialized by one mutex:
 *  - [onPackageRemoved] from the manifest receiver (PACKAGE_REMOVED / PACKAGE_FULLY_REMOVED, updates ignored) and the
 *    live receiver in [InstalledApps];
 *  - [reconcile] on every resume of the app, for broadcasts that were missed (app force-stopped, OEM battery savers).
 *
 * Only clones *seen installed on this phone* are removed ([CloneReconcile]): records restored from a backup and clones
 * Mi Cloner uninstalled itself in order to rebuild them stay as "Not installed".
 */
object CloneAutoRemove {
    private const val PREFS = "clone_presence"
    private const val KEY_SEEN = "seen_installed"
    private const val KEY_SEEDED = "seeded_v230"
    private val mutex = Mutex()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized private fun seen(c: Context): Set<String> = prefs(c).getStringSet(KEY_SEEN, null)?.toHashSet() ?: emptySet()

    @Synchronized private fun setSeen(c: Context, s: Set<String>) { prefs(c).edit().putStringSet(KEY_SEEN, HashSet(s)).apply() }

    /** The install of [pkg] succeeded on this phone. */
    @Synchronized fun markInstalled(c: Context, pkg: String) {
        val s = seen(c)
        if (pkg !in s) setSeen(c, s + pkg)
    }

    /** Mi Cloner is about to uninstall [pkg] itself to build it again (new key, older version): keep its record. */
    @Synchronized fun forgetInstalled(c: Context, pkg: String) {
        val s = seen(c)
        if (pkg in s) setSeen(c, s - pkg)
    }

    /** Records just restored from a backup are "not installed" on purpose until rebuilt. */
    @Synchronized fun forgetInstalled(c: Context, pkgs: Collection<String>) {
        val s = seen(c)
        if (pkgs.any { it in s }) setSeen(c, s - pkgs.toSet())
    }

    /**
     * Installed for this user right now? A frozen / disabled clone counts as installed; a package uninstalled with
     * "keep data" does not. Anything other than "not found" (a binder hiccup) answers true: never delete on a guess.
     * QUERY_ALL_PACKAGES is declared, so every clone is visible on Android 11+.
     */
    @Suppress("DEPRECATION")
    fun isInstalled(c: Context, pkg: String): Boolean = try {
        val pm = c.packageManager
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
        val info = if (Build.VERSION.SDK_INT >= 33) pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(flags.toLong()))
            else pm.getApplicationInfo(pkg, flags)
        (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: Throwable) {
        true
    }

    /** First start of 2.3.0: clones installed now and clones this phone built itself count as seen. */
    private fun seedOnce(c: Context, records: List<String>) {
        val p = prefs(c)
        if (p.getBoolean(KEY_SEEDED, false)) return
        val builtHere = ActivityLog.read(c).filter { it.kind == "created" || it.kind == "rebuilt" || it.kind == "created_from_data" }.mapTo(HashSet()) { it.pkg }
        val seed = CloneReconcile.seed(records, builtHere) { isInstalled(c, it) }
        synchronized(this) { setSeen(c, seen(c) + seed) }
        p.edit().putBoolean(KEY_SEEDED, true).apply()
    }

    /** Full pass over the records (app start / resume). @return how many clones were removed. */
    suspend fun reconcile(graph: AppGraph, reason: String): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val ctx = graph.context
            val records = runCatching { graph.clones.snapshot() }.getOrNull() ?: return@withLock 0
            val live = records.filter { !it.isDeleted }
            val pkgs = live.map { it.clonePackage }
            runCatching { seedOnce(ctx, pkgs) }
            val busy = runCatching { graph.coordinator.busyPackages() }.getOrDefault(emptySet())
            val plan = CloneReconcile.plan(pkgs, seen(ctx), busy) { isInstalled(ctx, it) }
            // keep marks of busy packages that have no record yet (a first build being installed right now)
            synchronized(this) { setSeen(ctx, plan.seen + seen(ctx).filter { it in busy }) }
            if (plan.remove.isEmpty()) return@withLock 0
            val gone = live.filter { it.clonePackage in plan.remove }
            ClonePurge.purge(graph, gone)
            DiagnosticsLog.event(ctx, "cleanup", "uninstalled outside Mi Cloner ($reason): removed ${gone.joinToString { it.clonePackage }}")
            gone.size
        }
    }

    /** A package left the phone (not an update). Removes its record when it is a clone this phone had installed. */
    suspend fun onPackageRemoved(graph: AppGraph, pkg: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val ctx = graph.context
            val record = runCatching { graph.clones.snapshot() }.getOrNull()?.firstOrNull { it.clonePackage == pkg && !it.isDeleted }
            val busy = runCatching { graph.coordinator.busyPackages() }.getOrDefault(emptySet())
            if (!CloneReconcile.shouldRemove(pkg, record != null, seen(ctx), busy, isInstalled(ctx, pkg))) return@withLock
            ClonePurge.purge(graph, listOf(record!!))
            forgetInstalled(ctx, pkg)
            DiagnosticsLog.event(ctx, "cleanup", "uninstalled outside Mi Cloner: removed $pkg")
        }
    }
}
