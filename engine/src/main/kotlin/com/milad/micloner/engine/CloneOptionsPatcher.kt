package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType

/**
 * v1.3 manifest-only clone options (research/08 §2.1 items 3–8, 10, 12, 15, 19, 11b). Attribute ids are the
 * framework's public R.attr values (checked against platforms/android-35 android.jar with aapt2).
 */
object CloneOptionsPatcher {
    const val ID_ENABLED = 0x0101000e
    const val ID_EXPORTED = 0x01010010
    const val ID_PERMISSION = 0x01010006
    const val ID_AUTO_REMOVE_FROM_RECENTS = 0x01010447
    const val ID_USES_CLEARTEXT = 0x010104ec
    const val ID_NETWORK_SECURITY_CONFIG = 0x01010527
    const val ID_HAS_FRAGILE_USER_DATA = 0x0101059a
    const val ID_REQUEST_LEGACY_STORAGE = 0x01010603
    private const val ID_NAME = ManifestPatcher.ID_NAME

    /** Typed boolean meta-data the SDK vendors document (research/08 §2.1 #12). Never FCM / auth / ads. */
    val ANALYTICS_META = linkedMapOf(
        "firebase_analytics_collection_deactivated" to true,
        "google_analytics_adid_collection_enabled" to false,
        "google_analytics_ssaid_collection_enabled" to false,
        "firebase_crashlytics_collection_enabled" to false,
        "firebase_performance_collection_deactivated" to true,
        "com.facebook.sdk.AutoLogAppEventsEnabled" to false,
        "com.facebook.sdk.AdvertiserIDCollectionEnabled" to false,
    )

    /** Typed boolean meta-data for Sentry SDK (#10). */
    val SENTRY_META = linkedMapOf(
        "io.sentry.auto-init" to false,
        "io.sentry.anr.enable" to false,
        "io.sentry.tracing.enabled" to false,
    )

    private val PROTECTED = Regex("(?i)licen[cs]|pairip|integrity|safetynet|vending|billing|lvl|antitamper|tamper|signature")
    /** Components the component editor skips. */
    fun isProtectedComponent(n: String) = PROTECTED.containsMatchIn(n)

    private val COMPONENTS = setOf("activity", "activity-alias", "service", "receiver", "provider")
    private fun name(el: ResXmlElement): String? = el.searchAttributeByResourceId(ID_NAME)?.valueAsString
    private fun filters(el: ResXmlElement) = el.listElements("intent-filter").toList()
    private fun actions(f: ResXmlElement) = f.listElements("action").mapNotNull { name(it) }
    private fun categories(f: ResXmlElement) = f.listElements("category").mapNotNull { name(it) }
    private fun metaNames(el: ResXmlElement) = el.listElements("meta-data").mapNotNull { name(it) }
    private fun count(r: PatchReport, k: String, n: Int = 1) { if (n > 0) r.options.merge(k, n, Int::plus) }

    fun apply(manifest: AndroidManifestBlock, t: ManifestTweaks, isBase: Boolean, report: PatchReport, networkSecurityResId: Int = 0) {
        val app = manifest.applicationElement ?: return
        val comps = app.recursiveElements().asSequence().filter { it.name in COMPONENTS }.toList()

        fun stripActions(remove: Set<String>, key: String) {
            for (c in comps) {
                if (c.name != "activity" && c.name != "activity-alias") continue
                for (f in filters(c)) {
                    val victims = f.listElements("action").filter { name(it) in remove }
                    if (victims.isEmpty()) continue
                    victims.forEach { it.removeSelf() }
                    if (f.listElements("action").isEmpty()) f.removeSelf()
                    count(report, key)
                }
            }
        }
        // v1.4.0 component editor.
        if (t.disabledComponents.isNotEmpty()) for (c in comps) {
            val n = name(c) ?: continue
            if (isProtectedComponent(n)) continue
            if (t.disabledComponents.any { it == n || (n.startsWith(".") && it.endsWith(n)) }) {
                c.getOrCreateAndroidAttribute("enabled", ID_ENABLED).setValueAsBoolean(false); count(report, "componentsDisabled")
            }
        }
        // v1.7.7 "Remove ads": ad SDK activities / services / receivers off (init providers stay: SDKs throw without them).
        if (t.removeAdComponents && isBase) for (c in comps) {
            if (c.name == "provider") continue
            val n = name(c) ?: continue
            if (!AdRules.isAdComponent(n)) continue
            c.getOrCreateAndroidAttribute("enabled", ID_ENABLED).setValueAsBoolean(false)
            count(report, "adComponentsDisabled"); report.adComponentsDisabled++
        }
        if (!t.shareTargets) {
            stripActions(setOf("android.intent.action.SEND", "android.intent.action.SEND_MULTIPLE"), "shareFiltersRemoved")
            for (c in comps) c.listElements("meta-data").filter { name(it) == "android.service.chooser.chooser_target_service" }
                .forEach { it.removeSelf(); count(report, "chooserTargetsRemoved") }
        }
        if (!t.processText) stripActions(setOf("android.intent.action.PROCESS_TEXT"), "processTextRemoved")
        if (!t.staticShortcuts) for (c in comps) c.listElements("meta-data").filter { name(it) == "android.app.shortcuts" }
            .forEach { it.removeSelf(); count(report, "shortcutsMetaRemoved") }
        if (!t.widgets) for (c in comps) if (c.name == "receiver" && "android.appwidget.provider" in metaNames(c)) {
            c.getOrCreateAndroidAttribute("enabled", ID_ENABLED).setValueAsBoolean(false); count(report, "widgetsDisabled")
        }
        if (!t.qsTiles) for (c in comps) if (c.name == "service" && filters(c).any { "android.service.quicksettings.action.QS_TILE" in actions(it) }) {
            c.getOrCreateAndroidAttribute("enabled", ID_ENABLED).setValueAsBoolean(false); count(report, "tilesDisabled")
        }
        if (t.autoRemoveFromRecents) for (c in comps) {
            if (c.name != "activity" && c.name != "activity-alias") continue
            val launcher = filters(c).any { f -> categories(f).any { it == "android.intent.category.LAUNCHER" || it == ManifestTweaks.LOCKED_CATEGORY } }
            if (launcher) { c.getOrCreateAndroidAttribute("autoRemoveFromRecents", ID_AUTO_REMOVE_FROM_RECENTS).setValueAsBoolean(true); count(report, "autoRemoveFromRecents") }
        }
        if (t.privateComponents) for (c in comps) {
            val fs = filters(c)
            val cats = fs.flatMap { categories(it) }
            val launcher = cats.any { it == "android.intent.category.LAUNCHER" || it == "android.intent.category.LEANBACK_LAUNCHER" || it == ManifestTweaks.LOCKED_CATEGORY }
            val links = t.linkMode == ManifestTweaks.LINKS_KEEP && fs.any { f -> "android.intent.action.VIEW" in actions(f) && "android.intent.category.BROWSABLE" in categories(f) }
            val guarded = c.searchAttributeByResourceId(ID_PERMISSION) != null
            val widget = c.name == "receiver" && "android.appwidget.provider" in metaNames(c)
            val stub = name(c)?.startsWith("com.milad.micloner.stub.") == true
            if (launcher || links || guarded || widget || stub) continue
            val ex = c.searchAttributeByResourceId(ID_EXPORTED)
            val exported = if (ex != null && ex.valueType == ValueType.BOOLEAN) ex.valueAsBoolean else fs.isNotEmpty()
            if (!exported) continue
            c.getOrCreateAndroidAttribute("exported", ID_EXPORTED).setValueAsBoolean(false); count(report, "componentsPrivatized")
        }
        // v2.5.0 App Cloner manifest options (all off/keep by default)
        if (t.showWhenLocked || t.pictureInPicture || t.tvMode) {
            val pkg = manifest.packageName.orEmpty()
            val activitiesByName = comps.filter { it.name == "activity" }.associateBy { resolveCompName(pkg, name(it)) }
            for (c in comps) {
                if (c.name != "activity" && c.name != "activity-alias") continue
                val launcherFilter = filters(c).firstOrNull { f ->
                    categories(f).any { it == "android.intent.category.LAUNCHER" || it == ManifestTweaks.LOCKED_CATEGORY }
                } ?: continue
                // Android ignores showWhenLocked / supportsPictureInPicture / resizeableActivity on <activity-alias>.
                val target = if (c.name == "activity-alias") {
                    val tn = c.searchAttributeByResourceId(ID_TARGET_ACTIVITY)?.valueAsString
                    activitiesByName[resolveCompName(pkg, tn)] ?: c
                } else c
                if (t.showWhenLocked) {
                    target.getOrCreateAndroidAttribute("showWhenLocked", ID_SHOW_WHEN_LOCKED).setValueAsBoolean(true)
                    count(report, "showWhenLocked")
                }
                if (t.pictureInPicture) {
                    target.getOrCreateAndroidAttribute("supportsPictureInPicture", ID_SUPPORTS_PIP).setValueAsBoolean(true)
                    target.getOrCreateAndroidAttribute("resizeableActivity", ManifestPatcher.ID_RESIZEABLE).setValueAsBoolean(true)
                    count(report, "pictureInPicture")
                }
                if (t.tvMode && categories(launcherFilter).none { it == LEANBACK_LAUNCHER }) {
                    launcherFilter.newElement("category").getOrCreateAndroidAttribute("name", ID_NAME).setValueAsString(LEANBACK_LAUNCHER)
                    count(report, "tvMode")
                }
            }
        }
        if (t.softInputMode.isNotEmpty()) {
            val flag = when (t.softInputMode) {
                "resize" -> SOFT_INPUT_ADJUST_RESIZE
                "pan" -> SOFT_INPUT_ADJUST_PAN
                "hidden" -> SOFT_INPUT_STATE_HIDDEN
                else -> 0
            }
            if (flag != 0) for (c in comps) {
                if (c.name != "activity") continue
                if (name(c) == StubInjector.GATE) continue
                c.getOrCreateAndroidAttribute("windowSoftInputMode", ID_WINDOW_SOFT_INPUT_MODE).setTypeAndData(ValueType.HEX, flag)
                count(report, "softInputMode")
            }
        }
        // v2.8.0 #13: keep activity alive on orientation/screenSize changes
        if (t.noRelayoutOnRotate) for (c in comps) {
            if (c.name != "activity") continue
            if (name(c) == StubInjector.GATE) continue
            val attr = c.searchAttributeByResourceId(StubInjector.ID_CONFIG_CHANGES)
            val cur = if (attr != null) attr.data else 0
            val merged = cur or StubInjector.GATE_CONFIG_CHANGES
            c.getOrCreateAndroidAttribute("configChanges", StubInjector.ID_CONFIG_CHANGES).setTypeAndData(ValueType.HEX, merged)
            count(report, "noRelayoutOnRotate")
        }
        if (!isBase) return
        if (t.forceDark) {
            app.getOrCreateAndroidAttribute("forceDarkAllowed", ID_FORCE_DARK_ALLOWED).setValueAsBoolean(true)
            count(report, "forceDark")
        }
        if (t.tvMode) {
            manifest.manifestElement?.let { root ->
                for (feat in listOf(FEATURE_LEANBACK, FEATURE_TOUCHSCREEN)) {
                    val existing = root.listElements("uses-feature").firstOrNull { name(it) == feat }
                    if (existing != null) existing.getOrCreateAndroidAttribute("required", PermissionRemoval.ID_REQUIRED).setValueAsBoolean(false)
                    else {
                        val el = root.newElement("uses-feature")
                        el.getOrCreateAndroidAttribute("name", ID_NAME).setValueAsString(feat)
                        el.getOrCreateAndroidAttribute("required", PermissionRemoval.ID_REQUIRED).setValueAsBoolean(false)
                    }
                }
            }
        }
        if (t.askBatteryUnrestricted && manifest.getUsesPermission(REQUEST_IGNORE_BATTERY) == null) {
            manifest.addUsesPermission(REQUEST_IGNORE_BATTERY)
            count(report, "askBatteryUnrestricted")
        }
        if (t.makeDebuggable) {
            manifest.setDebuggable(true)
            count(report, "debuggableSet")
        }
        if (networkSecurityResId != 0) {
            app.getOrCreateAndroidAttribute("networkSecurityConfig", ID_NETWORK_SECURITY_CONFIG)
                .setTypeAndData(ValueType.REFERENCE, networkSecurityResId)
            count(report, "trustUserCa")
        }
        if (t.blockCleartext) {
            if (networkSecurityResId != 0) {
                count(report, "cleartextBlocked")
            } else if (app.searchAttributeByResourceId(ID_NETWORK_SECURITY_CONFIG) != null) report.cleartextSkippedReason = "app has its own network security config"
            else { app.getOrCreateAndroidAttribute("usesCleartextTraffic", ID_USES_CLEARTEXT).setValueAsBoolean(false); count(report, "cleartextBlocked") }
        }
        if (t.keepDataOnUninstall) { app.getOrCreateAndroidAttribute("hasFragileUserData", ID_HAS_FRAGILE_USER_DATA).setValueAsBoolean(true); count(report, "keepDataOnUninstall") }
        if (t.noLegacyStorage) { app.getOrCreateAndroidAttribute("requestLegacyExternalStorage", ID_REQUEST_LEGACY_STORAGE).setValueAsBoolean(false); count(report, "noLegacyStorage") }
        if (t.analyticsOff) {
            for ((k, v) in ANALYTICS_META) {
                app.listElements("meta-data").filter { name(it) == k }.forEach { it.removeSelf() }
                val m = app.newElement("meta-data")
                m.getOrCreateAndroidAttribute("name", ID_NAME).setValueAsString(k)
                m.getOrCreateAndroidAttribute("value", ManifestPatcher.ID_VALUE).setValueAsBoolean(v)
                count(report, "analyticsMetaSet")
            }
        }
        if (t.disableSentry) {
            for ((k, v) in SENTRY_META) {
                app.listElements("meta-data").filter { name(it) == k }.forEach { it.removeSelf() }
                val m = app.newElement("meta-data")
                m.getOrCreateAndroidAttribute("name", ID_NAME).setValueAsString(k)
                m.getOrCreateAndroidAttribute("value", ManifestPatcher.ID_VALUE).setValueAsBoolean(v)
                count(report, "sentryMetaSet")
            }
        }
        // v1.7.2 (App Cloner "Google Maps API key"): the user's own key, so maps load in the clone
        t.mapsApiKey?.takeIf { it.isNotBlank() }?.let { key ->
            for (k in MAPS_KEYS) for (m in app.listElements("meta-data").filter { name(it) == k }) {
                m.removeAttributesWithId(ID_RESOURCE)
                m.getOrCreateAndroidAttribute("value", ManifestPatcher.ID_VALUE).setValueAsString(key.trim())
                count(report, "mapsKeySet")
            }
        }
    }

    private fun resolveCompName(pkg: String, raw: String?): String {
        val n = raw?.trim().orEmpty()
        if (n.isEmpty()) return ""
        return when {
            n.startsWith(".") -> pkg + n
            '.' !in n && pkg.isNotEmpty() -> "$pkg.$n"
            else -> n
        }
    }

    val MAPS_KEYS = listOf("com.google.android.geo.API_KEY", "com.google.android.maps.v2.API_KEY")
    const val ID_SHOW_WHEN_LOCKED = 0x01010569
    const val ID_SUPPORTS_PIP = 0x010104f7
    const val ID_WINDOW_SOFT_INPUT_MODE = 0x0101022b
    const val ID_FORCE_DARK_ALLOWED = 0x0101058c
    const val ID_TARGET_ACTIVITY = 0x01010202
    const val SOFT_INPUT_STATE_HIDDEN = 0x02
    const val SOFT_INPUT_ADJUST_RESIZE = 0x10
    const val SOFT_INPUT_ADJUST_PAN = 0x20
    const val LEANBACK_LAUNCHER = "android.intent.category.LEANBACK_LAUNCHER"
    const val FEATURE_LEANBACK = "android.software.leanback"
    const val FEATURE_TOUCHSCREEN = "android.hardware.touchscreen"
    const val REQUEST_IGNORE_BATTERY = "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"
    private const val ID_RESOURCE = 0x01010025
}
