package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.9.0 "Remove PairIP license lock": the engine strips the Play licensing / stamp (PairIP license tier) manifest
 * entries, and classifies VM-tier apps (com.pairip.application.Application) so it can leave them alone.
 */
class PairipRemovalTest {
    private val sample = File(javaClass.classLoader.getResource("sample.apk")!!.toURI())

    private fun baseManifest(): AndroidManifestBlock = ApkModule.loadApkFile(sample).use { it.androidManifest }

    private fun addComponent(m: AndroidManifestBlock, tag: String, name: String) {
        val el = m.applicationElement.newElement(tag)
        el.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(name)
    }

    private fun addMeta(m: AndroidManifestBlock, name: String) {
        val el = m.applicationElement.newElement("meta-data")
        el.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(name)
        el.getOrCreateAndroidAttribute("value", ManifestPatcher.ID_VALUE).setValueAsString("x")
    }

    private fun addUsesPerm(m: AndroidManifestBlock, name: String) {
        m.manifestElement.newElement("uses-permission").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(name)
    }

    private fun componentNames(m: AndroidManifestBlock): Set<String> =
        m.applicationElement.recursiveElements().asSequence()
            .mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.toSet()

    private fun usesPerms(m: AndroidManifestBlock): Set<String> =
        m.manifestElement.listElements("uses-permission").mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.toSet()

    @Test
    fun licenseTierSignalsDetectedWithoutVmFlag() {
        val m = baseManifest()
        addComponent(m, "activity", "com.pairip.licensecheck.LicenseActivity")
        addComponent(m, "provider", "com.pairip.licensecheck.LicenseContentProvider")
        addMeta(m, "com.android.stamp.type")
        addMeta(m, "com.android.vending.derived.apk.id")
        addUsesPerm(m, "com.android.vending.CHECK_LICENSE")

        val s = PairipRemoval.manifestSignals(m)
        assertEquals(2, s.pairipComponents)
        assertEquals(2, s.stampMeta)
        assertTrue(s.checkLicensePerm)
        assertFalse("real app class → not VM tier", s.appClassIsPairip)
        assertTrue(s.anyLicense)
    }

    @Test
    fun applicationClassSignalReadFromManifest() {
        // v1.9.1: the app class is only a *signal*, not a VM-tier verdict. VM tier is decided by the native runtime
        // (libpairipcore.so / encrypted assets) in scan(); the app class alone no longer forces a skip.
        val m = baseManifest()
        m.applicationElement.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME)
            .setValueAsString("com.pairip.application.Application")
        assertTrue(PairipRemoval.manifestSignals(m).appClassIsPairip)
    }

    @Test
    fun removeTier1StripsPlayDeliveryMetaToo() {
        val m = baseManifest()
        addComponent(m, "activity", "com.pairip.licensecheck.LicenseActivity")
        addMeta(m, "com.android.vending.splits")
        addMeta(m, "com.android.dynamic.apk.fused.modules")
        addMeta(m, "com.example.app.KEEP_ME") // must survive
        val report = PatchReport()
        val removed = PairipRemoval.removeTier1(m, report)
        assertEquals(3, removed) // 1 component + 2 delivery meta
        val comps = componentNames(m)
        assertFalse("com.android.vending.splits" in comps)
        assertFalse("com.android.dynamic.apk.fused.modules" in comps)
        assertTrue("com.example.app.KEEP_ME" in comps)
    }

    @Test
    fun removeTier1StripsLicenseEntriesOnly() {
        val m = baseManifest()
        addComponent(m, "activity", "com.pairip.licensecheck.LicenseActivity")
        addComponent(m, "provider", "com.pairip.licensecheck.LicenseContentProvider")
        addComponent(m, "receiver", "com.pairip.licensecheck.PairipReceiver")
        addComponent(m, "activity", "com.example.app.MainActivity") // must survive
        addMeta(m, "com.android.stamp.type")
        addMeta(m, "com.android.vending.derived.apk.id")
        addMeta(m, "com.example.app.KEEP_ME") // must survive
        addUsesPerm(m, "com.android.vending.CHECK_LICENSE")
        addUsesPerm(m, "android.permission.INTERNET") // must survive

        val report = PatchReport()
        val removed = PairipRemoval.removeTier1(m, report)
        assertEquals(6, removed) // 3 components + 2 meta + 1 permission

        val comps = componentNames(m)
        assertFalse(comps.any { it.startsWith("com.pairip") })
        assertFalse("com.android.stamp.type" in comps)
        assertFalse("com.android.vending.derived.apk.id" in comps)
        assertTrue("com.example.app.MainActivity" in comps)
        assertTrue("com.example.app.KEEP_ME" in comps)

        val perms = usesPerms(m)
        assertFalse("com.android.vending.CHECK_LICENSE" in perms)
        assertTrue("android.permission.INTERNET" in perms)
        assertEquals(6, report.options["pairipRemoved"])
    }

    @Test
    fun scanOnPlainAppFindsNothing() {
        val s = PairipRemoval.scan(listOf(sample))
        assertFalse(s.present)
        assertFalse(s.vmTier)
    }
}
