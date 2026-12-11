package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.4.0 permission remover: grouping/risk catalogue + manifest removal with uses-feature relaxed to required=false. */
class PermissionRemovalTest {
    private val sample = File(javaClass.classLoader.getResource("sample.apk")!!.toURI())

    private fun manifestWith(perms: List<String>, features: List<Pair<String, Boolean>>): AndroidManifestBlock {
        val m = ApkModule.loadApkFile(sample).use { it.androidManifest }
        val root = m.manifestElement
        for (p in perms) root.newElement("uses-permission").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(p)
        root.newElement("uses-permission-sdk-23").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("android.permission.READ_CONTACTS")
        for ((f, req) in features) {
            val e = root.newElement("uses-feature")
            e.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(f)
            e.getOrCreateAndroidAttribute("required", PermissionRemoval.ID_REQUIRED).setValueAsBoolean(req)
        }
        return m
    }

    private fun usesPerms(m: AndroidManifestBlock) = (m.manifestElement.listElements("uses-permission") + m.manifestElement.listElements("uses-permission-sdk-23"))
        .mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.toSet()

    private fun required(m: AndroidManifestBlock, f: String): Boolean? = m.manifestElement.listElements("uses-feature")
        .firstOrNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == f }
        ?.searchAttributeByResourceId(PermissionRemoval.ID_REQUIRED)?.valueAsBoolean

    @Test
    fun removesPermissionsAndRelaxesOnlyTheirFeatures() {
        val m = manifestWith(
            listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO", "android.permission.ACCESS_FINE_LOCATION", "android.permission.INTERNET"),
            listOf("android.hardware.camera" to true, "android.hardware.camera.autofocus" to true, "android.hardware.microphone" to true,
                "android.hardware.location.gps" to true),
        )
        val report = PatchReport()
        PermissionRemoval.apply(m, setOf("android.permission.CAMERA", "android.permission.ACCESS_FINE_LOCATION", "android.permission.READ_CONTACTS"), report)
        val left = usesPerms(m)
        assertFalse("android.permission.CAMERA" in left)
        assertFalse("android.permission.READ_CONTACTS" in left) // uses-permission-sdk-23 too
        assertTrue("android.permission.RECORD_AUDIO" in left)
        assertTrue("android.permission.INTERNET" in left)
        assertEquals(3, report.permissionsRemoved)
        assertEquals(false, required(m, "android.hardware.camera"))
        assertEquals(false, required(m, "android.hardware.camera.autofocus"))
        assertEquals(false, required(m, "android.hardware.location.gps"))
        assertEquals(true, required(m, "android.hardware.microphone")) // RECORD_AUDIO kept → untouched
        assertEquals(3, report.featuresRelaxed)
    }

    @Test
    fun featureStillNeededByAKeptPermissionStaysRequired() {
        // COARSE and FINE both imply android.hardware.location; removing only FINE must keep the feature as declared.
        val m = manifestWith(listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"),
            listOf("android.hardware.location" to true))
        PermissionRemoval.apply(m, setOf("android.permission.ACCESS_FINE_LOCATION"), PatchReport())
        assertEquals(true, required(m, "android.hardware.location"))
    }

    @Test
    fun catalogueGroupsAndRisks() {
        assertEquals(PermissionCatalog.Group.CAMERA, PermissionCatalog.group("android.permission.CAMERA"))
        assertEquals(PermissionCatalog.Group.LOCATION, PermissionCatalog.group("android.permission.ACCESS_BACKGROUND_LOCATION"))
        assertEquals(PermissionCatalog.Group.MEDIA, PermissionCatalog.group("android.permission.READ_MEDIA_IMAGES"))
        assertEquals(PermissionCatalog.Group.NEARBY, PermissionCatalog.group("android.permission.BLUETOOTH_CONNECT"))
        assertEquals(PermissionCatalog.Group.NETWORK, PermissionCatalog.group("android.permission.INTERNET"))
        assertEquals(PermissionCatalog.Group.OVERLAY, PermissionCatalog.group("android.permission.SYSTEM_ALERT_WINDOW"))
        assertEquals(PermissionCatalog.Group.NOTIFICATIONS, PermissionCatalog.group("android.permission.POST_NOTIFICATIONS"))
        assertEquals(PermissionCatalog.Group.OTHER, PermissionCatalog.group("com.example.app.permission.C2D_MESSAGE"))
        assertEquals(PermissionCatalog.Risk.OFFLINE, PermissionCatalog.risk("android.permission.INTERNET"))
        assertEquals(PermissionCatalog.Risk.DENIED, PermissionCatalog.risk("android.permission.CAMERA"))
        assertEquals(PermissionCatalog.Risk.MAY_CRASH, PermissionCatalog.risk("android.permission.FOREGROUND_SERVICE"))
        assertEquals(PermissionCatalog.Risk.MAY_CRASH, PermissionCatalog.risk("android.permission.ACCESS_NETWORK_STATE"))
        assertEquals(PermissionCatalog.Risk.MAY_CRASH, PermissionCatalog.risk("android.permission.WAKE_LOCK"))
        assertEquals(PermissionCatalog.Risk.LOW, PermissionCatalog.risk("android.permission.RECEIVE_BOOT_COMPLETED"))
        assertTrue(PermissionCatalog.isRuntime("android.permission.READ_CONTACTS"))
        assertFalse(PermissionCatalog.isRuntime("android.permission.INTERNET"))
    }
}
