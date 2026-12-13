package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.data.CloneRepository
import com.milad.micloner.data.GroupRepository
import com.milad.micloner.data.PresetRepository
import com.milad.micloner.data.SettingsRepository
import com.milad.micloner.data.TemplateRepository
import com.milad.micloner.engine.SigningKey
import com.milad.micloner.installer.SessionInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.security.SecureRandom

/** Tiny manual DI container, created once in [com.milad.micloner.MiClonerApp]. */
class AppGraph(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Starts loading the cached app list right at process start (before the first frame). */
    val apps = InstalledApps(context, scope).also { it.start() }
    val clones = CloneRepository(context)
    val settings = SettingsRepository(context)
    val groups = GroupRepository(context)
    val presets = PresetRepository(context)
    val templates = TemplateRepository(context)
    /** v1.3.2 clone discovery from the clones themselves (research/10). */
    val recovery by lazy { com.milad.micloner.core.recovery.Recovery(this) }
    val installer = SessionInstaller(context)
    /** v1.7.2: only the old work profile's cleanup is left of the Sandbox. */
    val legacyProfile = com.milad.micloner.sandbox.LegacyProfile(context)
    val coordinator by lazy { CloneCoordinator(this) }
    /** v1.3.2 fixed signing keys (+ read-only old keys from 1.0–1.3.1). */
    val cloneKeys: CloneKeys by lazy {
        CloneKeys(File(context.filesDir, "keys/clones"), File(context.filesDir, "keys/clones.p12"), ::keystorePassword)
    }
    val data by lazy { com.milad.micloner.core.data.AppDataManager(this) }
    val shizukuInstaller by lazy { com.milad.micloner.installer.ShizukuInstaller(context) }
    /** v1.5.0 settings (root channel, text size, themes, launcher icon, dashboard, backup format). */
    val v150 by lazy { V150Prefs(context) }

    /** Clone uninstall: silent through Shizuku when allowed, else the system dialog. */
    suspend fun uninstallClone(pkg: String): Boolean {
        val s = settings.settings.first()
        if (s.useShizuku && com.milad.micloner.installer.ShizukuBridge.isReady) {
            if (shizukuInstaller.uninstall(pkg)) return true
        } else if (s.useShizuku && com.milad.micloner.installer.Privileged.rootReady) {
            if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.milad.micloner.installer.RootInstaller(context).uninstall(pkg) }.getOrDefault(false) }) return true
        }
        return installer.uninstall(pkg)
    }
    val updates by lazy { UpdateMonitor(this) }

    init {
        // Original updated while we're alive -> re-check clones (debounced inside InstalledApps).
        apps.onPackagesChanged = { updates.refreshAsync(); recovery.discoverAsync("package change") }
        apps.onPackageRemoved = { pkg -> scope.launch { runCatching { CloneAutoRemove.onPackageRemoved(this@AppGraph, pkg) } } }
    }

    /** v1.3.2: Mi Cloner's fixed shared key (same on every phone, nothing stored). */
    fun signingKey(): SigningKey = com.milad.micloner.engine.FixedKeys.shared()

    val iconsDir: File get() = File(context.filesDir, "icons").apply { mkdirs() }
    val workDir: File get() = File(context.cacheDir, "clone-work").apply { mkdirs() }

    private fun keystorePassword(): CharArray {
        val f = File(context.filesDir, "keys/.pw").apply { parentFile?.mkdirs() }
        if (!f.isFile) {
            val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
            f.writeText(android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
        }
        return f.readText().trim().toCharArray()
    }
}
