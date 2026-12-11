package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/**
 * v1.4.0 research/11 (Lucky Patcher's cloner): "Modify only AndroidManifest.xml" mode and sharedUserId handling
 * (remove = default since 1.0 / rename = LP's "Change sharedUserId" / keep).
 */
class CloneModesTest {
    private val sample = File(javaClass.classLoader.getResource("sample.apk")!!.toURI())
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun manifestWithSharedUser(value: String): AndroidManifestBlock {
        val m = ApkModule.loadApkFile(sample).use { it.androidManifest }
        m.manifestElement.getOrCreateAndroidAttribute("sharedUserId", ManifestPatcher.ID_SHARED_USER_ID).setValueAsString(value)
        return m
    }

    private fun sharedUser(m: AndroidManifestBlock) = m.manifestElement.searchAttributeByResourceId(ManifestPatcher.ID_SHARED_USER_ID)?.valueAsString

    @Test
    fun sharedUserIdModes() {
        val old = "com.example.hello"; val new = "com.example.hellp"
        manifestWithSharedUser("com.example.hello.shared").also { SharedUserIds.apply(it, SharedUserIds.REMOVE, old, new); assertNull(sharedUser(it)) }
        manifestWithSharedUser("com.example.hello.shared").also { SharedUserIds.apply(it, SharedUserIds.RENAME, old, new); assertEquals("com.example.hellp.shared", sharedUser(it)) }
        // value that does not contain the package: a clone-specific suffix keeps it distinct from the original's group
        manifestWithSharedUser("android.uid.vendor").also { SharedUserIds.apply(it, SharedUserIds.RENAME, old, new); assertEquals("android.uid.vendor.com.example.hellp", sharedUser(it)) }
        manifestWithSharedUser("com.example.hello.shared").also { SharedUserIds.apply(it, SharedUserIds.KEEP, old, new); assertEquals("com.example.hello.shared", sharedUser(it)) }
        // rename keeps a valid shared-user name (letters/digits/_ segments)
        assertTrue(SharedUserIds.renamed("x", "com.a.b").matches(Regex("""[A-Za-z][\w]*(\.[A-Za-z_][\w]*)+""")))
    }

    @Test
    fun manifestOnlyModeTouchesNothingButTheManifest() = runBlocking {
        val info = ApkReader.read(sample)
        val work = File("build/test-manifest-only").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(work, "k.p12"), "pw".toCharArray()).loadOrCreate()
        val req = CloneRequest(
            sourceApks = listOf(sample), newPackage = PackageNames.cloneName(info.packageName, 9), label = "LP style",
            dataStub = if (stubDex.isFile) DataStubSpec(stubDex.readBytes(), "com.milad.micloner", "ab".repeat(32)) else null,
            deepRewrite = true, patchDexAuthorities = true, manifestOnly = true,
        )
        val ev = CloneEngine(key).clone(req, work).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        val res = ev.filterIsInstance<CloneEvent.Finished>().single().result
        val out = res.apks.first()
        // dex entries byte-identical to the original (no stub dex appended, no string rewrite)
        ZipFile(sample).use { a -> ZipFile(out).use { b ->
            val dexA = a.entries().toList().filter { it.name.endsWith(".dex") }.map { it.name }.sorted()
            val dexB = b.entries().toList().filter { it.name.endsWith(".dex") }.map { it.name }.sorted()
            assertEquals(dexA, dexB)
            for (n in dexA) assertTrue("$n changed", a.getInputStream(a.getEntry(n)).readBytes().contentEquals(b.getInputStream(b.getEntry(n)).readBytes()))
            assertFalse(b.entries().toList().any { it.name == "micloner/stub.properties" })
        } }
        assertEquals(0, res.report.dexStringsPatched)
        assertEquals("manifest-only", res.report.packageMode.takeIf { it == "manifest-only" } ?: res.report.deepRewrite)
        val v = ApkVerifier.Builder(out).build().verify()
        assertTrue(v.errors.toString(), v.isVerified)
        assertEquals(PackageNames.cloneName(info.packageName, 9), ApkReader.read(out).packageName)
    }

    @Test
    fun componentEditorDisablesOnlyEligibleComponents() {
        val m = ApkModule.loadApkFile(sample).use { it.androidManifest }
        val app = m.applicationElement
        for (n in listOf("com.example.hello.TrackerService", "com.pairip.licensecheck.LicenseActivity")) {
            app.newElement("service").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(n)
        }
        val r = PatchReport()
        CloneOptionsPatcher.apply(m, ManifestTweaks(disabledComponents = setOf("com.example.hello.TrackerService", "com.pairip.licensecheck.LicenseActivity")), true, r)
        fun enabled(n: String) = app.listElements("service").first { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == n }
            .searchAttributeByResourceId(CloneOptionsPatcher.ID_ENABLED)?.valueAsBoolean
        assertEquals(false, enabled("com.example.hello.TrackerService"))
        assertNull(enabled("com.pairip.licensecheck.LicenseActivity"))
        assertEquals(1, r.options["componentsDisabled"])
    }
}
