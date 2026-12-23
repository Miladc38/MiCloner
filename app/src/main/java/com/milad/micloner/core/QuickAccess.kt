package com.milad.micloner.core

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import com.milad.micloner.MainActivity
import com.milad.micloner.MiClonerApp
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * v1.4.0 #37 Quick Settings tile: "Clone updates" — shows how many clones are behind their original and opens
 * Mi Cloner's "Update clones" screen. (Android's guidance: a tile should act, not only launch an app — this one
 * jumps straight to the pending updates.)
 */
class UpdatesTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val graph = (application as MiClonerApp).graph
        val n = graph.updates.outdated.value.size
        tile.state = if (n > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_updates)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (n > 0) resources.getQuantityString(R.plurals.tile_updates_n, n, n) else getString(R.string.tile_up_to_date)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        tile.updateTile()
        graph.updates.refreshAsync(notify = false)
    }

    override fun onClick() {
        super.onClick()
        val i = Intent(this, MainActivity::class.java).putExtra(Notifications.EXTRA_OPEN, Notifications.OPEN_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 31, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(i)
        }
    }
}

/**
 * v1.4.0 #38 home-screen widget: the four most recently used / created clones, one tap to open (locked clones go
 * through the lock gate), plus a button that opens Mi Cloner.
 */
class ClonesWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val views = build(context)
                ids.forEach { mgr.updateAppWidget(it, views) }
            } finally { pending.finish() }
        }
    }

    companion object {
        private val SLOTS = listOf(
            Triple(R.id.w_slot0, R.id.w_icon0, R.id.w_label0), Triple(R.id.w_slot1, R.id.w_icon1, R.id.w_label1),
            Triple(R.id.w_slot2, R.id.w_icon2, R.id.w_label2), Triple(R.id.w_slot3, R.id.w_icon3, R.id.w_label3),
        )

        /** Called after a clone is built or removed so the widget follows. */
        fun refresh(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = runCatching { mgr.getAppWidgetIds(ComponentName(context, ClonesWidgetProvider::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            context.sendBroadcast(Intent(context, ClonesWidgetProvider::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
        }

        private suspend fun build(context: Context): RemoteViews {
            val graph = (context.applicationContext as MiClonerApp).graph
            val pm = context.packageManager
            val records: List<CloneRecord> = runCatching { graph.clones.clones.first() }.getOrDefault(emptyList())
                .filter { r -> runCatching { pm.getApplicationInfo(r.clonePackage, 0) }.isSuccess }
                .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                .take(4)
            val v = RemoteViews(context.packageName, R.layout.widget_clones)
            v.setOnClickPendingIntent(R.id.w_header, PendingIntent.getActivity(context, 40,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
            v.setViewVisibility(R.id.w_empty, if (records.isEmpty()) View.VISIBLE else View.GONE)
            SLOTS.forEachIndexed { i, (slot, icon, label) ->
                val r = records.getOrNull(i)
                if (r == null) { v.setViewVisibility(slot, View.GONE); return@forEachIndexed }
                v.setViewVisibility(slot, View.VISIBLE)
                v.setTextViewText(label, r.label)
                val px = (48 * context.resources.displayMetrics.density).toInt()
                runCatching { pm.getApplicationIcon(r.clonePackage).toBitmap(px, px) }.getOrNull()?.let { v.setImageViewBitmap(icon, it) }
                val launch = if (r.locked) LockShortcuts.gateIntent(context, r.clonePackage)
                             else pm.getLaunchIntentForPackage(r.clonePackage)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launch != null) v.setOnClickPendingIntent(slot, PendingIntent.getActivity(context, 41 + i, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            return v
        }
    }
}

/**
 * v1.4.0 #12 extra launcher shortcuts: pin a home-screen shortcut to one of a clone's **exported** activities
 * (App Cloner "Add launcher icon shortcuts", App Manager "Create shortcut of activity"). Non-exported activities
 * can't be started by the launcher, so they are not offered.
 */
object ActivityShortcuts {
    data class Entry(val name: String, val label: String, val isLauncher: Boolean)

    fun exportedActivities(context: Context, clonePackage: String): List<Entry> {
        val pm = context.packageManager
        val pi = runCatching {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(clonePackage, PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageInfo(clonePackage, PackageManager.GET_ACTIVITIES)
        }.getOrNull() ?: return emptyList()
        val launcher = pm.getLaunchIntentForPackage(clonePackage)?.component?.className
        return pi.activities.orEmpty()
            .filter { it.exported && it.enabled && it.permission == null }
            .map { a: ActivityInfo ->
                val l = runCatching { a.loadLabel(pm).toString() }.getOrDefault("").ifBlank { a.name.substringAfterLast('.') }
                Entry(a.name, l, a.name == launcher)
            }
            .distinctBy { it.name }
            .sortedWith(compareBy({ !it.isLauncher }, { it.label.lowercase() }))
    }

    /** Asks the launcher to pin the shortcut; false when the launcher doesn't support pinning. */
    fun pin(context: Context, clonePackage: String, cloneLabel: String, e: Entry): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val pm = context.packageManager
        val icon = runCatching {
            val px = (72 * context.resources.displayMetrics.density).toInt()
            IconCompat.createWithBitmap(pm.getActivityIcon(ComponentName(clonePackage, e.name)).toBitmap(px, px))
        }.getOrElse { IconCompat.createWithResource(context, R.mipmap.ic_launcher) }
        val intent = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(clonePackage, e.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val label = if (e.isLauncher) cloneLabel else "$cloneLabel · ${e.label}"
        val info = ShortcutInfoCompat.Builder(context, "act_${clonePackage}_${e.name.hashCode()}")
            .setShortLabel(label.take(24)).setLongLabel(label).setIcon(icon).setIntent(intent).build()
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }
}
