package com.milad.micloner.core.identity

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.DiagnosticsLog
import com.milad.micloner.engine.DeviceCatalog
import com.milad.micloner.engine.DeviceIdentity
import com.milad.micloner.engine.IdentityGenerator
import com.milad.micloner.engine.StubInjector
import kotlinx.coroutines.flow.first
import java.util.zip.ZipFile

/**
 * v1.3 device profiles (research/07 B.5). The canonical copy of a clone's profile is `assets/micloner/identity.json`
 * inside the installed clone; Mi Cloner mirrors it in the CloneRecord and in .micloner backups. After a Mi Cloner
 * reinstall (or restoring an older backup) [sync] takes the profile back from each installed clone's APK.
 */
object IdentityRegistry {
    @Volatile private var catalogCache: DeviceCatalog? = null

    fun catalog(context: Context): DeviceCatalog = catalogCache ?: synchronized(this) {
        catalogCache ?: context.assets.open("devices/devices.json").use { DeviceCatalog.parse(it) }.also { catalogCache = it }
    }

    val realRelease: String get() = Build.VERSION.RELEASE ?: ""
    val realBuildId: String get() = Build.ID ?: ""

    /** Profile baked into an installed clone (any app can read installed APKs), or null. */
    fun readFromApk(context: Context, pkg: String): DeviceIdentity? = runCatching {
        val ai = context.packageManager.getApplicationInfo(pkg, 0)
        ZipFile(ai.sourceDir).use { z ->
            val e = z.getEntry(DeviceIdentity.ASSET_PATH) ?: return null
            DeviceIdentity.fromJson(z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) })
        }
    }.getOrNull()

    /** Installed packages that carry a Mi Cloner device profile (meta-data micloner.profile). */
    fun installedWithProfile(context: Context): List<String> = runCatching {
        context.packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { it.metaData?.containsKey(StubInjector.META_PROFILE) == true }.map { it.packageName }
    }.getOrDefault(emptyList())

    /** Every profile Mi Cloner knows: records + installed clones (for the clash check). */
    suspend fun known(graph: AppGraph, exceptPackage: String? = null): List<DeviceIdentity> {
        val out = LinkedHashMap<String, DeviceIdentity>()
        for (r in graph.clones.clones.first()) {
            if (r.clonePackage == exceptPackage) continue
            r.identityJson?.let(DeviceIdentity::fromJson)?.let { out[it.seedHex] = it }
        }
        for (pkg in installedWithProfile(graph.context)) {
            if (pkg == exceptPackage) continue
            readFromApk(graph.context, pkg)?.let { out[it.seedHex] = it }
        }
        return out.values.toList()
    }

    /** New unique profile; [model] null = random model of [brand]. */
    suspend fun generate(graph: AppGraph, brand: String, model: String?, exceptPackage: String? = null): DeviceIdentity =
        IdentityGenerator.generateUnique(catalog(graph.context), brand, model, realRelease, realBuildId, known(graph, exceptPackage))

    /** Same seed, fingerprint rebuilt with this phone's current Android release / build id. */
    fun refresh(context: Context, identity: DeviceIdentity): DeviceIdentity =
        runCatching { IdentityGenerator.refresh(identity, catalog(context), realRelease, realBuildId) }.getOrDefault(identity)

    /** Installed clone APK wins over the record (canonical copy). Returns how many records changed. */
    suspend fun sync(graph: AppGraph): Int {
        var n = 0
        for (r in graph.clones.clones.first()) {
            val fromApk = readFromApk(graph.context, r.clonePackage) ?: continue
            val mine = r.identityJson?.let(DeviceIdentity::fromJson)
            if (mine?.seedHex != fromApk.seedHex) {
                graph.clones.update(r.clonePackage) { it.copy(identityJson = fromApk.toJson()) }
                n++
            }
        }
        if (n > 0) DiagnosticsLog.event(graph.context, "identity", "recovered $n device profile(s) from installed clones")
        return n
    }
}
