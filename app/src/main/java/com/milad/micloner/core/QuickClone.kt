package com.milad.micloner.core

import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.ManifestTweaks
import com.milad.micloner.engine.PackageNames

/** v1.3 package naming for new clones. */
object CloneNaming {
    /** First free same-length candidate (not installed, not recorded, not in [taken]) or null when not eligible. */
    fun compatible(graph: AppGraph, pkg: String, taken: Set<String>): String? =
        com.milad.micloner.engine.CompatPackageName.candidates(pkg).firstOrNull { it !in taken && !graph.apps.isInstalled(it) }
}

/** v1.5.0 #65 placeholder values for a new clone. */
fun nameVars(app: String, n: Int, version: String?, tag: String? = null, group: String? = null) = com.milad.micloner.engine.NameTemplate.Vars(
    app = app, n = n, tag = tag, group = group, version = version,
    date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()),
)

/** Default-settings clones (multi-select "Clone" on the Apps screen): numbered name + number badge. */
object QuickClone {
    fun params(graph: AppGraph, packages: List<String>, records: List<CloneRecord>): List<CloneParams> {
        val taken = records.mapTo(HashSet()) { it.clonePackage }
        return packages.mapNotNull { pkg ->
            val app = graph.apps.get(pkg) ?: return@mapNotNull null
            var i = 1
            while (PackageNames.cloneName(pkg, i) in taken || graph.apps.isInstalled(PackageNames.cloneName(pkg, i))) i++
            // v1.3 defaults for new clones: compatible (same-length) name, deep rewrite, own key, verified links stripped.
            val compat = CloneNaming.compatible(graph, pkg, taken)
            val clonePkg = compat ?: PackageNames.cloneName(pkg, i)
            taken += clonePkg
            taken += PackageNames.cloneName(pkg, i)
            val style = IconStyle(badge = i)
            val icon = graph.apps.icon(pkg)?.let { IconRenderer.render(IconRenderer.drawableToBitmap(it), style) }
            // v1.7.1 minimal defaults: no deep rewrite; framework / native-heavy apps keep their code (Loader)
            val loader = android.os.Build.VERSION.SDK_INT >= 28 && runCatching {
                val s = com.milad.micloner.engine.EngineAdvisor.signals(app.apkFiles, pkg)
                com.milad.micloner.engine.EngineAdvisor.advise(s, loaderAvailable = true).engine ==
                    com.milad.micloner.engine.EngineAdvisor.Engine.LOADER
            }.getOrDefault(false)
            CloneParams(
                sourcePackage = pkg, sourceLabel = app.label, sourceApks = app.apkFiles,
                sourceVersionCode = app.versionCode, sourceVersionName = app.versionName,
                clonePackage = clonePkg, index = i,
                // v1.3: no number in the name by default (the icon badge still shows it); v1.5.0 #65: name template
                label = com.milad.micloner.engine.NameTemplate.render(graph.v150.nameTemplate.value, nameVars(app.label, i, app.versionName)),
                icon = icon, removedPermissions = emptySet(), tweaks = ManifestTweaks(linkMode = ManifestTweaks.LINKS_STRIP_VERIFIED),
                styleJson = style.toJson(),
                compatName = compat != null, deepRewrite = false, ownKey = true,
                options = if (loader) CloneOptions.NEW.copy(loader = true) else CloneOptions.NEW,
            )
        }
    }
}
