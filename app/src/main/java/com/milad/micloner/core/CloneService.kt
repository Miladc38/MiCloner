package com.milad.micloner.core

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.milad.micloner.MiClonerApp
import com.milad.micloner.R
import com.milad.micloner.installer.PendingConfirm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the process alive while a clone queue runs, with an overall-progress notification. */
class CloneService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as MiClonerApp).graph
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, Notifications.ID_JOB, build(null), type) }
            .onFailure { stopSelf(); return START_NOT_STICKY }
        watcher?.cancel()
        watcher = scope.launch {
            var lastConfirmFor: String? = null
            var lastPost = 0L
            var lastKey = ""
            val announced = HashSet<String>()
            graph.coordinator.batch.collect { b ->
                if (b == null) { stop(); return@collect }
                // Throttle: large batches emit many progress updates; the system rate-limits notifications.
                val key = "${b.current}/${b.items.getOrNull(b.current)?.phase}/${b.items.getOrNull(b.current)?.stage}/${b.finished}"
                val now = System.currentTimeMillis()
                if (key != lastKey || now - lastPost > 700) {
                    lastKey = key; lastPost = now
                    Notifications.post(this@CloneService, Notifications.ID_JOB, builder(b))
                }
                val cur = b.items.getOrNull(b.current)
                // The install dialog can't open from the background: offer it as a heads-up notification.
                if (cur?.phase == JobPhase.WAITING_USER && !AppVisibility.visible && PendingConfirm.intent != null) {
                    if (lastConfirmFor != cur.params.clonePackage) {
                        lastConfirmFor = cur.params.clonePackage
                        val pi = PendingIntent.getActivity(
                            this@CloneService, 5, PendingConfirm.intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        Notifications.post(
                            this@CloneService, Notifications.ID_CONFIRM,
                            Notifications.base(this@CloneService, Notifications.CH_INSTALL)
                                .setContentTitle(getString(R.string.notif_confirm_title, cur.params.label))
                                .setContentText(getString(R.string.notif_confirm_body))
                                .setContentIntent(pi).setAutoCancel(true)
                                .setPriority(NotificationCompat.PRIORITY_HIGH),
                        )
                    }
                } else if (cur?.phase != JobPhase.WAITING_USER) {
                    Notifications.cancel(this@CloneService, Notifications.ID_CONFIRM)
                }
                // v1.4.0: one success / failure notification per clone (when Mi Cloner isn't on screen), clone icon as large icon
                b?.items?.forEach { it2 ->
                    if (it2.finished && announced.add(it2.params.clonePackage + "#" + it2.phase) && !AppVisibility.visible && (b.isSingle || it2.phase == JobPhase.FAILED || it2.phase == JobPhase.NOT_INSTALLED)) {
                        Notifications.postResult(this@CloneService, it2)
                    }
                }
                if (b.finished) {
                    Notifications.cancel(this@CloneService, Notifications.ID_CONFIRM)
                    runCatching { ClonesWidgetProvider.refresh(this@CloneService) }
                    if (!AppVisibility.visible && !b.isSingle) {
                        Notifications.post(
                            this@CloneService, Notifications.ID_JOB_DONE,
                            Notifications.base(this@CloneService, Notifications.CH_UPDATES)
                                .setContentTitle(getString(R.string.batch_done_title))
                                .setContentText(getString(R.string.batch_done_body, b.doneCount, b.items.size))
                                .setContentIntent(Notifications.openApp(this@CloneService, Notifications.OPEN_PROGRESS, 8))
                                .setAutoCancel(true),
                        )
                    }
                    stop()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun build(b: BatchState?): Notification = builder(b).build()

    private fun builder(b: BatchState?): NotificationCompat.Builder {
        val n = Notifications.base(this, Notifications.CH_JOBS)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(Notifications.openApp(this, Notifications.OPEN_PROGRESS, 6))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (b == null) return n.setContentTitle(getString(R.string.progress_building)).setProgress(0, 0, true)
        val cur = b.items.getOrNull(b.current)
        val title = if (b.isSingle) cur?.params?.label ?: getString(R.string.progress_building)
        else getString(
            if (b.inInstallPhase) R.string.batch_install_notif_title else R.string.batch_notif_title,
            (b.current + 1).coerceAtMost(b.items.size),
            b.items.size,
        )
        val pct = (b.overall * 100).toInt().coerceIn(0, 100)
        cur?.params?.let { p -> Notifications.largeIconFor(this, p)?.let { n.setLargeIcon(it) } }
        // v2.2.0: what the build is doing right now + time left, so a long game build never looks stuck
        val stage = cur?.takeIf { !it.finished && it.phase != JobPhase.QUEUED && it.phase != JobPhase.BUILT }?.let { j ->
            BuildProgress.stageLine(this, j)
        }
        val eta = cur?.let { j -> BuildProgress.etaText(this, BuildProgress.etaMs(j)) }
        val text = if (b.isSingle) stage ?: cur?.params?.label?.let { BuildProgress.line(this, it) } else BuildProgress.line(this, cur?.params?.label, stage)
        return n.setContentTitle(title)
            .setContentText(text)
            .setSubText(BuildProgress.line(this, getString(R.string.notif_progress_sub, pct), eta))
            .setProgress(1000, (b.overall * 1000).toInt(), false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
