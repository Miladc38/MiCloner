package com.milad.micloner.core.data

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.milad.micloner.MiClonerApp
import com.milad.micloner.R
import com.milad.micloner.core.AppVisibility
import com.milad.micloner.core.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps export/import alive in the background with a progress notification. */
class AppDataService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as MiClonerApp).graph
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, Notifications.ID_DATA, builder(null).build(), type) }
            .onFailure { stopSelf(); return START_NOT_STICKY }
        watcher?.cancel()
        watcher = scope.launch {
            var last = 0L
            graph.data.job.collect { j ->
                if (j == null || !j.running) {
                    if (j != null && j.finished && !AppVisibility.visible) {
                        Notifications.post(
                            this@AppDataService, Notifications.ID_DATA_DONE,
                            Notifications.base(this@AppDataService, Notifications.CH_UPDATES)
                                .setContentTitle(getString(if (j.phase == DataPhase.DONE) R.string.data_notif_done else R.string.data_notif_failed, j.label))
                                .setContentIntent(Notifications.openApp(this@AppDataService, Notifications.OPEN_DATA, 11))
                                .setAutoCancel(true),
                        )
                    }
                    ServiceCompat.stopForeground(this@AppDataService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                val now = System.currentTimeMillis()
                if (now - last > 500) {
                    last = now
                    Notifications.post(this@AppDataService, Notifications.ID_DATA, builder(j))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun builder(j: DataJob?): NotificationCompat.Builder {
        val n = Notifications.base(this, Notifications.CH_JOBS)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(Notifications.openApp(this, Notifications.OPEN_DATA, 10))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (j == null) return n.setContentTitle(getString(R.string.data_title)).setProgress(0, 0, true)
        val title = when (j.kind) {
            DataKind.EXPORT, DataKind.BATCH_EXPORT -> getString(R.string.data_notif_exporting, j.label)
            DataKind.IMPORT -> getString(R.string.data_notif_importing, j.label)
            DataKind.UNDO -> getString(R.string.data_notif_undoing, j.label)
            DataKind.CREATE_FROM -> getString(R.string.mkd_notif, j.label)
        }
        n.setContentTitle(title)
        if (j.batchTotal > 1) n.setSubText("${j.batchIndex + 1}/${j.batchTotal}")
        return if (j.progress != null || j.totalBytes > 0 || j.totalFiles > 0) n.setProgress(1000, (j.fraction * 1000).toInt(), false) else n.setProgress(0, 0, true)
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
