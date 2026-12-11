package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import java.io.File

/** v1.3: read-only pre-scan of the original's manifest so the editor can say "no effect for this app" honestly. */
data class ManifestScan(
    val targetSdk: Int,
    val hasShare: Boolean,
    val hasProcessText: Boolean,
    val hasShortcuts: Boolean,
    val hasWidgets: Boolean,
    val hasTiles: Boolean,
    val hasNetworkSecurityConfig: Boolean,
    val hasBootReceiver: Boolean,
    val locales: List<String>,
) {
    companion object {
        fun scan(apks: List<File>): ManifestScan? = runCatching {
            var share = false; var text = false; var sc = false; var widgets = false; var tiles = false; var nsc = false; var boot = false
            var target = 0
            val locales = java.util.TreeSet<String>()
            for ((i, f) in apks.withIndex()) {
                val m = SafeApk.load(f)
                try {
                    m.setLoadDefaultFramework(false)
                    val man = m.androidManifest ?: continue
                    if (i == 0) {
                        target = man.targetSdkVersion ?: 0
                        nsc = man.applicationElement?.searchAttributeByResourceId(CloneOptionsPatcher.ID_NETWORK_SECURITY_CONFIG) != null
                        boot = man.usesPermissions?.contains("android.permission.RECEIVE_BOOT_COMPLETED") == true
                    }
                    val app = man.applicationElement ?: continue
                    for (c in app.recursiveElements().asSequence().toList()) {
                        when (c.name) {
                            "action" -> when (c.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString) {
                                "android.intent.action.SEND", "android.intent.action.SEND_MULTIPLE" -> share = true
                                "android.intent.action.PROCESS_TEXT" -> text = true
                                "android.service.quicksettings.action.QS_TILE" -> tiles = true
                            }
                            "meta-data" -> when (c.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString) {
                                "android.app.shortcuts" -> sc = true
                                "android.appwidget.provider" -> widgets = true
                            }
                        }
                    }
                } finally { runCatching { m.close() } }
                java.util.zip.ZipFile(f).use { z -> z.getEntry("resources.arsc")?.let { e -> runCatching { locales += ArscPatcher.locales(z.getInputStream(e).use { it.readBytes() }) } } }
            }
            ManifestScan(target, share, text, sc, widgets, tiles, nsc, boot, locales.toList())
        }.getOrNull()
    }
}
