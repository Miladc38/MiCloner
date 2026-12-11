package com.milad.micloner.ui.editor

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.milad.micloner.engine.AppVersionInfo
import com.milad.micloner.engine.VersionInfoLoader
import com.milad.micloner.engine.VersionState
import java.io.File

/**
 * v1.4.3: the "Version & SDK" card no longer waits for the full compatibility scan. PackageManager answers in
 * milliseconds; the binary manifest is then read in the background (Dispatchers.IO, timeout) for exact values.
 */
object VersionInfoLoad {
    private const val TAG = "MiClonerPerf"

    fun fromPackageManager(context: Context, src: SourceInfo): AppVersionInfo? {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val pi: PackageInfo = (if (src.fromFile) {
            val path = src.apks.firstOrNull()?.path ?: return null
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0)) else pm.getPackageArchiveInfo(path, 0)
        } else {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(src.packageName, PackageManager.PackageInfoFlags.of(0)) else pm.getPackageInfo(src.packageName, 0)
        }) ?: return null
        val ai = pi.applicationInfo ?: return null
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
        val libs = !src.fromFile && runCatching { File(ai.nativeLibraryDir ?: "").list()?.isNotEmpty() == true }.getOrDefault(false)
        return AppVersionInfo(
            versionName = pi.versionName,
            versionCode = code,
            minSdk = ai.minSdkVersion.takeIf { it > 0 } ?: 1,
            targetSdk = ai.targetSdkVersion.takeIf { it > 0 } ?: 1,
            compileSdk = if (Build.VERSION.SDK_INT >= 31) ai.compileSdkVersion.takeIf { it > 0 } else null,
            installLocation = pi.installLocation.takeIf { it >= 0 },
            // PackageManager only knows the resolved flag, so "on" is certain and "off" may be "not set"
            largeHeap = if (ai.flags and ApplicationInfo.FLAG_LARGE_HEAP != 0) true else null,
            supportsRtl = if (ai.flags and ApplicationInfo.FLAG_SUPPORTS_RTL != 0) true else null,
            extractNativeLibs = if (ai.flags and ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS != 0) true else null,
            hasNativeLibs = libs,
            exact = false,
        )
    }

    @Composable
    fun rememberState(src: SourceInfo, retry: Int): State<VersionState> {
        val context = LocalContext.current.applicationContext
        return produceState<VersionState>(VersionState.Loading, src, retry) {
            val t0 = System.nanoTime()
            VersionInfoLoader.load(src.apks, { fromPackageManager(context, src) }).collect { s ->
                value = s
                val ms = (System.nanoTime() - t0) / 1_000_000
                when (s) {
                    is VersionState.Ready -> Log.i(TAG, "version card ${src.packageName}: ${if (s.refining) "PackageManager" else "manifest"} in $ms ms")
                    is VersionState.Failed -> Log.w(TAG, "version card ${src.packageName}: failed in $ms ms: ${s.reason}")
                    VersionState.Loading -> Unit
                }
            }
        }
    }
}
