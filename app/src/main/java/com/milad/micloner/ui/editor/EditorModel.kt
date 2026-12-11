package com.milad.micloner.ui.editor

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.IconRenderer
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.PackageNames
import com.milad.micloner.ui.EditorSource
import java.io.File

/** Everything the editor needs about the app being cloned. */
class SourceInfo(
    val packageName: String,
    val label: String,
    val apks: List<File>,
    val versionCode: Long,
    val versionName: String?,
    val icon: Drawable?,
    val permissions: List<String>,
    val fromFile: Boolean,
    val record: CloneRecord?,
    /** targetSdk of the original (Build.* changes are locked on Android 17+ for targetSdk ≥ 37). */
    val targetSdk: Int = 0,
) {
    /** Icon as the launcher shows it (system mask applied). */
    val maskedBitmap: Bitmap? by lazy { icon?.let { IconRenderer.drawableToBitmap(it) } }
    /** Full-bleed layers of an adaptive icon (so our own shape mask can be applied). */
    val fullBleedBitmap: Bitmap? by lazy {
        (icon as? AdaptiveIconDrawable)?.let { IconRenderer.drawableToBitmap(it, fullBleed = true) }
    }
    /** v1.5.0 #63: adaptive foreground only (for the background designer). */
    val foregroundBitmap: Bitmap? by lazy { icon?.let { IconRenderer.foregroundOnly(it) } }
}

object EditorLoader {
    fun load(graph: AppGraph, context: Context, source: EditorSource): SourceInfo? = when (source) {
        is EditorSource.Installed -> installed(graph, source.packageName, null)
        is EditorSource.Rebuild -> installed(graph, source.record.sourcePackage, source.record)
        is EditorSource.ApkFile -> fromFile(context, source)
    }

    private fun installed(graph: AppGraph, pkg: String, record: CloneRecord?): SourceInfo? {
        val app = graph.apps.get(pkg) ?: return null
        return SourceInfo(
            packageName = app.packageName,
            label = app.label,
            apks = app.apkFiles,
            versionCode = app.versionCode,
            versionName = app.versionName,
            icon = graph.apps.icon(pkg),
            permissions = graph.apps.requestedPermissions(pkg),
            fromFile = false,
            record = record,
            targetSdk = runCatching { graph.context.packageManager.getApplicationInfo(pkg, 0).targetSdkVersion }.getOrDefault(0),
        )
    }

    private fun fromFile(context: Context, src: EditorSource.ApkFile): SourceInfo {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val pi = if (Build.VERSION.SDK_INT >= 33)
            pm.getPackageArchiveInfo(src.file.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        else pm.getPackageArchiveInfo(src.file.path, PackageManager.GET_PERMISSIONS)
        val ai = pi?.applicationInfo?.apply { sourceDir = src.file.path; publicSourceDir = src.file.path }
        val label = ai?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() && it != src.info.packageName }
            ?: src.info.label ?: src.info.packageName
        return SourceInfo(
            packageName = src.info.packageName,
            label = label,
            apks = listOf(src.file) + src.splits,
            versionCode = src.info.versionCode.toLong(),
            versionName = src.info.versionName,
            icon = ai?.let { runCatching { it.loadIcon(pm) }.getOrNull() },
            permissions = (pi?.requestedPermissions?.toList() ?: src.info.usesPermissions).distinct(),
            fromFile = true,
            record = null,
            targetSdk = src.info.targetSdk,
        )
    }

    /** Lowest clone number whose package is neither installed nor recorded. */
    fun nextIndex(graph: AppGraph, pkg: String, records: List<CloneRecord>): Int {
        val taken = records.map { it.clonePackage }.toSet()
        var i = 1
        while (PackageNames.cloneName(pkg, i) in taken || graph.apps.isInstalled(PackageNames.cloneName(pkg, i))) i++
        return i
    }
}
