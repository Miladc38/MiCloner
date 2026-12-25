package com.milad.micloner.core

import android.os.Build
import com.milad.micloner.engine.ManifestTweaks
import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.3 clone-menu options (research/08 §2.1, 25 + "No start at boot"). Stored as JSON in the CloneRecord / queue / backup.
 * [NEW] = defaults for new clones; [LEGACY] = what clones built before 1.3.0 had (nothing changed).
 */
data class CloneOptions(
    // A. Home screen & menus
    val hideIcon: Boolean = false,
    val pinShortcut: Boolean = false,
    val shareMenu: Boolean = true,
    val textMenu: Boolean = true,
    val appShortcuts: Boolean = true,
    val widgets: Boolean = true,
    val qsTiles: Boolean = true,
    val autoRemoveRecents: Boolean = false,
    // B. Privacy
    val hideOtherApps: Boolean = false,
    val analyticsOff: Boolean = false,
    val noScreenshots: Boolean = false,
    val privateComponents: Boolean = false,
    val noSharedStorage: Boolean = false,
    // C. Network
    val noInternet: Boolean = false,
    val blockCleartext: Boolean = false,
    // D. Display
    val keepScreenOn: Boolean = false,
    val fullscreen: Boolean = false,
    val cutout: Boolean = false,
    /** BCP-47 or "" = system default. */
    val locale: String = "",
    // E. Storage & data
    val keepDataOnUninstall: Boolean = true,
    val clearCache: Boolean = false,
    // F. Compatibility
    val dropAbis: Boolean = true,
    // Background
    val noBootStart: Boolean = false,
    // G. After install (Shizuku)
    /** "" (no change) / unrestricted / optimized / restricted. */
    val battery: String = "",
    val samePermissions: Boolean = false,
    /** Keys of [DENY_GROUPS]. */
    val denyOps: Set<String> = emptySet(),
    // H. v1.3.1 Version & SDK (Apktool M "Quick edit" style). null = original. Re-applied on every rebuild.
    val versionName: String? = null,
    /** "keep" / "bump" (original + 1, recomputed on each rebuild) / "set" ([versionCode]). */
    val versionCodeMode: String = "keep",
    val versionCode: Int? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    /** null original, -1 not set, 0 auto, 1 internal only, 2 prefer external. */
    val installLocation: Int? = null,
    val largeHeap: Boolean? = null,
    val supportsRtl: Boolean? = null,
    val extractNativeLibs: Boolean? = null,
    // I. v1.4.0
    /** Runtime permissions revoked through Shizuku after install (manifest untouched — the alternative to removal). */
    val revokePerms: Set<String> = emptySet(),
    /** Lucky-Patcher-style "Modify only AndroidManifest.xml": no dex/res rewrite, no helper stub (research/11). */
    val manifestOnly: Boolean = false,
    /** android:sharedUserId handling: "remove" (default, as before) / "rename" (clone-specific id) / "keep". */
    val sharedUser: String = "remove",
    /** Components (class names) disabled at build time (#26 component editor). */
    val disabledComponents: Set<String> = emptySet(),
    /** Extra launcher icons for exported activities (#12): class names. */
    val extraLaunchers: Set<String> = emptySet(),
    /** Per-locale clone name (#13), e.g. "fa" → "تلگرام دوم"; applied through the arsc append path only. */
    val localeLabels: Map<String, String> = emptyMap(),
    // J. v1.5.0 runtime options in the clone's helper (research/13)
    /** #14 allow screenshots / screen recording (clears FLAG_SECURE). */
    val allowScreenshots: Boolean = false,
    /** #15 blank preview in Recents only (off by default — Milad). */
    val hideRecentsPreview: Boolean = false,
    /** #23 close the app when the screen turns off (off by default — Milad). */
    val exitOnScreenOff: Boolean = false,
    /** #24 incognito: empty data on every start. */
    val incognito: Boolean = false,
    /** #25 clear the app's notifications when you leave it. */
    val clearNotifsOnExit: Boolean = false,
    /** #27 no autofill + incognito keyboard. */
    val noAutofill: Boolean = false,
    /** v1.6.0 in-clone lock type: "" none, "pin", "pattern" (1.5.0 "inAppLock" pin/bio is migrated in [fromJson]). */
    val lockType: String = "",
    /** Fingerprint / face in front of the PIN or pattern. */
    val lockBio: Boolean = false,
    /** The clone's own PIN (4–16 digits): "salt:iterations:hash" (PBKDF2-HMAC-SHA256). */
    val lockPinHash: String? = null,
    /** v1.6.0 the clone's own pattern ([com.milad.micloner.stub.PatternCodec.secret]), same hash format. */
    val lockPatternHash: String? = null,
    /** v1.6.0 the calculator disguise's own code (independent of the PIN), same hash format. */
    val gateCodeHash: String? = null,
    /** #38 lock again after this many seconds in the background (0 = every time). */
    val lockTimeoutSec: Int = 60,
    val lockOnScreenOff: Boolean = true,
    /** #39 calculator disguise (needs [gateCodeHash]). */
    val calcDisguise: Boolean = false,
    /** #2 id of the recipe applied from assets/recipes.json (display only). */
    val recipe: String? = null,
    /** v1.7.0 engine "Repackage – loader": dex left untouched, names redirected at runtime (needs the helper, Android 9+). */
    val loader: Boolean = false,
    /**
     * v1.7.2 #15 "Sign in through the browser": Play Services looks absent to the clone, so apps that support it use
     * their browser (Custom Tab) sign-in instead of the Play Services account picker, which checks the original app's
     * signing certificate. Works through the loader runtime (the clone is built with the Loader engine).
     */
    val browserSignIn: Boolean = false,
    /** v1.7.2 App Cloner "Single process" / "Optional dependencies" (research/17 §1, §6). */
    val singleProcess: Boolean = false,
    val optionalDeps: Boolean = false,
    /** v1.7.2 own Google Maps API key for the clone (blank = keep the app's). */
    val mapsApiKey: String = "",
    /** v1.7.2 App Cloner "Ignore crashes": known harmless crashes on background threads are recorded, not fatal. */
    val ignoreCrashes: Boolean = false,
    /** v1.7.2 App Cloner "Local activities": shortcut / preference intents name the clone even in Loader / manifest-only clones. */
    val localActivities: Boolean = false,
    /** v1.7.2 App Cloner "Auto-grant permissions": every runtime permission the clone requests is granted after install (Shizuku). */
    val grantAllPerms: Boolean = false,
    /**
     * v1.7.7 "Remove ads" (research/18): ad SDK load / show entry points end through the SDK's own failure callbacks,
     * ad activities / services off, ad hosts blocked inside the clone, ad views collapsed. Code patch: needs a rebuild.
     */
    val removeAds: Boolean = false,
    /**
     * v1.8.0 "Bypass signature check": the clone reports the ORIGINAL signing certificate to its own code, so an app
     * that verifies its own signature keeps working after re-signing. Needs the helper (Android 9+). Off by default.
     */
    val bypassSignatureCheck: Boolean = false,
    /**
     * v1.9.0 "Remove PairIP license lock": strips the Google Play licensing / stamp (PairIP license tier) entries from
     * the manifest so the app stops redirecting to Google Play. The engine detects the tier and skips VM-tier apps
     * (libpairipcore / com.pairip.application.Application), where removing them would crash the app. Off by default.
     */
    val removePairipLicense: Boolean = false,
    /**
     * v1.9.6 "Bypass root detection": rewrites the app's client-side root checks (RootBeer + common isRooted /
     * isDeviceRooted / isJailBroken / checkRoot detectors) to report "not rooted", so apps that refuse to run on a
     * rooted phone keep working as a clone. Needs a dex rewrite (not manifest-only). Does NOT beat Play Integrity /
     * SafetyNet, native anti-tamper, or server-side checks. Off by default.
     */
    val bypassRootDetection: Boolean = false,
    // K. v2.5.0 App Cloner expansion (all off/keep by default)
    val showWhenLocked: Boolean = false,
    val pictureInPicture: Boolean = false,
    val tvMode: Boolean = false,
    /** "" (keep), "resize", "pan", or "hidden". */
    val softInputMode: String = "",
    val askBatteryUnrestricted: Boolean = false,
    val makeDebuggable: Boolean = false,
    val maxBrightness: Boolean = false,
    val forceDark: Boolean = false,
    /** 0f = keep system font scale. */
    val fontScale: Float = 0f,
    val clearCacheOnExit: Boolean = false,
    val userAgent: String = "",
    /** "http" or "socks". */
    val proxyType: String = "http",
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    // L. v2.5.2 options (#18 allow screen to sleep, #22 custom Java timezone)
    val allowScreenSleep: Boolean = false,
    val timeZone: String = "",
    // M. v2.6.2 dex-level runtime options (no root / no Shizuku; all off by default)
    val privateClipboard: Boolean = false,
    val spoofAndroidId: Boolean = false,
    val hideDevOptions: Boolean = false,
    val hideVpn: Boolean = false,
    val hideMockLocation: Boolean = false,
    val disableVibration: Boolean = false,
    val blockWakeLocks: Boolean = false,
    val fakeLocation: Boolean = false,
    val fakeLat: Double = 35.6892,
    val fakeLng: Double = 51.3890,
    // N. v2.8.0 options (all off/keep by default; items 18/19/20/22/23/27/28 excluded by user)
    val spoofInstaller: Boolean = false,
    val installerPkg: String = "com.android.vending",
    val hideAccessibility: Boolean = false,
    val fakeBattery: Boolean = false,
    val fakeBatteryLevel: Int = 85,
    val fakeBatteryCharging: Boolean = false,
    val fakeBatteryTemp: Int = 30,
    val fakeOperator: Boolean = false,
    val fakeOpMcc: String = "310",
    val fakeOpMnc: String = "260",
    val fakeOpName: String = "T-Mobile",
    val fakeOpCountry: String = "us",
    val hideWifiInfo: Boolean = false,
    val fakeInstallTime: Boolean = false,
    val fakeInstallTs: Long = 0L,
    val fakeTime: Boolean = false,
    val fakeTimeOffsetHours: Int = 0,
    val fakeTimeFreeze: Boolean = false,
    val disableLogcat: Boolean = false,
    val hideProxyProps: Boolean = false,
    val disableSentry: Boolean = false,
    val disablePlayIntegrity: Boolean = false,
    val statusBarColor: String = "",
    val navBarColor: String = "",
    val noRelayoutOnRotate: Boolean = false,
    val noExtractUi: Boolean = false,
    val muteOnStart: Boolean = false,
    val startVolume: Int = -1,
    val disableAudioFocus: Boolean = false,
    val welcomeMessage: String = "",
    val exitTimerMinutes: Int = 0,
    val trustUserCa: Boolean = false,
    val clearWebCookiesOnExit: Boolean = false,
    val disableWebJs: Boolean = false,
    val blockPlayStore: Boolean = false,
) {
    fun toJson(): String = JSONObject().apply {
        put("hideIcon", hideIcon); put("pinShortcut", pinShortcut); put("shareMenu", shareMenu); put("textMenu", textMenu)
        put("appShortcuts", appShortcuts); put("widgets", widgets); put("qsTiles", qsTiles); put("autoRemoveRecents", autoRemoveRecents)
        put("hideOtherApps", hideOtherApps); put("analyticsOff", analyticsOff); put("noScreenshots", noScreenshots)
        put("privateComponents", privateComponents); put("noSharedStorage", noSharedStorage); put("noInternet", noInternet)
        put("blockCleartext", blockCleartext); put("keepScreenOn", keepScreenOn); put("fullscreen", fullscreen); put("cutout", cutout)
        put("locale", locale); put("keepDataOnUninstall", keepDataOnUninstall); put("clearCache", clearCache); put("dropAbis", dropAbis)
        put("noBootStart", noBootStart); put("battery", battery); put("samePermissions", samePermissions); put("denyOps", JSONArray(denyOps.toList()))
        put("revokePerms", JSONArray(revokePerms.toList())); put("manifestOnly", manifestOnly); put("sharedUser", sharedUser); put("loader", loader); put("browserSignIn", browserSignIn); put("singleProcess", singleProcess); put("optionalDeps", optionalDeps); put("mapsApiKey", mapsApiKey); put("ignoreCrashes", ignoreCrashes); put("localActivities", localActivities); put("grantAllPerms", grantAllPerms); put("removeAds", removeAds)
        put("disabledComponents", JSONArray(disabledComponents.toList())); put("extraLaunchers", JSONArray(extraLaunchers.toList()))
        put("localeLabels", JSONObject().also { j -> localeLabels.forEach { (k, v) -> j.put(k, v) } })
        put("allowScreenshots", allowScreenshots); put("hideRecentsPreview", hideRecentsPreview); put("exitOnScreenOff", exitOnScreenOff)
        put("incognito", incognito); put("clearNotifsOnExit", clearNotifsOnExit); put("noAutofill", noAutofill)
        put("lockType", lockType); put("lockBio", lockBio); lockPinHash?.let { put("lockPinHash", it) }
        lockPatternHash?.let { put("lockPatternHash", it) }; gateCodeHash?.let { put("gateCodeHash", it) }; put("lockTimeoutSec", lockTimeoutSec)
        put("lockOnScreenOff", lockOnScreenOff); put("calcDisguise", calcDisguise); recipe?.let { put("recipe", it) }
        versionName?.let { put("versionName", it) }; put("versionCodeMode", versionCodeMode); versionCode?.let { put("versionCode", it) }
        put("bypassSignatureCheck", bypassSignatureCheck); put("removePairipLicense", removePairipLicense); put("bypassRootDetection", bypassRootDetection)
        put("showWhenLocked", showWhenLocked); put("pictureInPicture", pictureInPicture); put("tvMode", tvMode)
        put("softInputMode", softInputMode); put("askBatteryUnrestricted", askBatteryUnrestricted); put("makeDebuggable", makeDebuggable)
        put("maxBrightness", maxBrightness); put("forceDark", forceDark); put("fontScale", fontScale.toDouble())
        put("clearCacheOnExit", clearCacheOnExit); put("userAgent", userAgent)
        put("proxyType", proxyType); put("proxyHost", proxyHost); put("proxyPort", proxyPort)
        put("allowScreenSleep", allowScreenSleep); put("timeZone", timeZone)
        put("privateClipboard", privateClipboard); put("spoofAndroidId", spoofAndroidId)
        put("hideDevOptions", hideDevOptions); put("hideVpn", hideVpn); put("hideMockLocation", hideMockLocation)
        put("disableVibration", disableVibration); put("blockWakeLocks", blockWakeLocks)
        put("fakeLocation", fakeLocation)
        if (fakeLat.isFinite()) put("fakeLat", fakeLat)
        if (fakeLng.isFinite()) put("fakeLng", fakeLng)
        put("spoofInstaller", spoofInstaller); put("installerPkg", installerPkg)
        put("hideAccessibility", hideAccessibility)
        put("fakeBattery", fakeBattery); put("fakeBatteryLevel", fakeBatteryLevel)
        put("fakeBatteryCharging", fakeBatteryCharging); put("fakeBatteryTemp", fakeBatteryTemp)
        put("fakeOperator", fakeOperator); put("fakeOpMcc", fakeOpMcc); put("fakeOpMnc", fakeOpMnc)
        put("fakeOpName", fakeOpName); put("fakeOpCountry", fakeOpCountry)
        put("hideWifiInfo", hideWifiInfo)
        put("fakeInstallTime", fakeInstallTime); put("fakeInstallTs", fakeInstallTs)
        put("fakeTime", fakeTime); put("fakeTimeOffsetHours", fakeTimeOffsetHours); put("fakeTimeFreeze", fakeTimeFreeze)
        put("disableLogcat", disableLogcat); put("hideProxyProps", hideProxyProps)
        put("disableSentry", disableSentry); put("disablePlayIntegrity", disablePlayIntegrity)
        put("statusBarColor", statusBarColor); put("navBarColor", navBarColor)
        put("noRelayoutOnRotate", noRelayoutOnRotate); put("noExtractUi", noExtractUi)
        put("muteOnStart", muteOnStart); put("startVolume", startVolume); put("disableAudioFocus", disableAudioFocus)
        put("welcomeMessage", welcomeMessage); put("exitTimerMinutes", exitTimerMinutes)
        put("trustUserCa", trustUserCa); put("clearWebCookiesOnExit", clearWebCookiesOnExit)
        put("disableWebJs", disableWebJs); put("blockPlayStore", blockPlayStore)
        minSdk?.let { put("minSdk", it) }; targetSdk?.let { put("targetSdk", it) }; installLocation?.let { put("installLocation", it) }
        largeHeap?.let { put("largeHeap", it) }; supportsRtl?.let { put("supportsRtl", it) }; extractNativeLibs?.let { put("extractNativeLibs", it) }
    }.toString()

    val versionEdited: Boolean get() = versionName != null || versionCodeMode != "keep" || minSdk != null || targetSdk != null ||
        installLocation != null || largeHeap != null || supportsRtl != null || extractNativeLibs != null

    fun codeMode(): com.milad.micloner.engine.VersionRules.Code = when (versionCodeMode) {
        "bump" -> com.milad.micloner.engine.VersionRules.Code.BUMP
        "set" -> com.milad.micloner.engine.VersionRules.Code.SET
        else -> com.milad.micloner.engine.VersionRules.Code.KEEP
    }

    /** Permissions these switches remove (the existing removal path stays the single source of truth). */
    fun permissionRemovals(): Set<String> = buildSet {
        if (hideOtherApps) addAll(HIDE_OTHER_APPS)
        if (noSharedStorage) addAll(SHARED_STORAGE)
        if (noInternet) add("android.permission.INTERNET")
        if (noBootStart) add("android.permission.RECEIVE_BOOT_COMPLETED")
    }

    /**
     * [sourceVersionCode] = the original's (long) versionCode, for "bump". SDK values this phone cannot install
     * (restored from a backup made on another phone) are dropped instead of failing the install.
     */
    fun applyTo(t: ManifestTweaks, sourceVersionCode: Long = 0, deviceSdk: Int = Build.VERSION.SDK_INT): ManifestTweaks = t.copy(
        versionName = versionName?.trim()?.takeIf { it.isNotEmpty() },
        versionCode = com.milad.micloner.engine.VersionRules.resolveVersionCode(codeMode(), (sourceVersionCode and 0xffffffffL).toInt().coerceAtLeast(0), versionCode),
        minSdk = minSdk?.takeIf { it <= deviceSdk },
        targetSdk = targetSdk?.takeIf { it >= com.milad.micloner.engine.VersionRules.minInstallableTarget(deviceSdk) && it >= (minSdk ?: 1) },
        installLocation = installLocation,
        largeHeap = largeHeap, supportsRtl = supportsRtl, extractNativeLibs = extractNativeLibs?.takeIf { it },
        shareTargets = shareMenu, processText = textMenu, staticShortcuts = appShortcuts, widgets = widgets, qsTiles = qsTiles,
        autoRemoveFromRecents = autoRemoveRecents, privateComponents = privateComponents, blockCleartext = blockCleartext,
        analyticsOff = analyticsOff, keepDataOnUninstall = keepDataOnUninstall, noLegacyStorage = noSharedStorage,
        singleProcess = singleProcess, optionalDeps = optionalDeps, mapsApiKey = mapsApiKey.trim().takeIf { it.isNotEmpty() },
        localActivities = localActivities, removeAdComponents = removeAds,
        stripDebuggable = if (makeDebuggable) false else t.stripDebuggable,
        showWhenLocked = showWhenLocked, pictureInPicture = pictureInPicture, tvMode = tvMode,
        softInputMode = softInputMode, askBatteryUnrestricted = askBatteryUnrestricted, makeDebuggable = makeDebuggable,
        forceDark = forceDark,
        disableSentry = disableSentry,
        noRelayoutOnRotate = noRelayoutOnRotate,
        trustUserCa = trustUserCa,
    )

    /** Keys for micloner/stub.properties. */
    fun stubProps(): Map<String, String> = buildMap {
        if (bypassSignatureCheck) put("sig.bypass", "1")
        if (browserSignIn) put("signin.browser", "1")
        if (ignoreCrashes) put("crash.ignoreBenign", "1")
        if (noScreenshots) put("ui.secure", "1")
        if (keepScreenOn) put("ui.keepScreenOn", "1")
        if (fullscreen) { put("ui.fullscreen", "1"); if (cutout) put("ui.cutout", "1") }
        if (clearCache) put("start.clearCache", "1")
        if (locale.isNotEmpty()) put("locale", locale)
        // v1.5.0
        if (allowScreenshots && !noScreenshots) put("ui.allowShots", "1")
        if (hideRecentsPreview) put("ui.hideRecents", "1")
        if (exitOnScreenOff) put("run.exitOnScreenOff", "1")
        if (incognito) put("start.incognito", "1")
        if (clearNotifsOnExit) put("run.clearNotifsOnExit", "1")
        if (noAutofill) put("ui.noAutofill", "1")
        // v2.5.0
        if (maxBrightness) put("ui.maxBrightness", "1")
        if (forceDark) put("ui.forceDark", "1")
        if (fontScale in 0.6f..2.0f) put("ui.fontScale", fontScale.toString())
        if (clearCacheOnExit) put("run.clearCacheOnExit", "1")
        if (askBatteryUnrestricted) put("run.askBatteryUnrestricted", "1")
        userAgent.replace('\r', ' ').replace('\n', ' ').trim().takeIf { it.isNotEmpty() }?.let { put("net.userAgent", it) }
        val cleanHost = proxyHost.replace("\r", "").replace("\n", "").trim()
        if (cleanHost.isNotEmpty() && proxyPort in 1..65535) {
            put("net.proxyType", if (proxyType.equals("socks", ignoreCase = true)) "socks" else "http")
            put("net.proxyHost", cleanHost)
            put("net.proxyPort", proxyPort.toString())
        }
        // v2.5.2
        if (allowScreenSleep && !keepScreenOn) put("ui.allowScreenSleep", "1")
        timeZone.replace("\r", "").replace("\n", "").trim()
            .takeIf { com.milad.micloner.stub.StubConfig.isValidTimeZoneId(it) }
            ?.let { put("ui.timeZone", it) }
        // v2.8.0
        if (spoofInstaller) put("installer.pkg", installerPkg.trim().ifEmpty { "com.android.vending" })
        if (fakeInstallTime && fakeInstallTs > 0L) put("install.time", fakeInstallTs.toString())
        statusBarColor.trim().takeIf { it.isNotEmpty() }?.let { put("ui.statusBarColor", it) }
        navBarColor.trim().takeIf { it.isNotEmpty() }?.let { put("ui.navBarColor", it) }
        if (noExtractUi) put("ui.noExtractUi", "1")
        if (muteOnStart) put("audio.muteOnStart", "1")
        if (startVolume in 0..100) put("audio.startVolume", startVolume.toString())
        welcomeMessage.replace('\r', ' ').replace('\n', ' ').trim().takeIf { it.isNotEmpty() }?.let { put("start.welcomeMessage", it) }
        if (exitTimerMinutes > 0) put("run.exitTimerMin", exitTimerMinutes.coerceIn(1, 1440).toString())
        if (clearWebCookiesOnExit) put("run.clearWebCookiesOnExit", "1")
        // v1.6.0: lock (PIN / pattern) and calculator disguise are independent, each with its own secret.
        if (lockActive || disguiseActive) {
            put("lock.type", if (lockActive) lockType else "")
            if (lockActive && lockType == "pin") put("lock.pin", lockPinHash!!)
            if (lockActive && lockType == "pattern") put("lock.pattern", lockPatternHash!!)
            if (lockActive && lockBio) put("lock.bio", "1")
            put("lock.timeoutSec", lockTimeoutSec.coerceAtLeast(0).toString())
            if (lockOnScreenOff) put("lock.onScreenOff", "1")
            if (disguiseActive) { put("gate.calc", "1"); put("gate.code", gateCodeHash!!) }
        }
    }

    /** v1.7.7 + v2.6.2 + v2.8.0 dex-level code patches wanted for this clone. */
    val wantsCodePatch: Boolean get() = removeAds || (allowScreenshots && !noScreenshots) ||
        privateClipboard || spoofAndroidId || hideDevOptions || hideVpn || hideMockLocation ||
        disableVibration || blockWakeLocks || fakeLocation || userAgent.isNotBlank() ||
        spoofInstaller || hideAccessibility || fakeBattery || fakeOperator || hideWifiInfo ||
        fakeTime || disableLogcat || hideProxyProps || disableSentry || disableAudioFocus ||
        disableWebJs || blockPlayStore

    /** v2.6.2 + v2.8.0 keys for micloner/rt.properties (read by CloneRt inside the clone). */
    fun rtProps(androidId: String? = null): Map<String, String> = buildMap {
        if (spoofAndroidId && !androidId.isNullOrBlank()) put("id.android", androidId.trim())
        if (hideDevOptions) put("hide.devOptions", "1")
        if (hideMockLocation) put("hide.mockLocation", "1")
        if (fakeLocation && fakeLat.isFinite() && fakeLng.isFinite() && fakeLat in -90.0..90.0 && fakeLng in -180.0..180.0) {
            put("loc.lat", String.format(java.util.Locale.US, "%.6f", fakeLat))
            put("loc.lng", String.format(java.util.Locale.US, "%.6f", fakeLng))
        }
        userAgent.replace('\r', ' ').replace('\n', ' ').trim().takeIf { it.isNotEmpty() }?.let { put("net.userAgent", it) }
        if (spoofInstaller) put("installer.pkg", installerPkg.trim().ifEmpty { "com.android.vending" })
        if (fakeBattery) {
            put("bat.level", fakeBatteryLevel.coerceIn(0, 100).toString())
            put("bat.charging", if (fakeBatteryCharging) "1" else "0")
            put("bat.temp", fakeBatteryTemp.coerceIn(-20, 80).toString())
        }
        if (fakeOperator) {
            put("op.mcc", fakeOpMcc.trim().ifEmpty { "310" })
            put("op.mnc", fakeOpMnc.trim().ifEmpty { "260" })
            put("op.name", fakeOpName.trim().ifEmpty { "Carrier" })
            put("op.country", fakeOpCountry.trim().lowercase(java.util.Locale.US).ifEmpty { "us" })
        }
        if (fakeTime) {
            val offsetMs = fakeTimeOffsetHours.toLong() * 3600_000L
            put("time.offsetMs", offsetMs.toString())
            if (fakeTimeFreeze) put("time.freeze", "1")
        }
    }

    /** #38 a PIN or pattern lock is set up for this clone. */
    val lockActive: Boolean get() = (lockType == "pin" && lockPinHash != null) || (lockType == "pattern" && lockPatternHash != null)
    /** #39 the calculator disguise is on and has its own code. */
    val disguiseActive: Boolean get() = calcDisguise && gateCodeHash != null

    val needsStub: Boolean get() = loader || ignoreCrashes || noScreenshots || keepScreenOn || allowScreenSleep || fullscreen || clearCache || locale.isNotEmpty() ||
        allowScreenshots || hideRecentsPreview || exitOnScreenOff || incognito || clearNotifsOnExit || noAutofill || lockActive || disguiseActive ||
        bypassSignatureCheck || maxBrightness || forceDark || fontScale in 0.6f..2.0f || clearCacheOnExit || askBatteryUnrestricted ||
        userAgent.isNotBlank() || timeZone.isNotBlank() || (proxyHost.isNotBlank() && proxyPort in 1..65535) ||
        spoofInstaller || fakeInstallTime || statusBarColor.isNotBlank() || navBarColor.isNotBlank() ||
        noExtractUi || muteOnStart || startVolume >= 0 || welcomeMessage.isNotBlank() || exitTimerMinutes > 0 || clearWebCookiesOnExit

    /** ABIs to leave out: every known ABI this phone can't run (never one it supports). */
    fun abisToDrop(): Set<String> = if (!dropAbis) emptySet() else KNOWN_ABIS - Build.SUPPORTED_ABIS.toSet()

    val needsShizuku: Boolean get() = battery.isNotEmpty() || samePermissions || grantAllPerms || denyOps.isNotEmpty() || revokePerms.isNotEmpty()

    companion object {
        const val PIN_MIN = 4
        const val PIN_MAX = 16

        /** v1.6.0 pattern (cells "0".."8" in drawing order), hashed like the stub expects. */
        fun hashClonePattern(encoded: String): String = hashClonePin(com.milad.micloner.stub.PatternCodec.secret(encoded))

        /** #38/#39 the clone's own PIN / calculator code, hashed like the stub expects (PBKDF2-HMAC-SHA256, 20 000 rounds). */
        fun hashClonePin(pin: String): String {
            val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            val it = 20_000
            val h = com.milad.micloner.stub.PinCheck.pbkdf2(pin.toCharArray(), salt, it)
            fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
            return "${hex(salt)}:$it:${hex(h)}"
        }

        val NEW = CloneOptions()
        val LEGACY = CloneOptions(keepDataOnUninstall = false, dropAbis = false)

        val HIDE_OTHER_APPS = setOf("android.permission.QUERY_ALL_PACKAGES", "com.android.permission.GET_INSTALLED_APPS")
        val SHARED_STORAGE = setOf(
            "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED", "android.permission.ACCESS_MEDIA_LOCATION",
        )
        val KNOWN_ABIS = setOf("armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64", "riscv64")
        /** Deny silently (App Ops "ignore"): key → ops. */
        val DENY_GROUPS = linkedMapOf(
            "contacts" to listOf("READ_CONTACTS", "WRITE_CONTACTS"),
            "calendar" to listOf("READ_CALENDAR", "WRITE_CALENDAR"),
            "calllog" to listOf("READ_CALL_LOG", "WRITE_CALL_LOG"),
            "sms" to listOf("READ_SMS", "RECEIVE_SMS", "SEND_SMS"),
            "camera" to listOf("CAMERA"),
            "mic" to listOf("RECORD_AUDIO"),
            "location" to listOf("COARSE_LOCATION", "FINE_LOCATION"),
            "clipboard" to listOf("READ_CLIPBOARD"),
            "vibrate" to listOf("VIBRATE"),
        )

        /** 1.5.0 options: "inAppLock" pin / bio → PIN lock; with the calculator on, the calculator alone guarded the app. */
        private fun lockTypeOf(o: JSONObject): String {
            if (o.has("lockType")) return o.optString("lockType", "")
            if (o.optBoolean("calcDisguise")) return ""
            return when (o.optString("inAppLock", "")) { "pin", "bio" -> "pin"; else -> "" }
        }

        fun fromJson(s: String?): CloneOptions? = runCatching {
            val o = JSONObject(s ?: return null)
            val d = NEW
            CloneOptions(
                hideIcon = o.optBoolean("hideIcon", d.hideIcon), pinShortcut = o.optBoolean("pinShortcut", d.pinShortcut),
                shareMenu = o.optBoolean("shareMenu", d.shareMenu), textMenu = o.optBoolean("textMenu", d.textMenu),
                appShortcuts = o.optBoolean("appShortcuts", d.appShortcuts), widgets = o.optBoolean("widgets", d.widgets),
                qsTiles = o.optBoolean("qsTiles", d.qsTiles), autoRemoveRecents = o.optBoolean("autoRemoveRecents", d.autoRemoveRecents),
                hideOtherApps = o.optBoolean("hideOtherApps"), analyticsOff = o.optBoolean("analyticsOff"),
                noScreenshots = o.optBoolean("noScreenshots"), privateComponents = o.optBoolean("privateComponents"),
                noSharedStorage = o.optBoolean("noSharedStorage"), noInternet = o.optBoolean("noInternet"),
                blockCleartext = o.optBoolean("blockCleartext"), keepScreenOn = o.optBoolean("keepScreenOn"),
                fullscreen = o.optBoolean("fullscreen"), cutout = o.optBoolean("cutout"), locale = o.optString("locale", ""),
                keepDataOnUninstall = o.optBoolean("keepDataOnUninstall", d.keepDataOnUninstall), clearCache = o.optBoolean("clearCache"),
                dropAbis = o.optBoolean("dropAbis", d.dropAbis), noBootStart = o.optBoolean("noBootStart"),
                battery = o.optString("battery", ""), samePermissions = o.optBoolean("samePermissions"),
                denyOps = o.optJSONArray("denyOps")?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet(),
                revokePerms = o.optJSONArray("revokePerms")?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet(),
                manifestOnly = o.optBoolean("manifestOnly"), sharedUser = o.optString("sharedUser", "remove"), loader = o.optBoolean("loader") || o.optBoolean("browserSignIn"), browserSignIn = o.optBoolean("browserSignIn"), singleProcess = o.optBoolean("singleProcess"), optionalDeps = o.optBoolean("optionalDeps"), mapsApiKey = o.optString("mapsApiKey", ""), ignoreCrashes = o.optBoolean("ignoreCrashes"), localActivities = o.optBoolean("localActivities"), grantAllPerms = o.optBoolean("grantAllPerms"), removeAds = o.optBoolean("removeAds"), bypassSignatureCheck = o.optBoolean("bypassSignatureCheck"), removePairipLicense = o.optBoolean("removePairipLicense"), bypassRootDetection = o.optBoolean("bypassRootDetection"),
                disabledComponents = o.optJSONArray("disabledComponents")?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet(),
                extraLaunchers = o.optJSONArray("extraLaunchers")?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet(),
                localeLabels = o.optJSONObject("localeLabels")?.let { j -> j.keys().asSequence().associateWith { k -> j.optString(k) } } ?: emptyMap(),
                allowScreenshots = o.optBoolean("allowScreenshots"), hideRecentsPreview = o.optBoolean("hideRecentsPreview"),
                exitOnScreenOff = o.optBoolean("exitOnScreenOff"), incognito = o.optBoolean("incognito"),
                clearNotifsOnExit = o.optBoolean("clearNotifsOnExit"), noAutofill = o.optBoolean("noAutofill"),
                lockType = lockTypeOf(o), lockBio = if (o.has("lockType")) o.optBoolean("lockBio") else o.optString("inAppLock") == "bio",
                lockPinHash = o.optString("lockPinHash").takeIf { it.isNotEmpty() },
                lockPatternHash = o.optString("lockPatternHash").takeIf { it.isNotEmpty() },
                // 1.5.0: the calculator used the clone's PIN as its code
                gateCodeHash = o.optString("gateCodeHash").takeIf { it.isNotEmpty() }
                    ?: if (!o.has("lockType") && o.optBoolean("calcDisguise")) o.optString("lockPinHash").takeIf { it.isNotEmpty() } else null,
                lockTimeoutSec = o.optInt("lockTimeoutSec", 60), lockOnScreenOff = o.optBoolean("lockOnScreenOff", true),
                calcDisguise = o.optBoolean("calcDisguise"), recipe = o.optString("recipe").takeIf { it.isNotEmpty() },
                versionName = if (o.has("versionName")) o.optString("versionName") else null,
                versionCodeMode = o.optString("versionCodeMode", "keep"),
                versionCode = if (o.has("versionCode")) o.optInt("versionCode") else null,
                minSdk = if (o.has("minSdk")) o.optInt("minSdk") else null,
                targetSdk = if (o.has("targetSdk")) o.optInt("targetSdk") else null,
                installLocation = if (o.has("installLocation")) o.optInt("installLocation") else null,
                largeHeap = if (o.has("largeHeap")) o.optBoolean("largeHeap") else null,
                supportsRtl = if (o.has("supportsRtl")) o.optBoolean("supportsRtl") else null,
                extractNativeLibs = if (o.has("extractNativeLibs")) o.optBoolean("extractNativeLibs") else null,
                showWhenLocked = o.optBoolean("showWhenLocked"),
                pictureInPicture = o.optBoolean("pictureInPicture"),
                tvMode = o.optBoolean("tvMode"),
                softInputMode = o.optString("softInputMode", ""),
                askBatteryUnrestricted = o.optBoolean("askBatteryUnrestricted"),
                makeDebuggable = o.optBoolean("makeDebuggable"),
                maxBrightness = o.optBoolean("maxBrightness"),
                forceDark = o.optBoolean("forceDark"),
                fontScale = o.optDouble("fontScale", 0.0).toFloat().let { if (it in 0.6f..2.0f) it else 0f },
                clearCacheOnExit = o.optBoolean("clearCacheOnExit"),
                userAgent = o.optString("userAgent", ""),
                proxyType = o.optString("proxyType", "http"),
                proxyHost = o.optString("proxyHost", ""),
                proxyPort = o.optInt("proxyPort", 0).let { if (it in 1..65535) it else 0 },
                allowScreenSleep = o.optBoolean("allowScreenSleep"),
                timeZone = o.optString("timeZone", ""),
                privateClipboard = o.optBoolean("privateClipboard"),
                spoofAndroidId = o.optBoolean("spoofAndroidId"),
                hideDevOptions = o.optBoolean("hideDevOptions"),
                hideVpn = o.optBoolean("hideVpn"),
                hideMockLocation = o.optBoolean("hideMockLocation"),
                disableVibration = o.optBoolean("disableVibration"),
                blockWakeLocks = o.optBoolean("blockWakeLocks"),
                fakeLocation = o.optBoolean("fakeLocation"),
                fakeLat = o.optDouble("fakeLat", 35.6892).let { if (it.isFinite() && it in -90.0..90.0) it else 35.6892 },
                fakeLng = o.optDouble("fakeLng", 51.3890).let { if (it.isFinite() && it in -180.0..180.0) it else 51.3890 },
                spoofInstaller = o.optBoolean("spoofInstaller"),
                installerPkg = o.optString("installerPkg", "com.android.vending").ifBlank { "com.android.vending" },
                hideAccessibility = o.optBoolean("hideAccessibility"),
                fakeBattery = o.optBoolean("fakeBattery"),
                fakeBatteryLevel = o.optInt("fakeBatteryLevel", 85).coerceIn(0, 100),
                fakeBatteryCharging = o.optBoolean("fakeBatteryCharging"),
                fakeBatteryTemp = o.optInt("fakeBatteryTemp", 30).coerceIn(-20, 80),
                fakeOperator = o.optBoolean("fakeOperator"),
                fakeOpMcc = o.optString("fakeOpMcc", "310"),
                fakeOpMnc = o.optString("fakeOpMnc", "260"),
                fakeOpName = o.optString("fakeOpName", "T-Mobile"),
                fakeOpCountry = o.optString("fakeOpCountry", "us"),
                hideWifiInfo = o.optBoolean("hideWifiInfo"),
                fakeInstallTime = o.optBoolean("fakeInstallTime"),
                fakeInstallTs = o.optLong("fakeInstallTs", 0L).coerceAtLeast(0L),
                fakeTime = o.optBoolean("fakeTime"),
                fakeTimeOffsetHours = o.optInt("fakeTimeOffsetHours", 0),
                fakeTimeFreeze = o.optBoolean("fakeTimeFreeze"),
                disableLogcat = o.optBoolean("disableLogcat"),
                hideProxyProps = o.optBoolean("hideProxyProps"),
                disableSentry = o.optBoolean("disableSentry"),
                disablePlayIntegrity = o.optBoolean("disablePlayIntegrity"),
                statusBarColor = o.optString("statusBarColor", ""),
                navBarColor = o.optString("navBarColor", ""),
                noRelayoutOnRotate = o.optBoolean("noRelayoutOnRotate"),
                noExtractUi = o.optBoolean("noExtractUi"),
                muteOnStart = o.optBoolean("muteOnStart"),
                startVolume = o.optInt("startVolume", -1).coerceIn(-1, 100),
                disableAudioFocus = o.optBoolean("disableAudioFocus"),
                welcomeMessage = o.optString("welcomeMessage", ""),
                exitTimerMinutes = o.optInt("exitTimerMinutes", 0).coerceIn(0, 1440),
                trustUserCa = o.optBoolean("trustUserCa"),
                clearWebCookiesOnExit = o.optBoolean("clearWebCookiesOnExit"),
                disableWebJs = o.optBoolean("disableWebJs"),
                blockPlayStore = o.optBoolean("blockPlayStore"),
            )
        }.getOrNull()
    }
}
