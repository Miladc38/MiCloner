package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.value.ValueType

/**
 * v1.3.1 "Version & SDK" quick edit (like Apktool M's Quick edit): versionName / versionCode / uses-sdk /
 * installLocation and a few safe <application> flags. Attribute ids checked against platforms/android-35.
 * Pure rules ([AndroidVersions], [VersionRules]) are shared with the editor so the UI and the engine agree.
 */
object VersionEdits {
    const val ID_VERSION_CODE = 0x0101021b
    const val ID_VERSION_NAME = 0x0101021c
    const val ID_INSTALL_LOCATION = 0x010102b7
    const val ID_LARGE_HEAP = 0x0101035a
    const val ID_SUPPORTS_RTL = 0x010103af
    const val ID_EXTRACT_NATIVE_LIBS = 0x010104ea

    fun apply(manifest: AndroidManifestBlock, t: ManifestTweaks, isBase: Boolean, report: PatchReport) {
        // Base and every split must carry the same versionCode, so code (and name, for consistency) go everywhere.
        t.versionCode?.let { manifest.setVersionCode(it); count(report, "versionCode") }
        t.versionName?.takeIf { it.isNotBlank() }?.let { manifest.setVersionName(it.trim()); count(report, "versionName") }
        if (!isBase) return
        t.minSdk?.let { manifest.setMinSdkVersion(it); count(report, "minSdk") }
        t.targetSdk?.let { manifest.setTargetSdkVersion(it); count(report, "targetSdk") }
        t.installLocation?.let { loc ->
            val root = manifest.manifestElement
            if (loc == ManifestTweaks.INSTALL_LOC_UNSET) root.removeAttributesWithId(ID_INSTALL_LOCATION)
            else root.getOrCreateAndroidAttribute("installLocation", ID_INSTALL_LOCATION).setTypeAndData(ValueType.DEC, loc)
            count(report, "installLocation")
        }
        val app = manifest.orCreateApplicationElement
        t.largeHeap?.let { app.getOrCreateAndroidAttribute("largeHeap", ID_LARGE_HEAP).setValueAsBoolean(it); count(report, "largeHeap") }
        t.supportsRtl?.let { app.getOrCreateAndroidAttribute("supportsRtl", ID_SUPPORTS_RTL).setValueAsBoolean(it); count(report, "supportsRtl") }
        if (t.extractNativeLibs == true) {
            app.getOrCreateAndroidAttribute("extractNativeLibs", ID_EXTRACT_NATIVE_LIBS).setValueAsBoolean(true); count(report, "extractNativeLibs")
        }
    }

    private fun count(r: PatchReport, k: String) { r.options.merge(k, 1, Int::plus) }
}

/** Android API levels with their names (shown in the SDK dropdowns). */
object AndroidVersions {
    val NAMES: Map<Int, String> = linkedMapOf(
        21 to "5.0 Lollipop", 22 to "5.1 Lollipop", 23 to "6.0 Marshmallow", 24 to "7.0 Nougat", 25 to "7.1 Nougat",
        26 to "8.0 Oreo", 27 to "8.1 Oreo", 28 to "9 Pie", 29 to "10", 30 to "11", 31 to "12", 32 to "12L",
        33 to "13", 34 to "14", 35 to "15", 36 to "16", 37 to "17",
    )
    fun label(api: Int): String = NAMES[api]?.let { "$api (Android $it)" } ?: "$api"
    val LEVELS: List<Int> get() = NAMES.keys.toList()
}

/** Decisions the editor shows and the coordinator re-checks before building. */
object VersionRules {
    /** Lowest targetSdk the platform installs: Android 14 (API 34) blocks targetSdk < 23. */
    fun minInstallableTarget(deviceSdk: Int): Int = if (deviceSdk >= 34) 23 else 1

    /** Mi Cloner's injected helper (data export/import, device profile, screen options) needs the PHONE on API 28+. */
    const val STUB_MIN_DEVICE_SDK = 28

    /** Android 17+ ignores Build.* profile values for apps targeting 37+ (research/07). */
    fun profileBuildFieldsApply(deviceSdk: Int, targetSdk: Int): Boolean = !(deviceSdk >= 37 && targetSdk >= 37)

    enum class Code { KEEP, BUMP, SET }

    fun resolveVersionCode(mode: Code, original: Int, value: Int?): Int? = when (mode) {
        Code.KEEP -> null
        Code.BUMP -> if (original < Int.MAX_VALUE) original + 1 else original
        Code.SET -> value?.coerceIn(1, Int.MAX_VALUE)
    }

    /** true when installing [newCode] over an installed clone with [installedCode] fails (downgrade). */
    fun isDowngrade(newCode: Long, installedCode: Long?): Boolean = installedCode != null && newCode < installedCode

    sealed interface Sdk {
        data object Ok : Sdk
        /** Will not install on this phone. */
        data class Blocked(val reason: String) : Sdk
        /** Installs, but the app may crash or behave differently. */
        data class Warn(val reason: String) : Sdk
    }

    fun checkMinSdk(newMin: Int, originalMin: Int, deviceSdk: Int): Sdk = when {
        newMin > deviceSdk -> Sdk.Blocked("min_above_device")
        newMin < originalMin -> Sdk.Warn("min_below_original")
        else -> Sdk.Ok
    }

    fun checkTargetSdk(newTarget: Int, originalTarget: Int, newMin: Int, deviceSdk: Int): Sdk = when {
        newTarget < minInstallableTarget(deviceSdk) -> Sdk.Blocked("target_too_old")
        newTarget < newMin -> Sdk.Blocked("target_below_min")
        newTarget != originalTarget -> Sdk.Warn(if (newTarget < originalTarget) "target_lowered" else "target_raised")
        else -> Sdk.Ok
    }
}
