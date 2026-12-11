package com.milad.micloner.core

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.milad.micloner.MiClonerApp
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** A clone whose original app now has a newer versionCode than the one the clone was built from. */
data class OutdatedClone(
    val record: CloneRecord,
    val sourceLabel: String,
    val newVersionCode: Long,
    val newVersionName: String?,
    /** Built by an older cloning method (≤ 1.2.0); a rebuild keeps the data and fixes it. */
    val engineOutdated: Boolean = false,
)

/**
 * Detects updated originals: on app start, after every package add/replace broadcast (while the process
 * lives) and from a periodic WorkManager job. Posts one notification per updated original.
 */
class UpdateMonitor(private val graph: AppGraph) {
    private val _outdated = MutableStateFlow<List<OutdatedClone>>(emptyList())
    val outdated: StateFlow<List<OutdatedClone>> = _outdated.asStateFlow()
    private val lock = Mutex()
    private val prefs by lazy { graph.context.getSharedPreferences("updates", Context.MODE_PRIVATE) }

    fun refreshAsync(notify: Boolean = true) { graph.scope.launch { refresh(notify) } }

    suspend fun refresh(notify: Boolean): List<OutdatedClone> = lock.withLock {
        val list = withContext(Dispatchers.IO) {
            graph.clones.clones.first().mapNotNull { r ->
                // v1.3.2: deleted / key-missing (needs the guided re-key path) / pinned clones are not "updates"
                if (r.isDeleted || r.keyMissing || r.pinnedVersion) return@mapNotNull null
                if (!graph.apps.isInstalled(r.clonePackage)) return@mapNotNull null
                val src = graph.apps.get(r.sourcePackage) ?: return@mapNotNull null
                val engineOld = r.engineVersion < com.milad.micloner.engine.ENGINE_REBUILD_BELOW && !r.fromFile
                val newer = src.versionCode > r.sourceVersionCode && src.versionCode != r.skipVersionCode
                if (newer || engineOld) OutdatedClone(r, src.label, src.versionCode, src.versionName, engineOld && !newer) else null
            }
        }
        _outdated.value = list
        if (notify) notifyNew(list)
        list
    }

    private fun notifyNew(list: List<OutdatedClone>) {
        val ctx = graph.context
        val seen = prefs.getStringSet("notified", emptySet())!!.toMutableSet()
        val bySource = list.filter { it.newVersionCode > it.record.sourceVersionCode }.groupBy { it.record.sourcePackage }
        for ((pkg, clones) in bySource) {
            val k = "$pkg:${clones.first().newVersionCode}"
            if (k in seen) continue
            if (graph.coordinator.isBusy) continue
            val label = clones.first().sourceLabel
            val n = clones.size
            Notifications.post(
                ctx, 1000 + (pkg.hashCode() and 0xffff),
                Notifications.base(ctx, Notifications.CH_UPDATES)
                    .setContentTitle(ctx.getString(R.string.notif_updated_title, label))
                    .setContentText(ctx.resources.getQuantityString(R.plurals.notif_updated_body, n, n))
                    .setContentIntent(Notifications.openApp(ctx, Notifications.OPEN_UPDATES, 7))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT),
            )
            seen += k
        }
        // Forget keys of originals that are no longer outdated, so the next update notifies again.
        val live = bySource.map { (pkg, c) -> "$pkg:${c.first().newVersionCode}" }.toSet()
        prefs.edit().putStringSet("notified", seen.filter { it in live }.toSet()).apply()
    }

    companion object {
        fun schedule(context: Context, auto: Boolean = false, unmetered: Boolean = true, charging: Boolean = false, replace: Boolean = false) {
            val c = Constraints.Builder().setRequiresBatteryNotLow(true)
            if (auto && unmetered) c.setRequiredNetworkType(androidx.work.NetworkType.UNMETERED)
            if (auto && charging) c.setRequiresCharging(true)
            val req = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS).setConstraints(c.build()).build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork("clone-update-check",
                    if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
            }
        }
    }
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as MiClonerApp).graph
        graph.apps.refresh()
        val s = graph.settings.settings.first()
        val list = graph.updates.refresh(notify = !s.autoUpdate)
        // v1.3.2 S13: background auto-update (default off) — only silent installs (Shizuku), same key, data kept.
        if (s.autoUpdate) AutoUpdate.run(graph, list)
        return Result.success()
    }
}

/** S13 background auto-update: rebuild outdated clones in place through Shizuku and post one summary notification. */
object AutoUpdate {
    suspend fun run(graph: AppGraph, list: List<OutdatedClone>) {
        val ctx = graph.context
        val todo = list.filter { !it.engineOutdated && it.newVersionCode > it.record.sourceVersionCode }.map { it.record }
        if (todo.isEmpty()) return
        val s = graph.settings.settings.first()
        if (!s.useShizuku || !com.milad.micloner.installer.Privileged.ready || graph.coordinator.isBusy) {
            graph.updates.refresh(notify = true); return
        }
        val n = graph.coordinator.recloneAll(todo, BatchKind.UPDATE)
        if (n == 0) return
        DiagnosticsLog.event(ctx, "auto-update", "started for ${todo.joinToString { it.clonePackage }}")
        // Keep the worker (and so the process) alive until the queue is done; WorkManager allows ~10 minutes.
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 9 * 60_000L) {
            val b = graph.coordinator.batch.value
            if (b == null || b.finished) break
            kotlinx.coroutines.delay(1500)
        }
        val b = graph.coordinator.batch.value ?: return
        val ok = b.doneCount; val failed = b.failedCount
        Notifications.post(ctx, 4200, Notifications.base(ctx, Notifications.CH_UPDATES)
            .setContentTitle(ctx.getString(R.string.auto_update_done_title))
            .setContentText(ctx.getString(R.string.auto_update_done_body, ok, failed))
            .setContentIntent(Notifications.openApp(ctx, Notifications.OPEN_UPDATES, 9))
            .setAutoCancel(true))
        DiagnosticsLog.event(ctx, "auto-update", "done: $ok updated, $failed failed")
    }
}
