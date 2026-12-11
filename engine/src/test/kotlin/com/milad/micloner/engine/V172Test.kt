package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.7.2: one cloning method (internal engine choice) and the App Cloner-documented compatibility options. */
class V172Test {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    private fun signals(protected: String? = null, flutter: Boolean = false) = EngineAdvisor.Signals(
        frameworks = if (flutter) mapOf(EngineAdvisor.Reason.FLUTTER to "libflutter.so") else emptyMap(),
        nativeBytes = 0, totalBytes = 1000, nativeNamesPackage = null, dexContainer = false, protectedEvidence = protected,
    )

    @Test
    fun engineChoiceIsOnlyRepackageOrLoader() {
        assertEquals(listOf("REPACKAGE", "LOADER"), EngineAdvisor.Engine.entries.map { it.name })
        assertEquals(EngineAdvisor.Engine.REPACKAGE, EngineAdvisor.advise(signals(), loaderAvailable = true).engine)
        assertEquals(EngineAdvisor.Engine.LOADER, EngineAdvisor.advise(signals(flutter = true), loaderAvailable = true).engine)
    }

    @Test
    fun protectedAppsKeepTheirCodeWithTheLoader() {
        val a = EngineAdvisor.advise(signals(protected = "anti_tamper: com.pairip.application.Application"), loaderAvailable = true)
        assertEquals(EngineAdvisor.Engine.LOADER, a.engine)
        assertTrue(EngineAdvisor.Reason.PROTECTED in a.reasons)
        val old = EngineAdvisor.advise(signals(protected = "banking"), loaderAvailable = false)
        assertEquals(EngineAdvisor.Engine.REPACKAGE, old.engine)
        assertTrue(EngineAdvisor.Reason.LOADER_UNAVAILABLE in old.reasons)
    }

    @Test
    fun singleProcessRemovesEveryProcessAttribute() {
        val m = ApkModule.loadApkFile(sample).use { it.androidManifest }
        val app = m.applicationElement
        val s = app.newElement("service")
        s.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("com.example.hello.Sync")
        s.getOrCreateAndroidAttribute("process", StubInjector.ID_PROCESS).setValueAsString(":sync")
        app.getOrCreateAndroidAttribute("process", StubInjector.ID_PROCESS).setValueAsString("com.example.hello:main")
        assertEquals(2, ManifestCompat.singleProcess(m))
        assertNull(s.searchAttributeByResourceId(StubInjector.ID_PROCESS))
        assertNull(app.searchAttributeByResourceId(StubInjector.ID_PROCESS))
        assertEquals(0, ManifestCompat.singleProcess(m))
    }

    @Test
    fun optionalDependenciesBecomeNotRequired() {
        val m = ApkModule.loadApkFile(sample).use { it.androidManifest }
        val f = m.manifestElement.newElement("uses-feature")
        f.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("android.hardware.nfc")
        val l = m.applicationElement.newElement("uses-library")
        l.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("com.sec.android.app.multiwindow")
        assertTrue(ManifestCompat.optionalDeps(m) >= 2)
        assertEquals(false, f.searchAttributeByResourceId(PermissionRemoval.ID_REQUIRED)?.valueAsBoolean)
        assertEquals(false, l.searchAttributeByResourceId(PermissionRemoval.ID_REQUIRED)?.valueAsBoolean)
    }

    @Test
    fun mapsKeyIsReplacedOnlyWhenGiven() {
        val m = ApkModule.loadApkFile(sample).use { it.androidManifest }
        val app = m.applicationElement
        val md = app.newElement("meta-data")
        md.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("com.google.android.geo.API_KEY")
        md.getOrCreateAndroidAttribute("value", ManifestPatcher.ID_VALUE).setValueAsString("AIzaOriginal")
        CloneOptionsPatcher.apply(m, ManifestTweaks(), true, PatchReport())
        assertEquals("AIzaOriginal", md.searchAttributeByResourceId(ManifestPatcher.ID_VALUE)?.valueAsString)
        val r = PatchReport()
        CloneOptionsPatcher.apply(m, ManifestTweaks(mapsApiKey = "AIzaMine_1"), true, r)
        assertEquals("AIzaMine_1", md.searchAttributeByResourceId(ManifestPatcher.ID_VALUE)?.valueAsString)
        assertEquals(1, r.options["mapsKeySet"])
    }

    @Test
    fun signInRedirectReceiversAreKnown() {
        assertTrue("net.openid.appauth.RedirectUriReceiverActivity" in ManifestPatcher.OAUTH_REDIRECT_RECEIVERS)
        assertFalse("com.example.hello.MainActivity" in ManifestPatcher.OAUTH_REDIRECT_RECEIVERS)
    }
}
