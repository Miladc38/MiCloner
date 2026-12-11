package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

class CloneEngineTest {

    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    private fun png(size: Int): ByteArray {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = java.awt.Color(0x14, 0xA3, 0x9A)
        g.fillOval(0, 0, size, size)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test
    fun authorityRewrite() {
        val p = ManifestPatcher("com.foo", "com.foo.clone1")
        assertEquals("com.foo.clone1.provider", p.rewriteAuthority("com.foo.provider"))
        assertEquals("com.foo.clone1.a;com.foo.clone1.other", p.rewriteAuthority("com.foo.a;other"))
        assertEquals("com.foo.clone1", p.rewriteAuthority("com.foo"))
    }

    @Test
    fun selfSignedKeyRoundTrip() {
        val dir = Files.createTempDirectory("keys").toFile()
        val store = SigningKeyStore(File(dir, "k.p12"), "pw".toCharArray())
        val k1 = store.loadOrCreate()
        val k2 = store.load()
        assertEquals(k1.sha256, k2.sha256)
        k1.certificate.checkValidity()
        k1.certificate.verify(k1.certificate.publicKey)
        val exported = ByteArrayOutputStream().also { store.export(it, "backup".toCharArray()) }.toByteArray()
        val store2 = SigningKeyStore(File(dir, "k2.p12"), "pw2".toCharArray())
        assertEquals(k1.sha256, store2.import(exported.inputStream(), "backup".toCharArray()).sha256)
    }

    @Test
    fun clonesSampleApk() = runBlocking {
        assertTrue("sample apk missing: $sample", sample.isFile)
        val original = ApkReader.read(sample)
        val newPkg = PackageNames.cloneName(original.packageName, 1)
        val work = File("build/test-clone").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val removed = original.usesPermissions.take(1).toSet()

        val icon = IconPngs(ICON_DENSITIES.mapValues { png(it.value) })
        val req = CloneRequest(
            sourceApks = listOf(sample),
            newPackage = newPkg,
            label = "کلون تست",
            icon = icon,
            removePermissions = removed,
            tweaks = ManifestTweaks(disableBackup = true, excludeFromRecents = true, forceOrientation = 1, resizeable = true),
        )
        val events = CloneEngine(key).clone(req, work).toList()
        val failed = events.filterIsInstance<CloneEvent.Failed>().firstOrNull()
        if (failed != null) throw AssertionError("clone failed: ${failed.error.message}", failed.error)
        val result = events.filterIsInstance<CloneEvent.Finished>().single().result
        assertTrue(events.filterIsInstance<CloneEvent.Progress>().size >= 4)
        assertEquals(removed.size, result.report.permissionsRemoved)
        assertEquals(original.packageName, result.originalPackage)
        val out = result.apks.single()

        // Re-parse output
        val info = ApkReader.read(out)
        assertEquals(newPkg, info.packageName)
        assertEquals("کلون تست", info.label)
        removed.forEach { assertFalse(info.usesPermissions.contains(it)) }

        val module = ApkModule.loadApkFile(out)
        module.setLoadDefaultFramework(false)
        val m = module.androidManifest
        // Component classes must still point at the ORIGINAL package's classes.
        val names = m.applicationElement.recursiveElements().asSequence()
            .filter { it.name == "activity" || it.name == "provider" || it.name == "receiver" || it.name == "service" }
            .mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.toList()
        assertTrue(names.isNotEmpty())
        names.forEach { assertFalse("relative class name left: $it", it.startsWith(".")) }
        assertTrue(names.any { it.startsWith(original.packageName + ".") && !it.startsWith("$newPkg.") })
        // Providers / permissions re-scoped
        m.applicationElement.recursiveElements().asSequence().filter { it.name == "provider" }.forEach {
            val auth = it.searchAttributeByResourceId(ManifestPatcher.ID_AUTHORITIES)?.valueAsString
            assertTrue("authority not rescoped: $auth", auth == null || auth.startsWith(newPkg))
        }
        m.manifestElement.listElements("permission").forEach {
            assertTrue(it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString.startsWith(newPkg))
        }
        // Icon points to our injected drawable, PNGs present
        val iconId = m.iconResourceId
        assertTrue(iconId != 0)
        assertEquals(ManifestPatcher.ICON_ENTRY_NAME, module.tableBlock.getResource(iconId).name)
        assertNotNull(module.getInputSource("res/mc_icon/ic_clone_xxxhdpi.png"))
        assertEquals(newPkg, module.tableBlock.packageArray.listItems().first().name)
        assertFalse(m.isDebuggable)
        module.close()

        // apksig verification
        val v = ApkVerifier.Builder(out).build().verify()
        if (!v.isVerified) throw AssertionError("not verified: " + v.allErrors.joinToString())
        assertTrue(v.isVerifiedUsingV2Scheme)
        assertTrue(v.isVerifiedUsingV3Scheme)
        assertEquals(key.certificate, v.signerCertificates.first())
        println("CLONE OK -> ${out.absolutePath} (${out.length()} bytes) report=${result.report}")
        println("Authorities/permissions: " + result.report)
    }

    @Test
    fun lockModeHidesLauncher() = runBlocking {
        val work = File("build/test-lock").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val req = CloneRequest(sourceApks = listOf(sample), newPackage = "com.example.hello.clone3",
            tweaks = ManifestTweaks(hideLauncher = true))
        val events = CloneEngine(key).clone(req, work).toList()
        events.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        val out = events.filterIsInstance<CloneEvent.Finished>().single().result.apks.single()
        ApkModule.loadApkFile(out).use { module ->
            module.setLoadDefaultFramework(false)
            val cats = module.androidManifest.applicationElement.recursiveElements().asSequence()
                .filter { it.name == "category" }
                .mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.toList()
            assertFalse(cats.contains("android.intent.category.LAUNCHER"))
            assertTrue(cats.contains(ManifestTweaks.LOCKED_CATEGORY))
            val act = module.androidManifest.applicationElement.recursiveElements().asSequence().first { a ->
                a.name == "activity" && a.listElements("intent-filter").any { f -> f.listElements("category").any {
                    it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == ManifestTweaks.LOCKED_CATEGORY } } }
            assertEquals(true, act.searchAttributeByResourceId(ManifestPatcher.ID_EXPORTED)?.valueAsBoolean)
        }
        assertTrue(ApkVerifier.Builder(out).build().verify().isVerified)
    }

    /** Fabricates a config split from the sample (manifest with split=, no dex) and clones base+split together. */
    @Test
    fun clonesBaseWithSplit() = runBlocking {
        val work = File("build/test-split").apply { deleteRecursively(); mkdirs() }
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
        val key = SigningKeyStore(File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val newPkg = "com.example.hello.clone2"
        // pass the split FIRST: the engine must still detect and put the base first
        val events = CloneEngine(key).clone(CloneRequest(listOf(split, sample), newPkg, label = "Twin"), work).toList()
        events.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        val apks = events.filterIsInstance<CloneEvent.Finished>().single().result.apks
        assertEquals(2, apks.size)
        val base = ApkReader.read(apks[0]); val sp = ApkReader.read(apks[1])
        assertFalse(base.isSplit); assertTrue(sp.isSplit)
        assertEquals(newPkg, base.packageName); assertEquals(newPkg, sp.packageName)
        val certs = apks.map { ApkVerifier.Builder(it).build().verify().also { r -> assertTrue(r.isVerified) }.signerCertificates.first() }
        assertEquals(certs[0], certs[1])
    }

    @Test
    fun compatScanFlagsNothingOnHelloApp() {
        val r = CompatScanner.scan(listOf(sample))
        assertEquals(CompatScanner.Level.LOW, r.level)
        assertTrue(CompatScanner.scanPackageName("ir.mellatbank.mobile", null).contains(CompatScanner.Risk.BANKING))
        assertTrue(CompatScanner.scanPackageName("com.spotify.music", "Spotify").isEmpty())
    }
}
