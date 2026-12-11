package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.3.1: "Version & SDK" quick edit + evidence-based compatibility scan. */
class VersionEditsTest {
    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    private fun clone(apks: List<File>, work: String, t: ManifestTweaks, pkg: String = "com.example.hello.clone5"): List<File> = runBlocking {
        val dir = File("build/$work").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val ev = CloneEngine(key).clone(CloneRequest(apks, pkg, tweaks = t), dir).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        ev.filterIsInstance<CloneEvent.Finished>().single().result.apks
    }

    private fun <T> manifestOf(f: File, block: (com.reandroid.arsc.chunk.xml.AndroidManifestBlock) -> T): T =
        ApkModule.loadApkFile(f).use { m -> m.setLoadDefaultFramework(false); block(m.androidManifest) }

    @Test
    fun appliesVersionSdkAndAppFlags() {
        val out = clone(listOf(sample), "ve-all", ManifestTweaks(
            versionName = "9.9-clone", versionCode = 4242, minSdk = 24, targetSdk = 33,
            installLocation = 1, largeHeap = true, supportsRtl = true, extractNativeLibs = true,
        )).single()
        manifestOf(out) { m ->
            assertEquals("9.9-clone", m.versionName)
            assertEquals(4242, m.versionCode)
            assertEquals(24, m.minSdkVersion)
            assertEquals(33, m.targetSdkVersion)
            assertEquals(1, m.manifestElement.searchAttributeByResourceId(VersionEdits.ID_INSTALL_LOCATION).data)
            val app = m.applicationElement
            assertEquals(true, app.searchAttributeByResourceId(VersionEdits.ID_LARGE_HEAP).valueAsBoolean)
            assertEquals(true, app.searchAttributeByResourceId(VersionEdits.ID_SUPPORTS_RTL).valueAsBoolean)
            assertEquals(true, app.searchAttributeByResourceId(VersionEdits.ID_EXTRACT_NATIVE_LIBS).valueAsBoolean)
        }
        assertTrue(ApkVerifier.Builder(out).build().verify().isVerified)
        // the scanner reads the edited values back (same code path the editor uses for originals)
        val r = CompatScanner.scan(listOf(out))
        assertEquals(4242, r.versionCode); assertEquals("9.9-clone", r.versionName); assertEquals(24, r.minSdk); assertEquals(33, r.targetSdk)
        assertEquals(1, r.installLocation); assertEquals(true, r.largeHeap)
    }

    @Test
    fun defaultsKeepOriginalValues() {
        val orig = manifestOf(sample) { listOf(it.versionCode, it.versionName, it.minSdkVersion, it.targetSdkVersion) }
        val out = clone(listOf(sample), "ve-none", ManifestTweaks()).single()
        val now = manifestOf(out) { listOf(it.versionCode, it.versionName, it.minSdkVersion, it.targetSdkVersion) }
        assertEquals(orig, now)
        manifestOf(out) { m ->
            assertNull(m.manifestElement.searchAttributeByResourceId(VersionEdits.ID_INSTALL_LOCATION))
            assertNull(m.applicationElement.searchAttributeByResourceId(VersionEdits.ID_LARGE_HEAP))
        }
    }

    @Test
    fun installLocationUnsetRemovesAttributeAndExtractFalseIsIgnored() {
        val first = clone(listOf(sample), "ve-loc1", ManifestTweaks(installLocation = 2)).single()
        val second = clone(listOf(first), "ve-loc2", ManifestTweaks(installLocation = ManifestTweaks.INSTALL_LOC_UNSET, extractNativeLibs = false), "com.example.hello.clone6").single()
        val before = manifestOf(first) { it.applicationElement.searchAttributeByResourceId(VersionEdits.ID_EXTRACT_NATIVE_LIBS)?.valueAsString }
        manifestOf(second) { m ->
            assertNull(m.manifestElement.searchAttributeByResourceId(VersionEdits.ID_INSTALL_LOCATION))
            // extractNativeLibs=false is never written by us: the value stays whatever the original had
            assertEquals(before, m.applicationElement.searchAttributeByResourceId(VersionEdits.ID_EXTRACT_NATIVE_LIBS)?.valueAsString)
        }
    }

    @Test
    fun versionCodeGoesToBaseAndSplits() {
        val work = File("build/ve-split-src").apply { deleteRecursively(); mkdirs() }
        val split = File(work, "split_config.xxhdpi.apk")
        ApkModule.loadApkFile(sample).use { m ->
            m.setLoadDefaultFramework(false)
            val man = m.androidManifest
            man.setSplit("config.xxhdpi", true)
            man.applicationElement.listElements("activity").forEach { it.removeSelf() }
            man.applicationElement.listElements("provider").forEach { it.removeSelf() }
            m.listDexFiles().forEach { m.removeInputSource(it.alias) }
            man.refreshFull()
            m.writeApk(split)
        }
        val apks = clone(listOf(sample, split), "ve-split", ManifestTweaks(versionCode = 777, targetSdk = 34))
        assertEquals(2, apks.size)
        assertEquals(listOf(777, 777), apks.map { f -> manifestOf(f) { it.versionCode } })
    }

    @Test
    fun rules() {
        assertEquals(23, VersionRules.minInstallableTarget(34))
        assertEquals(1, VersionRules.minInstallableTarget(33))
        assertTrue(VersionRules.checkTargetSdk(22, 30, 21, 34) is VersionRules.Sdk.Blocked)
        assertTrue(VersionRules.checkTargetSdk(22, 30, 21, 33) is VersionRules.Sdk.Warn)
        assertTrue(VersionRules.checkTargetSdk(30, 30, 21, 34) is VersionRules.Sdk.Ok)
        assertTrue(VersionRules.checkTargetSdk(24, 30, 26, 34) is VersionRules.Sdk.Blocked)
        assertTrue(VersionRules.checkMinSdk(35, 21, 34) is VersionRules.Sdk.Blocked)
        assertTrue(VersionRules.checkMinSdk(19, 21, 34) is VersionRules.Sdk.Warn)
        assertTrue(VersionRules.checkMinSdk(26, 21, 34) is VersionRules.Sdk.Ok)
        assertEquals(null, VersionRules.resolveVersionCode(VersionRules.Code.KEEP, 10, 5))
        assertEquals(11, VersionRules.resolveVersionCode(VersionRules.Code.BUMP, 10, null))
        assertEquals(5, VersionRules.resolveVersionCode(VersionRules.Code.SET, 10, 5))
        assertTrue(VersionRules.isDowngrade(5, 10)); assertFalse(VersionRules.isDowngrade(11, 10)); assertFalse(VersionRules.isDowngrade(1, null))
        assertFalse(VersionRules.profileBuildFieldsApply(37, 37)); assertTrue(VersionRules.profileBuildFieldsApply(36, 37)); assertTrue(VersionRules.profileBuildFieldsApply(37, 36))
        assertEquals("34 (Android 14)", AndroidVersions.label(34))
    }

    // ---- compatibility scan: evidence only --------------------------------------------------------

    private fun fabricate(name: String, edit: (com.reandroid.arsc.chunk.xml.AndroidManifestBlock) -> Unit): File {
        val dir = File("build/ve-scan").apply { mkdirs() }
        val out = File(dir, "$name.apk")
        ApkModule.loadApkFile(sample).use { m ->
            m.setLoadDefaultFramework(false)
            edit(m.androidManifest)
            m.androidManifest.refreshFull()
            m.writeApk(out)
        }
        return out
    }

    private fun component(m: com.reandroid.arsc.chunk.xml.AndroidManifestBlock, tag: String, cls: String, action: String? = null) {
        val el = m.applicationElement.newElement(tag)
        el.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(cls)
        if (action != null) {
            val f = el.newElement("intent-filter")
            f.newElement("action").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(action)
        }
    }

    @Test
    fun signInLibraryLeftoverInManifestIsNotAWarning() {
        val apk = fabricate("signin-leftover") { m ->
            component(m, "activity", "com.google.android.gms.auth.api.signin.internal.SignInHubActivity")
            m.addUsesPermission("com.google.android.c2dm.permission.RECEIVE")
            component(m, "meta-data", "com.google.android.gms.version")
        }
        val r = CompatScanner.scan(listOf(apk))
        assertFalse(r.risks.toString(), CompatScanner.Risk.GOOGLE_LOGIN in r.risks)
        assertFalse(r.risks.toString(), CompatScanner.Risk.PUSH in r.risks)
        assertEquals(CompatScanner.Level.LOW, r.level)
    }

    @Test
    fun realUsageIsReportedWithEvidence() {
        val apk = fabricate("fcm-billing") { m ->
            component(m, "service", "com.example.hello.PushService", "com.google.firebase.MESSAGING_EVENT")
            m.addUsesPermission("com.android.vending.BILLING")
        }
        val r = CompatScanner.scan(listOf(apk))
        assertTrue(CompatScanner.Risk.PUSH in r.risks)
        assertTrue(r.evidence[CompatScanner.Risk.PUSH]!!.contains("PushService"))
        assertTrue(CompatScanner.Risk.BILLING in r.risks)
        assertFalse(CompatScanner.Risk.GOOGLE_LOGIN in r.risks)
    }

    @Test
    fun dexMarkerSearch() {
        val fake = ("dex\n035\u0000....Lcom/foo/Bar;....Lcom/google/android/gms/auth/api/signin/GoogleSignIn;...").toByteArray()
        assertEquals(listOf("Lcom/google/android/gms/auth/api/signin/GoogleSignIn;"), CompatScanner.dexMarkers(fake, CompatScanner.GOOGLE_LOGIN_DEX))
        assertTrue(CompatScanner.dexMarkers("nothing here".toByteArray(), CompatScanner.GOOGLE_LOGIN_DEX).isEmpty())
        // the sample app references none of the APIs
        val r = CompatScanner.scan(listOf(sample))
        assertTrue(r.risks.isEmpty())
        assertTrue(r.versionCode >= 0)
    }
}
