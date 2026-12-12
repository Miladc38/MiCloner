package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.data.CloneRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * v2.0.0 #1: deleting a clone is permanent. Once the clone is uninstalled, everything Mi Cloner kept for it goes too:
 * the record (with its note, tags, options, identity and key reference), the edited icon, rollback copies, pre-import
 * safety backups, build scratch, exported APKs, the health log, cached list icons, its home-screen shortcuts (lock gate
 * and activity shortcuts), its folder assignment, pinned state, pending queue entries, the update-card dismissals and
 * its lines in the activity history. There is no "Recently deleted" any more, so nothing can be restored afterwards.
 *
 * Signing keys are not files (fixed keys are derived from the package name), so there is nothing to wipe there.
 */
object ClonePurge {

    /** Wipes every trace of [records]. The packages must already be uninstalled (or never installed). */
    suspend fun purge(graph: AppGraph, records: Collection<CloneRecord>) = withContext(Dispatchers.IO) {
        if (records.isEmpty()) return@withContext
        val ctx = graph.context
        val all = runCatching { graph.clones.snapshot() }.getOrDefault(emptyList())
        val pkgs = records.mapTo(HashSet()) { it.clonePackage }
        for (r in records) {
            runCatching { CloneLeftovers.delete(ctx, CloneLeftovers.plan(ctx, r, all), r, withBackups = true) }
            runCatching { File(graph.iconsDir, "${r.clonePackage}.png").delete() }
            runCatching { Rollback.delete(ctx, r.clonePackage) }
            runCatching { com.milad.micloner.core.data.SafetyBackups.forget(ctx, r.clonePackage) }
            runCatching {
                ctx.getSharedPreferences("data_ops", Context.MODE_PRIVATE).edit()
                    .remove("undo_${r.clonePackage}").remove("imported_${r.clonePackage}").apply()
            }
            runCatching { ctx.getSharedPreferences("clones_ui", Context.MODE_PRIVATE).edit().remove("links_${r.clonePackage}").apply() }
            runCatching { CloneShortcuts.forget(ctx, r.clonePackage, r.label) }
            runCatching { LockShortcuts.remove(ctx, r.clonePackage) }
            runCatching { File(ctx.cacheDir, "app-icons").listFiles()?.filter { it.name.startsWith(r.clonePackage + "_") }?.forEach { it.delete() } }
        }
        runCatching { com.milad.micloner.ui.clones.FolderStore.get(ctx).forget(pkgs) }
        runCatching { graph.settings.setPinned(pkgs, false) }
        runCatching {
            val d = graph.v150.updatesDismissed.value
            val keep = d.filterNot { k -> pkgs.any { k.startsWith("$it:") } }.toSet()
            if (keep.size != d.size) graph.v150.dismissUpdates(keep)
        }
        runCatching { ActivityLog.forget(ctx, pkgs) }
        runCatching { forgetScanCache(ctx, pkgs) }
        graph.clones.mutate { list -> list.filterNot { it.clonePackage in pkgs } }
        runCatching { com.milad.micloner.core.identity.IdentityRegistry.sync(graph) }
        DiagnosticsLog.event(ctx, "cleanup", "permanently deleted ${pkgs.size} clone(s)")
    }

    /**
     * Upgrade sweep (2.0.0): records kept by the old 30-day "Recently deleted" whose clone is no longer installed are
     * purged the same way. @return how many were purged.
     */
    suspend fun purgeRecentlyDeleted(graph: AppGraph): Int {
        val old = graph.clones.snapshot().filter { it.isDeleted && !graph.apps.isInstalled(it.clonePackage) }
        if (old.isNotEmpty()) purge(graph, old)
        return old.size
    }

    private fun forgetScanCache(ctx: Context, pkgs: Set<String>) {
        val f = File(ctx.filesDir, "recovery/scan-cache.json")
        if (!f.isFile) return
        val o = JSONObject(f.readText())
        var changed = false
        pkgs.forEach { if (o.has(it)) { o.remove(it); changed = true } }
        if (changed) f.writeText(o.toString())
    }
}
