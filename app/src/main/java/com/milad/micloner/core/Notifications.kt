package com.milad.micloner.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.milad.micloner.MainActivity
import com.milad.micloner.R

/** Notification channels + helpers. */
object Notifications {
    const val CH_JOBS = "jobs"
    const val CH_UPDATES = "updates"
    const val CH_INSTALL = "install"
    const val ID_JOB = 41
    const val ID_JOB_DONE = 42
    const val ID_CONFIRM = 43
    const val ID_DATA = 44
    const val ID_DATA_DONE = 45
    const val OPEN_DATA = "data"
    const val EXTRA_OPEN = "open"
    const val OPEN_UPDATES = "updates"
    const val OPEN_PROGRESS = "progress"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_JOBS, context.getString(R.string.ch_jobs), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CH_UPDATES, context.getString(R.string.ch_updates), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_INSTALL, context.getString(R.string.ch_install), NotificationManager.IMPORTANCE_HIGH),
            )
        )
    }

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun openApp(context: Context, open: String, req: Int): PendingIntent = PendingIntent.getActivity(
        context, req,
        Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, open).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    @Suppress("MissingPermission")
    fun post(context: Context, id: Int, builder: NotificationCompat.Builder) {
        if (canPost(context)) runCatching { NotificationManagerCompat.from(context).notify(id, builder.build()) }
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    const val ID_RESULT_BASE = 5000

    private val iconCache = android.util.LruCache<String, android.graphics.Bitmap>(8)

    /** Large icon for a clone notification: the clone's custom icon, else the installed clone's / source app's icon. */
    fun largeIconFor(context: Context, p: CloneParams): android.graphics.Bitmap? {
        p.icon?.let { return it }
        iconCache.get(p.clonePackage)?.let { return it }
        val pm = context.packageManager
        val d = runCatching { pm.getApplicationIcon(p.clonePackage) }.getOrNull()
            ?: runCatching { pm.getApplicationIcon(p.sourcePackage) }.getOrNull() ?: return null
        val px = (64 * context.resources.displayMetrics.density).toInt().coerceAtLeast(96)
        val bmp = runCatching { d.toBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        iconCache.put(p.clonePackage, bmp)
        return bmp
    }

    /** v1.4.0: polished result notification (green check for success, red for failure) with the clone icon. */
    fun postResult(context: Context, job: CloneJobState) {
        val ok = job.phase == JobPhase.DONE
        val p = job.params
        if (job.phase == JobPhase.NOT_INSTALLED) {
            // v2.2.1 built fine, the user cancelled the install dialog: a neutral note, not a red failure
            val n = base(context, CH_UPDATES)
                .setContentTitle(context.getString(R.string.notif_clone_built_title, p.label))
                .setContentText(context.getString(R.string.notif_clone_built_body))
                .setContentIntent(openApp(context, OPEN_PROGRESS, 9 + (p.clonePackage.hashCode() and 0xff)))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setAutoCancel(true)
            largeIconFor(context, p)?.let { n.setLargeIcon(it) }
            post(context, ID_RESULT_BASE + (p.clonePackage.hashCode() and 0x3ff), n)
            return
        }
        if (ok) iconCache.remove(p.clonePackage) // pick up the installed clone's real icon
        val b = base(context, CH_UPDATES)
            .setColor(if (ok) 0xFF1E8E3E.toInt() else 0xFFD93025.toInt())
            .setContentTitle(context.getString(if (ok) R.string.notif_clone_done_title else R.string.notif_clone_failed_title, p.label))
            .setContentText(if (ok) context.getString(R.string.notif_clone_done_body) else (job.errorDetail?.take(160) ?: context.getString(R.string.notif_clone_failed_body)))
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                if (ok) context.getString(R.string.notif_clone_done_body)
                else listOfNotNull(job.errorDetail?.take(400), context.getString(R.string.notif_clone_failed_body)).joinToString("\n")))
            .setContentIntent(openApp(context, OPEN_PROGRESS, 9 + (p.clonePackage.hashCode() and 0xff)))
            .setCategory(if (ok) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
        largeIconFor(context, p)?.let { b.setLargeIcon(it) }
        post(context, ID_RESULT_BASE + (p.clonePackage.hashCode() and 0x3ff), b)
    }

    fun base(context: Context, channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2E4AA8.toInt())
}

/** Whether a Mi Cloner activity is on screen (system install dialogs can only be started from the foreground). */
object AppVisibility {
    @Volatile var resumed: Int = 0
    val visible get() = resumed > 0
}
