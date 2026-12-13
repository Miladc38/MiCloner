package com.milad.micloner.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Collator
import java.util.Locale

@Immutable
data class InstalledApp(
    val packageName: String,
    val label: String,
    val versionCode: Long,
    val versionName: String?,
    val isSystem: Boolean,
    val sourceDir: String,
    val splitSourceDirs: List<String>,
    val targetSdk: Int,
    val enabled: Boolean,
    /** PackageInfo.lastUpdateTime — the cache key for labels and icons. */
    val lastUpdateTime: Long = 0,
    /** v1.4.0: PackageInfo.firstInstallTime (Apps sort "recently installed"). */
    val firstInstallTime: Long = 0,
) {
    val apkFiles: List<File> get() = listOf(File(sourceDir)) + splitSourceDirs.map(::File)
    val isSplit: Boolean get() = splitSourceDirs.isNotEmpty()
    /** Computed on demand (stat of every APK), never at list time. */
    val sizeBytes: Long get() = apkFiles.sumOf { runCatching { it.length() }.getOrDefault(0L) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("p", packageName); put("l", label); put("vc", versionCode); put("vn", versionName ?: JSONObject.NULL)
        put("s", isSystem); put("d", sourceDir); put("sp", JSONArray(splitSourceDirs)); put("t", targetSdk)
        put("e", enabled); put("u", lastUpdateTime); put("fi", firstInstallTime)
    }

    companion object {
        fun fromJson(o: JSONObject) = InstalledApp(
            packageName = o.getString("p"),
            label = o.getString("l"),
            versionCode = o.optLong("vc"),
            versionName = if (o.isNull("vn")) null else o.optString("vn"),
            isSystem = o.optBoolean("s"),
            sourceDir = o.getString("d"),
            splitSourceDirs = o.optJSONArray("sp")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            targetSdk = o.optInt("t"),
            enabled = o.optBoolean("e", true),
            lastUpdateTime = o.optLong("u"),
            firstInstallTime = o.optLong("fi", o.optLong("u")),
        )
    }
}

/**
 * Installed-app repository, Launcher3-style:
 *  - the last list (labels + flags) is cached on disk and published instantly at process start;
 *  - a background refresh does ONE bulk getInstalledPackages(0) + ONE launcher-activity query,
 *    reuses cached labels when lastUpdateTime and locale are unchanged, and loads the rest in parallel
 *    (bounded), publishing in chunks on a true cold start;
 *  - package add/remove/replace broadcasts trigger a debounced refresh;
 *  - icons are rendered once at display size, kept in a byte-sized memory LRU and a WebP disk cache.
 * Timing is logged under the tag "MiClonerPerf".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InstalledApps(private val context: Context, private val scope: CoroutineScope) {
    private val pm: PackageManager = context.packageManager
    private val io = Dispatchers.IO.limitedParallelism(4)
    private val iconIo = Dispatchers.IO.limitedParallelism(4)
    private val refreshLock = Mutex()
    private val cacheFile = File(context.filesDir, "app-list-cache.json")
    private val iconDir = File(context.cacheDir, "app-icons").apply { mkdirs() }

    private val _apps = MutableStateFlow<List<InstalledApp>?>(null)
    /** null until the first (cached or fresh) list is known. */
    val apps: StateFlow<List<InstalledApp>?> = _apps.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    @Volatile private var byPackage: Map<String, InstalledApp> = emptyMap()
    @Volatile private var labelLocale: String? = null
    private var receiverJob: Job? = null

    /** Called once from AppGraph: publish the disk cache, then refresh, then watch package changes. */
    /** Called after a package add/remove/replace broadcast was processed. */
    @Volatile var onPackagesChanged: (() -> Unit)? = null

    fun start() {
        scope.launch(Dispatchers.IO) {
            val t0 = SystemClock.elapsedRealtime()
            readCache()?.let { publish(it) }
            Log.i(TAG, "cache read: ${_apps.value?.size ?: 0} apps in ${SystemClock.elapsedRealtime() - t0} ms")
            refresh()
        }
        registerPackageReceiver()
    }

    /** Waits for a complete list (used by the Sandbox picker). */
    suspend fun load(): List<InstalledApp> {
        if (_apps.value == null || _refreshing.value) _refreshing.first { !it }
        return _apps.value ?: refresh()
    }

    /** Re-reads labels when the UI language changed since they were cached. */
    fun refreshIfLocaleChanged() {
        if (labelLocale != null && labelLocale != currentLocale()) scope.launch { refresh() }
    }

    suspend fun refresh(): List<InstalledApp> = refreshLock.withLock {
        withContext(Dispatchers.IO) {
            _refreshing.value = true
            try { doRefresh() } finally { _refreshing.value = false }
        }
    }

    private suspend fun doRefresh(): List<InstalledApp> {
        val t0 = SystemClock.elapsedRealtime()
        val locale = currentLocale()
        val cached = if (labelLocale == locale) byPackage else emptyMap()

        // 1 binder call for every package (versionCode/name + lastUpdateTime + ApplicationInfo).
        val packages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= 33)
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") pm.getInstalledPackages(0)
        // 1 binder call for the set of packages with a launcher entry (replaces N getLaunchIntentForPackage calls).
        val launchable: Set<String> = runCatching {
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(i, PackageManager.ResolveInfoFlags.of(0))
            else @Suppress("DEPRECATION") pm.queryIntentActivities(i, 0)
            list.mapTo(HashSet()) { it.activityInfo.packageName }
        }.getOrDefault(emptySet())
        val t1 = SystemClock.elapsedRealtime()

        val wanted = packages.filter { pi ->
            val ai = pi.applicationInfo ?: return@filter false
            if (pi.packageName == context.packageName) return@filter false
            // System apps without a launcher entry are just noise for a cloner.
            !ai.isSystemApp() || pi.packageName in launchable
        }

        var reused = 0
        val ready = ArrayList<InstalledApp>(wanted.size)
        val needLabel = ArrayList<PackageInfo>()
        for (pi in wanted) {
            val old = cached[pi.packageName]
            if (old != null && old.lastUpdateTime == pi.lastUpdateTime && old.lastUpdateTime != 0L) {
                ready += toApp(pi, old.label); reused++
            } else needLabel += pi
        }

        val coldStart = _apps.value == null
        if (needLabel.isNotEmpty()) {
            // Parallel label loading, bounded to 4 workers; on a cold start publish progressively.
            val chunks = needLabel.chunked(if (coldStart) 40 else 400)
            for (chunk in chunks) {
                val part = coroutineScopeMap(chunk) { pi ->
                    toApp(pi, runCatching { pi.applicationInfo!!.loadLabel(pm).toString() }.getOrNull()?.ifBlank { null } ?: pi.packageName)
                }
                ready += part
                if (coldStart && chunks.size > 1) publish(sorted(ready))
            }
        }
        val result = sorted(ready)
        labelLocale = locale
        publish(result)
        val t2 = SystemClock.elapsedRealtime()
        writeCache(result, locale)
        Log.i(TAG, "refresh: ${packages.size} pkgs, ${result.size} shown; PM ${t1 - t0} ms, labels ${needLabel.size} loaded / $reused reused, " +
            "total ${t2 - t0} ms (cache write ${SystemClock.elapsedRealtime() - t2} ms)")
        pruneIconCache(result)
        return result
    }

    private suspend fun <T, R> coroutineScopeMap(items: List<T>, f: (T) -> R): List<R> =
        kotlinx.coroutines.coroutineScope { items.map { async(io) { f(it) } }.awaitAll() }

    private fun sorted(list: List<InstalledApp>): List<InstalledApp> {
        val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        return list.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private fun publish(list: List<InstalledApp>) {
        byPackage = list.associateBy { it.packageName }
        _apps.value = list
    }

    private fun toApp(pi: PackageInfo, label: String): InstalledApp {
        val ai = pi.applicationInfo!!
        return InstalledApp(
            packageName = pi.packageName,
            label = label,
            versionCode = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong(),
            versionName = pi.versionName,
            isSystem = ai.isSystemApp(),
            sourceDir = ai.sourceDir ?: "",
            splitSourceDirs = ai.splitSourceDirs?.toList() ?: emptyList(),
            targetSdk = ai.targetSdkVersion,
            enabled = ai.enabled,
            lastUpdateTime = pi.lastUpdateTime,
            firstInstallTime = pi.firstInstallTime,
        )
    }

    private fun ApplicationInfo.isSystemApp() = flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    private fun currentLocale(): String = Locale.getDefault().toLanguageTag()

    // ---- disk cache -------------------------------------------------------------------------

    private fun readCache(): List<InstalledApp>? = runCatching {
        if (!cacheFile.isFile) return null
        val root = JSONObject(cacheFile.readText())
        if (root.optInt("v") != CACHE_VERSION) return null
        labelLocale = root.optString("locale")
        val a = root.getJSONArray("apps")
        List(a.length()) { InstalledApp.fromJson(a.getJSONObject(it)) }
    }.getOrNull()

    private fun writeCache(list: List<InstalledApp>, locale: String) = runCatching {
        val root = JSONObject().put("v", CACHE_VERSION).put("locale", locale)
            .put("apps", JSONArray().apply { list.forEach { put(it.toJson()) } })
        val tmp = File(cacheFile.path + ".tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(cacheFile)
    }

    // ---- package changes --------------------------------------------------------------------

    /** v2.3.0 a package was removed (not an update); set by [AppGraph]. */
    @Volatile var onPackageRemoved: ((String) -> Unit)? = null

    private fun registerPackageReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                // v1.7.2 #4: a removed clone takes its home-screen shortcuts with it
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                    intent.data?.schemeSpecificPart?.let { p -> scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { CloneShortcuts.forget(context, p) } } }
                    // v2.3.0 a clone uninstalled outside Mi Cloner leaves the list while the app is open
                    intent.data?.schemeSpecificPart?.let { p -> onPackageRemoved?.invoke(p) }
                }
                receiverJob?.cancel()
                receiverJob = scope.launch { delay(400); refresh(); onPackagesChanged?.invoke() } // debounce bursts (installs of several splits)
            }
        }
        runCatching { ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED) }
    }

    // ---- single-app queries (editor / clones) -----------------------------------------------

    fun get(packageName: String): InstalledApp? = runCatching {
        val pi = packageInfo(packageName, 0) ?: return null
        toApp(pi, byPackage[packageName]?.takeIf { it.lastUpdateTime == pi.lastUpdateTime }?.label
            ?: pi.applicationInfo!!.loadLabel(pm).toString().ifBlank { packageName })
    }.getOrNull()

    fun isInstalled(packageName: String) = packageInfo(packageName, 0) != null

    private fun packageInfo(pkg: String, flags: Int): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, flags)
    }.getOrNull()

    fun requestedPermissions(pkg: String): List<String> =
        packageInfo(pkg, PackageManager.GET_PERMISSIONS)?.requestedPermissions?.toList()?.distinct() ?: emptyList()

    /** Full drawable (editor needs the real adaptive icon). */
    fun icon(pkg: String): Drawable? = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()

    // ---- icons ------------------------------------------------------------------------------

    private val memIcons = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 12).toInt().coerceAtMost(48 shl 20)) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private fun iconKey(pkg: String, px: Int) = "$pkg@$px"

    /** Synchronous memory-cache peek, so recycled grid cells draw the icon in their first frame. */
    fun cachedIcon(pkg: String, px: Int): Bitmap? = memIcons.get(iconKey(pkg, px))

    /** Icon rendered at [px]×[px]: memory LRU → WebP disk cache (keyed by lastUpdateTime) → PackageManager. */
    suspend fun iconBitmap(pkg: String, px: Int): Bitmap? {
        memIcons.get(iconKey(pkg, px))?.let { return it }
        return withContext(iconIo) {
            memIcons.get(iconKey(pkg, px))?.let { return@withContext it }
            val stamp = byPackage[pkg]?.lastUpdateTime ?: 0L
            val disk = if (stamp != 0L) File(iconDir, "${pkg}_${stamp}_$px.webp") else null
            val fromDisk = disk?.takeIf { it.isFile }?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
            val bmp = fromDisk ?: runCatching { pm.getApplicationIcon(pkg).toBitmap(px, px, Bitmap.Config.ARGB_8888) }.getOrNull()
                ?.also { b -> if (disk != null) writeIcon(disk, b) }
            bmp?.also { memIcons.put(iconKey(pkg, px), it) }
        }
    }

    private fun writeIcon(f: File, b: Bitmap) = runCatching {
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        val tmp = File(f.path + ".tmp")
        tmp.outputStream().use { b.compress(fmt, 100, it) }
        tmp.renameTo(f)
    }

    private fun pruneIconCache(list: List<InstalledApp>) = runCatching {
        val live = list.mapTo(HashSet()) { "${it.packageName}_${it.lastUpdateTime}_" }
        iconDir.listFiles()?.forEach { f -> if (live.none { f.name.startsWith(it) }) f.delete() }
    }

    fun permissionLabel(perm: String): String? = runCatching {
        pm.getPermissionInfo(perm, 0).loadLabel(pm).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() && it != perm }

    fun isDangerous(perm: String): Boolean = runCatching {
        val info = pm.getPermissionInfo(perm, 0)
        val base = if (Build.VERSION.SDK_INT >= 28) info.protection else @Suppress("DEPRECATION") info.protectionLevel and 0xf
        base == android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
    }.getOrDefault(false)

    fun launch(pkg: String): Boolean {
        val i = pm.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(i); true }.getOrDefault(false)
    }

    companion object {
        const val TAG = "MiClonerPerf"
        private const val CACHE_VERSION = 1
    }
}
