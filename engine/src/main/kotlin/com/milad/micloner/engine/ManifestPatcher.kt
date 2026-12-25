package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType

/**
 * Rewrites one APK (base or split) of an app so it installs side by side with the original.
 * Manifest-level only: dex code is untouched, so component class names are made absolute
 * against the ORIGINAL package to keep resolving to the real classes.
 */
class ManifestPatcher(
    private val oldPkg: String,
    private val newPkg: String,
    /** Authorities that the app's code also hard-codes → same-length replacement also written into the dex. */
    private val dexAuthorities: Map<String, String> = emptyMap(),
    /** Original resources.arsc of the base (read-only; used to resolve @string authorities). */
    private val baseArsc: ByteArray? = null,
    /** The app's androidx FileProvider splits android:authorities on ';' (core ≥ 1.7), so it can keep both names. */
    private val fileProviderMultiAuthority: Boolean = false,
    /** v1.3: set when the deep dex rewrite succeeded → P-prefixed actions/categories and P:x processes follow it. */
    private val coupled: DerivedStrings? = null,
    /** v1.6.0 permissions declared by the OTHER APKs of the set (a feature split may use one the base declares). */
    private val siblingPermissions: Set<String> = emptySet(),
    /** v1.9.0 "Remove PairIP license lock": the engine classified this app as the removable license tier → strip it. */
    private val removePairipTier1: Boolean = false,
) {
    /** Authority renames done by [patch] (old → new), for res/xml. */
    val authorityRenames = HashMap<String, String>()

    /**
     * Manifest only. resources.arsc is NOT touched here (ARSCLib re-encoding truncates sparse type specs, see
     * research/06); the package name and the icon go into the table through [ArscPatcher] in [CloneEngine].
     * [iconResId] = id of the icon entry already planned in the table, or 0.
     */
    fun patch(module: ApkModule, isBase: Boolean, request: CloneRequest, report: PatchReport, iconResId: Int = 0, networkSecurityResId: Int = 0) {
        val manifest = module.androidManifest
            ?: throw CloneException(CloneException.Kind.PARSE, "APK has no AndroidManifest.xml")

        absolutizeClassNames(manifest, report)
        // Remove first: the user picked ORIGINAL permission names.
        if (request.removePermissions.isNotEmpty()) removeUsesPermissions(manifest, request.removePermissions, report)
        renamePermissions(manifest, report)
        rewriteAuthorities(manifest, report)
        rewriteTaskAffinities(manifest)
        removeIdentityConflicts(manifest, request.sharedUserMode)
        coupled?.let { renameDerivedNames(manifest, it, report) }
        if (request.tweaks.linkMode != ManifestTweaks.LINKS_KEEP) stripLinks(manifest, request.tweaks.linkMode, report)
        CloneOptionsPatcher.apply(manifest, request.tweaks, isBase, report, networkSecurityResId)
        if (isBase && removePairipTier1) {
            val n = PairipRemoval.removeTier1(manifest, report)
            report.pairip = if (n > 0) "removed $n manifest entr${if (n == 1) "y" else "ies"}" else "nothing to remove"
            report.log += "PairIP license lock: removed $n manifest entr${if (n == 1) "y" else "ies"}"
        }
        VersionEdits.apply(manifest, request.tweaks, isBase, report)

        // Manifest package only (the table's package name is patched byte-exactly by ArscPatcher).
        manifest.setPackageName(newPkg)

        if (isBase) {
            request.label?.takeIf { it.isNotBlank() }?.let { setLabel(manifest, it); report.labelSet = true }
            if (iconResId != 0) {
                setIcon(manifest, iconResId)
                report.iconReplaced = true
            }
            applyTweaks(manifest, request.tweaks)
            if (request.tweaks.singleProcess) report.log += "single process: ${ManifestCompat.singleProcess(manifest)} process attribute(s) removed"
            if (request.tweaks.optionalDeps) report.log += "optional dependencies: ${ManifestCompat.optionalDeps(manifest)} made optional"
            if (request.tweaks.hideLauncher) hideLauncher(manifest)
            request.dataStub?.let { spec ->
                val r = StubInjector.inject(module, manifest, newPkg, spec, request.stubProvider, request.identityJson, request.stubProps)
                report.dataStubDex = r.dexName
                report.originalComponentFactory = r.originalFactory
                if (r.staleRemoved.isNotEmpty()) { report.staleStubsRemoved += r.staleRemoved.size; report.log += "older Mi Cloner helper replaced: ${r.staleRemoved.joinToString()}" }
            }
            // v1.3.2: self-describing marker (independent of the stub: also for Android 8 / helper off)
            if (request.markerId != null && request.markerJson != null) {
                CloneMarker.apply(module, manifest, request.markerId, request.markerJson.invoke(newPkg), request.markerIcon)
                report.log += "marker ${CloneMarker.META_ID}=${request.markerId} + ${CloneMarker.ASSET}"
            }
        }
        manifest.refreshFull()
    }

    /** v1.6.0 names of permissions / groups / trees declared by this APK's manifest. */
    fun declaredPermissions(module: ApkModule): Set<String> {
        val root = module.androidManifest?.manifestElement ?: return emptySet()
        val out = LinkedHashSet<String>()
        for (tag in listOf("permission", "permission-group", "permission-tree")) for (el in root.listElements(tag)) {
            val a = el.searchAttributeByResourceId(ID_NAME) ?: continue
            if (a.valueType == ValueType.STRING) a.valueAsString?.let { out += it }
        }
        return out
    }

    /** Provider authorities declared by this manifest (literal or resolved @string), for dex planning. */
    fun declaredAuthorities(module: ApkModule): List<String> {
        val app = module.androidManifest?.applicationElement ?: return emptyList()
        val out = ArrayList<String>()
        for (el in app.recursiveElements().asSequence().filter { it.name == "provider" }.toList()) {
            val a = el.searchAttributeByResourceId(ID_AUTHORITIES) ?: continue
            val v = when (a.valueType) {
                ValueType.STRING -> a.valueAsString
                ValueType.REFERENCE -> baseArsc?.let { runCatching { ArscPatcher.stringValue(it, a.data) }.getOrNull() }
                else -> null
            } ?: continue
            v.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { out += it }
        }
        return out
    }

    // ---- class names -------------------------------------------------------------------------

    /**
     * v1.7.1 (real-app finding, ChatGPT): absolute names of every component the manifest declares (application,
     * activity, activity-alias, service, receiver, provider, their targetActivity / parentActivityName, backup agent,
     * component factory, zygote preload, instrumentation). The manifest keeps these names, so the same strings in code
     * must stay too: an activity-alias such as "P.FilePreviewActivity" is not a class, and renaming it in dex made the
     * app's own `setComponentEnabledSetting` / `startActivity` calls point at a component that does not exist.
     */
    fun componentNames(module: ApkModule): Set<String> {
        val m = module.androidManifest ?: return emptySet()
        val out = HashSet<String>()
        fun take(el: ResXmlElement?, id: Int) {
            val a = el?.searchAttributeByResourceId(id) ?: return
            if (a.valueType != ValueType.STRING) return
            val v = a.valueAsString ?: return
            if (v.isNotEmpty()) out += absolutize(v)
        }
        val app = m.applicationElement
        if (app != null) {
            listOf(ID_NAME, ID_BACKUP_AGENT, ID_MANAGE_SPACE_ACTIVITY, ID_APP_COMPONENT_FACTORY, ID_ZYGOTE_PRELOAD).forEach { take(app, it) }
            for (el in app.recursiveElements().asSequence().toList()) when (el.name) {
                "activity", "activity-alias", "service", "receiver", "provider" -> {
                    take(el, ID_NAME); take(el, ID_TARGET_ACTIVITY); take(el, ID_PARENT_ACTIVITY_NAME)
                }
            }
        }
        m.manifestElement?.listElements("instrumentation")?.forEach { take(it, ID_NAME) }
        return out
    }


    private fun absolutize(name: String): String = when {
        name.isEmpty() -> name
        name.startsWith(".") -> oldPkg + name
        !name.contains('.') -> "$oldPkg.$name"
        else -> name
    }

    private fun absolutizeClassNames(manifest: AndroidManifestBlock, report: PatchReport) {
        val app = manifest.applicationElement ?: return
        fun fix(el: ResXmlElement, attrId: Int) {
            val a = el.searchAttributeByResourceId(attrId) ?: return
            if (a.valueType != ValueType.STRING) return
            val v = a.valueAsString ?: return
            val abs = absolutize(v)
            if (abs != v) { a.setValueAsString(abs); report.classNamesMadeAbsolute++ }
        }
        // <application android:name / backupAgent / manageSpaceActivity / appComponentFactory>
        listOf(ID_NAME, ID_BACKUP_AGENT, ID_MANAGE_SPACE_ACTIVITY, ID_APP_COMPONENT_FACTORY, ID_ZYGOTE_PRELOAD)
            .forEach { fix(app, it) }
        for (el in app.recursiveElements().asSequence().toList()) {
            when (el.name) {
                "activity", "activity-alias", "service", "receiver", "provider" -> {
                    fix(el, ID_NAME)
                    fix(el, ID_TARGET_ACTIVITY)
                    fix(el, ID_PARENT_ACTIVITY_NAME)
                }
            }
        }
    }

    // ---- permissions -------------------------------------------------------------------------

    internal fun renamedPermission(name: String): String =
        if (name.startsWith("$oldPkg.")) newPkg + name.substring(oldPkg.length)
        else "$newPkg.$name"

    private fun renamePermissions(manifest: AndroidManifestBlock, report: PatchReport) {
        val root = manifest.manifestElement ?: return
        val renames = HashMap<String, String>()
        for (p in siblingPermissions) renames[p] = renamedPermission(p)
        for (tag in listOf("permission", "permission-group", "permission-tree")) {
            for (el in root.listElements(tag)) {
                val a = el.searchAttributeByResourceId(ID_NAME) ?: continue
                if (a.valueType != ValueType.STRING) continue
                val old = a.valueAsString ?: continue
                val new = renamedPermission(old)
                renames[old] = new
                a.setValueAsString(new)
                report.permissionsRenamed++
            }
        }
        if (renames.isEmpty()) return
        val refIds = setOf(ID_PERMISSION, ID_READ_PERMISSION, ID_WRITE_PERMISSION, ID_PERMISSION_GROUP)
        for (el in root.recursiveElements().asSequence().toList()) {
            val isUses = el.name == "uses-permission" || el.name == "uses-permission-sdk-23"
            for (a in el.attributes.asSequence().toList()) {
                if (a.valueType != ValueType.STRING) continue
                val matches = a.nameId in refIds || (isUses && a.nameId == ID_NAME)
                if (!matches) continue
                val v = a.valueAsString ?: continue
                val r = renames[v] ?: continue
                a.setValueAsString(r)
                report.permissionReferencesRewritten++
            }
        }
    }

    private fun removeUsesPermissions(manifest: AndroidManifestBlock, remove: Set<String>, report: PatchReport) {
        // v1.4.0: + uses-feature relaxed to required=false when only removed permissions implied it.
        PermissionRemoval.apply(manifest, remove, report)
    }

    // ---- providers ---------------------------------------------------------------------------

    internal fun rewriteAuthority(value: String): String = value.split(';').joinToString(";") { raw ->
        val s = raw.trim()
        val fromDex = dexAuthorities[s]
        when {
            s.isEmpty() -> s
            fromDex != null -> fromDex
            s == oldPkg -> newPkg
            s.startsWith("$oldPkg.") || s.startsWith("$oldPkg:") -> newPkg + s.substring(oldPkg.length)
            s.contains(oldPkg) -> s.replace(oldPkg, newPkg)
            else -> "$newPkg.$s"
        }
    }

    private fun rewriteAuthorityByPackage(s: String): String = when {
        s == oldPkg -> newPkg
        s.startsWith("$oldPkg.") || s.startsWith("$oldPkg:") -> newPkg + s.substring(oldPkg.length)
        s.contains(oldPkg) -> s.replace(oldPkg, newPkg)
        else -> "$newPkg.$s"
    }

    private fun rewriteAuthorities(manifest: AndroidManifestBlock, report: PatchReport) {
        val app = manifest.applicationElement ?: return
        val renamed = HashMap<String, String>()
        for (el in app.recursiveElements().asSequence().filter { it.name == "provider" }.toList()) {
            val a: ResXmlAttribute = el.searchAttributeByResourceId(ID_AUTHORITIES) ?: continue
            val old = when (a.valueType) {
                ValueType.STRING -> a.valueAsString
                // e.g. android:authorities="@string/provider_authority": replaced by the literal new value, so the
                // shared string resource itself stays untouched.
                ValueType.REFERENCE -> baseArsc?.let { runCatching { ArscPatcher.stringValue(it, a.data) }.getOrNull() }
                else -> null
            } ?: continue
            var new = rewriteAuthority(old)
            // androidx FileProvider: keep the package-based name too, for code that builds it from getPackageName().
            val cls = el.searchAttributeByResourceId(ID_NAME)?.valueAsString
            if (fileProviderMultiAuthority && cls == "androidx.core.content.FileProvider" && !old.contains(';') && dexAuthorities.containsKey(old.trim())) {
                val byPackage = rewriteAuthorityByPackage(old.trim())
                if (byPackage != new) new = "$new;$byPackage"
            }
            a.setValueAsString(new)
            old.split(';').map { it.trim() }.zip(new.split(';')).forEach { (o, n) -> renamed[o] = n }
            authorityRenames += renamed
            report.log += "authority ${old} → ${new}"
            report.authoritiesRewritten++
        }
        // <meta-data android:value="<old authority>"> (some libraries read their authority from meta-data).
        if (renamed.isNotEmpty()) for (el in app.recursiveElements().asSequence().filter { it.name == "meta-data" }.toList()) {
            val v = el.searchAttributeByResourceId(ID_VALUE) ?: continue
            if (v.valueType != ValueType.STRING) continue
            val n = renamed[v.valueAsString ?: continue] ?: continue
            v.setValueAsString(n)
        }
    }

    /** Coupled renames (research/07 A.5): intent-filter actions/categories named "P.x", absolute processes "P:x". */
    private fun renameDerivedNames(manifest: AndroidManifestBlock, names: DerivedStrings, report: PatchReport) {
        val root = manifest.manifestElement ?: return
        for (el in root.recursiveElements().asSequence().toList()) {
            if (el.name == "action" || el.name == "category") {
                val a = el.searchAttributeByResourceId(ID_NAME) ?: continue
                if (a.valueType != ValueType.STRING) continue
                val v = a.valueAsString ?: continue
                if (!v.startsWith(oldPkg + ".")) continue
                val n = names.rewrite(v) ?: continue
                a.setValueAsString(n); report.manifestNamesRenamed++
            }
            val p = el.searchAttributeByResourceId(StubInjector.ID_PROCESS) ?: continue
            if (p.valueType != ValueType.STRING) continue
            val v = p.valueAsString ?: continue
            if (v == oldPkg || v.startsWith("$oldPkg:")) {
                p.setValueAsString(newPkg + v.substring(oldPkg.length)); report.processesRenamed++
            }
        }
    }

    /**
     * Link handling (research/07 A.6): [ManifestTweaks.LINKS_STRIP_VERIFIED] removes http/https from App-Link
     * filters (autoVerify: they can never verify for the clone's key); [ManifestTweaks.LINKS_STRIP_ALL] removes
     * every BROWSABLE filter. Launcher and other filters are untouched.
     */
    private fun stripLinks(manifest: AndroidManifestBlock, mode: Int, report: PatchReport) {
        val app = manifest.applicationElement ?: return
        for (act in app.recursiveElements().asSequence().filter { it.name == "activity" || it.name == "activity-alias" }.toList()) {
            for (f in act.listElements("intent-filter").toList()) {
                val browsable = f.listElements("category").any { it.searchAttributeByResourceId(ID_NAME)?.valueAsString == "android.intent.category.BROWSABLE" }
                if (mode == ManifestTweaks.LINKS_STRIP_ALL) {
                    if (browsable) { f.removeSelf(); report.linkFiltersRemoved++ }
                    continue
                }
                val av = f.searchAttributeByResourceId(ID_AUTO_VERIFY) ?: continue
                val verified = av.valueType == ValueType.BOOLEAN && av.valueAsBoolean
                if (!verified) continue
                // v1.7.2 #15: a sign-in library's redirect receiver keeps its links (unverified), so the sign-in page
                // can still hand its answer back to the clone (the user may allow the links for the clone in Android settings)
                if (act.searchAttributeByResourceId(ID_NAME)?.valueAsString in OAUTH_REDIRECT_RECEIVERS) {
                    f.removeAttributesWithId(ID_AUTO_VERIFY); continue
                }
                val datas = f.listElements("data").toList()
                val web = datas.filter { d -> d.searchAttributeByResourceId(ID_SCHEME)?.valueAsString?.lowercase() in setOf("http", "https") }
                web.forEach { it.removeSelf() }
                val schemesLeft = datas.filter { it !in web }.any { it.searchAttributeByResourceId(ID_SCHEME) != null }
                if (!schemesLeft) { f.removeSelf(); report.linkFiltersRemoved++ }
                else { f.removeAttributesWithId(ID_AUTO_VERIFY); if (web.isNotEmpty()) report.linkFiltersRemoved++ }
            }
        }
    }

    private fun rewriteTaskAffinities(manifest: AndroidManifestBlock) {
        val root = manifest.manifestElement ?: return
        for (el in root.recursiveElements().asSequence().toList()) {
            val a = el.searchAttributeByResourceId(ID_TASK_AFFINITY) ?: continue
            if (a.valueType != ValueType.STRING) continue
            val v = a.valueAsString ?: continue
            if (v == oldPkg || v.startsWith("$oldPkg.") || v.startsWith("$oldPkg:")) {
                a.setValueAsString(newPkg + v.substring(oldPkg.length))
            }
        }
    }

    private fun removeIdentityConflicts(manifest: AndroidManifestBlock, sharedUserMode: String) {
        val root = manifest.manifestElement ?: return
        SharedUserIds.apply(manifest, sharedUserMode, oldPkg, newPkg)
        root.listElements("instrumentation").forEach { it.removeSelf() }
        // test-only APKs need a special installer flag; clones should be normal apps.
        manifest.applicationElement?.removeAttributesWithId(ID_TEST_ONLY)
    }

    // ---- label / icon ------------------------------------------------------------------------

    private fun launcherElements(manifest: AndroidManifestBlock): List<ResXmlElement> {
        val app = manifest.applicationElement ?: return emptyList()
        return app.recursiveElements().asSequence()
            .filter { it.name == "activity" || it.name == "activity-alias" }
            .filter { act ->
                act.listElements("intent-filter").any { f ->
                    f.listElements("category").any { c ->
                        c.searchAttributeByResourceId(ID_NAME)?.valueAsString == "android.intent.category.LAUNCHER"
                    }
                }
            }.toList()
    }

    private fun setLabel(manifest: AndroidManifestBlock, label: String) {
        manifest.setApplicationLabel(label)
        // A launcher activity's own label overrides the app label in the launcher.
        for (el in launcherElements(manifest)) {
            el.searchAttributeByResourceId(ID_LABEL)?.setValueAsString(label)
        }
    }

    /**
     * Points the app icon (and every component that used the SAME icon as the app) at [resId]. Components with
     * their own icons (alternate launcher icons, notification/shortcut aliases) keep them.
     */
    private fun setIcon(manifest: AndroidManifestBlock, resId: Int) {
        val app = manifest.orCreateApplicationElement
        val originals = HashSet<Int>()
        for (id in listOf(ID_ICON, ID_ROUND_ICON)) {
            app.searchAttributeByResourceId(id)?.takeIf { it.valueType == ValueType.REFERENCE }?.let { originals += it.data }
        }
        app.getOrCreateAndroidAttribute("icon", ID_ICON).setTypeAndData(ValueType.REFERENCE, resId)
        app.getOrCreateAndroidAttribute("roundIcon", ID_ROUND_ICON).setTypeAndData(ValueType.REFERENCE, resId)
        // Launcher entries that are on by default show in the drawer even with their own icon.
        val defaultLaunchers = launcherElements(manifest).filter { el ->
            val en = el.searchAttributeByResourceId(ID_ENABLED)
            en == null || en.valueType != ValueType.BOOLEAN || en.valueAsBoolean
        }.toSet()
        for (el in app.recursiveElements().asSequence().toList()) {
            if (el === app) continue
            for (id in listOf(ID_ICON, ID_ROUND_ICON)) {
                val a = el.searchAttributeByResourceId(id) ?: continue
                if (a.valueType == ValueType.REFERENCE && (a.data in originals || el in defaultLaunchers)) {
                    a.setTypeAndData(ValueType.REFERENCE, resId)
                }
            }
        }
    }

    /** Lock mode: launcher activities stay startable by explicit component but leave the app drawer. */
    private fun hideLauncher(manifest: AndroidManifestBlock) {
        for (act in launcherElements(manifest)) {
            act.getOrCreateAndroidAttribute("exported", ID_EXPORTED).setValueAsBoolean(true)
            for (f in act.listElements("intent-filter")) for (c in f.listElements("category")) {
                val a = c.searchAttributeByResourceId(ID_NAME) ?: continue
                if (a.valueAsString == "android.intent.category.LAUNCHER") a.setValueAsString(ManifestTweaks.LOCKED_CATEGORY)
            }
        }
    }

    // ---- tweaks ------------------------------------------------------------------------------

    private fun applyTweaks(manifest: AndroidManifestBlock, t: ManifestTweaks) {
        val app = manifest.orCreateApplicationElement
        if (t.disableBackup) {
            app.getOrCreateAndroidAttribute("allowBackup", ID_ALLOW_BACKUP).setValueAsBoolean(false)
            app.removeAttributesWithId(ID_BACKUP_AGENT)
            app.removeAttributesWithId(ID_FULL_BACKUP_CONTENT)
            app.removeAttributesWithId(ID_DATA_EXTRACTION_RULES)
        }
        if (t.stripDebuggable) manifest.setDebuggable(false)
        t.resizeable?.let { app.getOrCreateAndroidAttribute("resizeableActivity", ID_RESIZEABLE).setValueAsBoolean(it) }
        if (t.excludeFromRecents || t.forceOrientation != null) {
            for (el in app.listElements("activity")) {
                if (t.excludeFromRecents) {
                    el.getOrCreateAndroidAttribute("excludeFromRecents", ID_EXCLUDE_FROM_RECENTS).setValueAsBoolean(true)
                }
                t.forceOrientation?.let {
                    el.getOrCreateAndroidAttribute("screenOrientation", ID_SCREEN_ORIENTATION)
                        .setTypeAndData(ValueType.DEC, it)
                }
            }
        }
    }

    companion object {
        const val ICON_ENTRY_NAME = "mi_cloner_clone_icon"

        const val ID_LABEL = 0x01010001
        const val ID_ICON = 0x01010002
        const val ID_NAME = 0x01010003
        const val ID_EXPORTED = 0x01010010
        const val ID_MANAGE_SPACE_ACTIVITY = 0x01010004
        const val ID_PERMISSION = 0x01010006
        const val ID_READ_PERMISSION = 0x01010007
        const val ID_WRITE_PERMISSION = 0x01010008
        const val ID_PERMISSION_GROUP = 0x0101000a
        const val ID_SHARED_USER_ID = 0x0101000b
        const val ID_TASK_AFFINITY = 0x01010012
        const val ID_EXCLUDE_FROM_RECENTS = 0x01010017
        const val ID_AUTHORITIES = 0x01010018
        const val ID_SCREEN_ORIENTATION = 0x0101001e
        const val ID_TARGET_ACTIVITY = 0x01010202
        const val ID_SHARED_USER_LABEL = 0x01010261
        const val ID_TEST_ONLY = 0x01010272
        const val ID_BACKUP_AGENT = 0x0101027f
        const val ID_ALLOW_BACKUP = 0x01010280
        const val ID_PARENT_ACTIVITY_NAME = 0x010103a7
        const val ID_FULL_BACKUP_CONTENT = 0x010104eb
        const val ID_RESIZEABLE = 0x010104f6
        const val ID_ROUND_ICON = 0x0101052c
        const val ID_VALUE = 0x01010024
        const val ID_ENABLED = 0x0101000e
        const val ID_APP_COMPONENT_FACTORY = 0x0101057a
        const val ID_ZYGOTE_PRELOAD = 0x0101059d
        const val ID_DATA_EXTRACTION_RULES = 0x0101063e
        const val ID_AUTO_VERIFY = 0x010104ee
        const val ID_SCHEME = 0x01010027

        /** Redirect receivers of common sign-in libraries (AppAuth, Firebase Auth, Facebook, Auth0, MSAL, Okta, Credential Manager web). */
        val OAUTH_REDIRECT_RECEIVERS = setOf(
            "net.openid.appauth.RedirectUriReceiverActivity",
            "com.google.firebase.auth.internal.GenericIdpActivity",
            "com.google.firebase.auth.internal.RecaptchaActivity",
            "com.facebook.CustomTabActivity",
            "com.auth0.android.provider.RedirectActivity",
            "com.microsoft.identity.client.BrowserTabActivity",
            "com.okta.oidc.OktaRedirectActivity",
            "com.okta.authfoundation.client.RedirectActivity",
        )
    }
}


/** v1.7.2 App Cloner-documented compatibility switches (research/17 §1, §6) applied to the base manifest. */
object ManifestCompat {
    /** Removes android:process from the application and its components (the helper's own process is added later). */
    fun singleProcess(manifest: AndroidManifestBlock): Int {
        val app = manifest.applicationElement ?: return 0
        var n = 0
        for (el in listOf(app) + app.recursiveElements().asSequence().filter { it.name in setOf("activity", "activity-alias", "service", "receiver", "provider") }.toList()) {
            if (el.searchAttributeByResourceId(StubInjector.ID_PROCESS) != null) { el.removeAttributesWithId(StubInjector.ID_PROCESS); n++ }
        }
        return n
    }

    /** uses-library and uses-feature entries become optional (required=false). */
    fun optionalDeps(manifest: AndroidManifestBlock): Int {
        val root = manifest.manifestElement ?: return 0
        val app = manifest.applicationElement
        var n = 0
        val els = root.listElements("uses-feature").toList() + (app?.listElements("uses-library")?.toList() ?: emptyList()) +
            (app?.listElements("uses-native-library")?.toList() ?: emptyList())
        for (el in els) {
            val req = el.searchAttributeByResourceId(PermissionRemoval.ID_REQUIRED)
            if (req != null && req.valueType == ValueType.BOOLEAN && !req.valueAsBoolean) continue
            el.getOrCreateAndroidAttribute("required", PermissionRemoval.ID_REQUIRED).setValueAsBoolean(false); n++
        }
        return n
    }

}
