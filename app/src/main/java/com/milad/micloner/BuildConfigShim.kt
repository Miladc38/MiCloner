package com.milad.micloner

import android.content.Context
import android.os.Build

/** Version info without enabling BuildConfig generation. */
object BuildConfigShim {
    fun versionName(context: Context): String = runCatching {
        val pi = if (Build.VERSION.SDK_INT >= 33)
            context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0)
        pi.versionName ?: "1.0.0"
    }.getOrDefault("1.0.0")
    fun versionCode(context: Context): Long = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }.getOrDefault(0L)
}
