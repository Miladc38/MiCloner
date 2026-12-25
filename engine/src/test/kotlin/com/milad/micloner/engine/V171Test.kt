package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.flow.toList
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** v1.7.1: regressions from Milad's phone (Xiaomi redwood, Android 14) and the real-app pipeline run (research/17). */
class V171Test {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    private fun manifestBytes(apk: File = sample): ByteArray = ZipFile(apk).use { z -> z.getInputStream(z.getEntry("AndroidManifest.xml")).readBytes() }

    private fun rezip(src: File, out: File, replace: Map<String, ByteArray>, add: Map<String, ByteArray> = emptyMap()) {
        ZipFile(src).use { z ->
            ZipOutputStream(out.outputStream()).use { o ->
                for (e in z.entries()) {
                    val b = replace[e.name] ?: z.getInputStream(e).readBytes()
                    o.putNextEntry(ZipEntry(e.name)); o.write(b); o.closeEntry()
                }
                for ((n, b) in add) { o.putNextEntry(ZipEntry(n)); o.write(b); o.closeEntry() }
            }
        }
    }

    // ------------------------------------------------------------------ #10 compat scan crash

    /**
     * The phone's "CoderMalfunctionError: newPosition > limit" came from two threads decoding string pools at the same
     * time (compat scan + version card): ARSCLib's StringItem shares static CharsetDecoders. The bundled jar is patched
     * (engine/libs/patch) so every decode holds the decoder's lock.
     */
    @Test
    fun concurrentStringPoolDecodingIsThreadSafe() {
        assertTrue(runCatching { Class.forName("com.reandroid.arsc.item.SyncDecode") }.isSuccess)
        val m = manifestBytes()
        val fails = AtomicInteger()
        val first = AtomicReference<Throwable>()
        val ex = Executors.newFixedThreadPool(4)
        repeat(4) {
            ex.submit {
                repeat(120) {
                    try {
                        val d = ResXmlDocument()
                        d.readBytes(ByteArrayInputStream(m))
                        for (e in d.documentElement.recursiveElements()) { e.name; e.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }
                    } catch (t: Throwable) { fails.incrementAndGet(); first.compareAndSet(null, t) }
                }
            }
        }
        ex.shutdown()
        assertTrue(ex.awaitTermination(3, TimeUnit.MINUTES))
        assertEquals("first failure: ${first.get()}", 0, fails.get())
    }

    /** Index of the first string pool chunk in a binary XML file and whether it is UTF-8. */
    private fun pool(b: ByteArray): Pair<Int, Boolean> {
        var o = 8
        while (o + 8 <= b.size) {
            val type = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
            val size = (b[o + 4].toInt() and 0xff) or ((b[o + 5].toInt() and 0xff) shl 8) or ((b[o + 6].toInt() and 0xff) shl 16) or ((b[o + 7].toInt() and 0xff) shl 24)
            if (type == 0x0001) {
                val flags = (b[o + 16].toInt() and 0xff) or ((b[o + 17].toInt() and 0xff) shl 8)
                return o to (flags and 0x100 != 0)
            }
            o += size
        }
        error("no string pool")
    }

    /** A manifest whose string pool lies about string lengths (as some protected / hand-made APKs do). */
    private fun malformedManifest(): ByteArray {
        val b = manifestBytes().copyOf()
        val (p, utf8) = pool(b)
        val count = (b[p + 8].toInt() and 0xff) or ((b[p + 9].toInt() and 0xff) shl 8)
        val stringsStart = (b[p + 20].toInt() and 0xff) or ((b[p + 21].toInt() and 0xff) shl 8) or ((b[p + 22].toInt() and 0xff) shl 16)
        val headerSize = (b[p + 2].toInt() and 0xff) or ((b[p + 3].toInt() and 0xff) shl 8)
        val offTable = p + headerSize
        // corrupt the length prefix of a few strings in the middle of the pool
        for (i in listOf(1, count / 2, count - 1)) {
            val so = (b[offTable + 4 * i].toInt() and 0xff) or ((b[offTable + 4 * i + 1].toInt() and 0xff) shl 8) or ((b[offTable + 4 * i + 2].toInt() and 0xff) shl 16)
            val at = p + stringsStart + so
            if (utf8) { b[at] = 0x7f; b[at + 1] = 0x7f } else { b[at] = 0xff.toByte(); b[at + 1] = 0x7f }
        }
        return b
    }

    @Test
    fun malformedStringPoolNeverThrowsAnError() {
        val bad = malformedManifest()
        val t = runCatching { val d = ResXmlDocument(); d.readBytes(ByteArrayInputStream(bad)); d.documentElement?.recursiveElements()?.forEach { it.name } }.exceptionOrNull()
        assertFalse("an Error escaped: $t", t is Error)
    }

    @Test
    fun compatScanSurvivesAMalformedSplit() {
        val dir = kotlin.io.path.createTempDirectory("v171").toFile()
        try {
            val split = File(dir, "split_bad.apk")
            rezip(sample, split, mapOf("AndroidManifest.xml" to malformedManifest()))
            val r = CompatScanner.scan(listOf(sample, split))
            assertTrue(r.minSdk >= 1)
        } finally { dir.deleteRecursively() }
    }

    // ------------------------------------------------------------------ #12 real-app crashes

    /**
     * ChatGPT 1.2026.335: "com.openai.chatgpt.FilePreviewActivity" and "…ImageEditActivity" are activity-aliases (not
     * classes). 1.7.0's deep rewrite renamed them in dex while the manifest kept them, so the app's own calls to those
     * components named a component that does not exist. Every manifest component name is now protected.
     */
    @Test
    fun activityAliasNamesStayInCode() {
        val names = DerivedStrings("com.openai.chatgpt", "com.openai.chatgpu",
            classNames = setOf("com.openai.chatgpt.MainActivity", "com.openai.chatgpt.FilePreviewActivity", "com.openai.chatgpt.ImageEditActivity"))
        assertNull(names.rewrite("com.openai.chatgpt.FilePreviewActivity"))
        assertNull(names.rewrite("com.openai.chatgpt.ImageEditActivity"))
        assertEquals(DerivedStrings.Category.CLASS_NAME, names.classify("com.openai.chatgpt.FilePreviewActivity"))
        // other derived names still follow the package
        assertEquals("com.openai.chatgpu.readaloud.BUFFERING_ACTION", names.rewrite("com.openai.chatgpt.readaloud.BUFFERING_ACTION"))
    }

    @Test
    fun analysisProtectsManifestComponentNames() {
        val dir = kotlin.io.path.createTempDirectory("v171a").toFile()
        try {
            val withAlias = File(dir, "alias.apk")
            val pkg: String
            ApkModule.loadApkFile(sample).use { m ->
                val man = m.androidManifest
                pkg = man.packageName
                val app = man.applicationElement
                val alias = app.newElement("activity-alias")
                alias.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(".OnlyAnAlias")
                alias.getOrCreateAndroidAttribute("targetActivity", ManifestPatcher.ID_TARGET_ACTIVITY).setValueAsString("$pkg.MainActivity")
                man.refresh()
                m.writeApk(withAlias)
            }
            val r = CloneEngine.analyse(listOf(withAlias), null, PackageNames.cloneName(pkg, 1), deep = true, dexAuth = true) { }
            assertTrue(r.classNames.toString(), "$pkg.OnlyAnAlias" in r.classNames)
            assertTrue("$pkg.MainActivity" in r.classNames)
            val ds = DerivedStrings(pkg, PackageNames.cloneName(pkg, 1), r.classNames)
            assertNull(ds.rewrite("$pkg.OnlyAnAlias"))
        } finally { dir.deleteRecursively() }
    }

    /** Grok (pairip application), Wepod (packer: "x.ewt" component factory + hash-named native libraries). */
    @Test
    fun protectedAppsAreRecognised() {
        assertTrue(CompatScanner.looksPacked("x.ewt"))
        assertFalse(CompatScanner.looksPacked("androidx.core.app.CoreComponentFactory"))
        assertFalse(CompatScanner.looksPacked("papa.PerfAppComponentFactory"))
        assertFalse(CompatScanner.looksPacked("ai.x.grok.GrokAppComponentFactory"))
        val dir = kotlin.io.path.createTempDirectory("v171p").toFile()
        try {
            val packed = File(dir, "packed.apk")
            val so = ByteArray(64)
            rezip(sample, packed, emptyMap(), mapOf(
                "lib/arm64-v8a/liba72050.so" to so, "lib/arm64-v8a/libb27cdb.so" to so,
                "lib/arm64-v8a/libcfb7a7.so" to so, "lib/arm64-v8a/libdf46ab.so" to so,
            ))
            val r = CompatScanner.scan(listOf(packed))
            assertTrue(r.risks.toString(), CompatScanner.Risk.ANTI_TAMPER in r.risks)
            assertTrue(r.evidence[CompatScanner.Risk.ANTI_TAMPER]!!.contains("packed native code"))
            // the plain sample stays clean
            assertFalse(CompatScanner.Risk.ANTI_TAMPER in CompatScanner.scan(listOf(sample)).risks)

            val pairip = File(dir, "pairip.apk")
            ApkModule.loadApkFile(sample).use { m ->
                val man = m.androidManifest
                man.applicationElement.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("com.pairip.application.Application")
                man.refresh()
                m.writeApk(pairip)
            }
            val p = CompatScanner.scan(listOf(pairip))
            assertTrue(p.evidence.toString(), p.evidence[CompatScanner.Risk.ANTI_TAMPER]?.contains("pairip") == true)
        } finally { dir.deleteRecursively() }
    }
}

/**
 * v1.7.1 #11: a clone keeps working with Mi Cloner uninstalled. Every runtime path of the in-clone helper (clonestub)
 * and the loader runtime (cloneloader) is local to the clone; the only places that name Mi Cloner are the helper's
 * caller check (Guard: who may read the clone's data) and its own class names. Audit: docs/CLONE-INDEPENDENCE.md.
 */
class CloneIndependenceTest {
    private fun sources(dir: String): List<File> =
        listOf(File("../$dir/src/main/java"), File("$dir/src/main/java")).firstOrNull { it.isDirectory }
            ?.walkTopDown()?.filter { it.isFile && it.name.endsWith(".java") }?.toList() ?: emptyList()

    /** Allowed mentions of the host package: own class names, the lock category inside the clone, the Guard default. */
    private val allowed = listOf(
        "\"com.milad.micloner.category.LOCKED\"",
        "\"com.milad.micloner.loader.Redirect\"",
        "\"com.milad.micloner.rt.CloneRt\"",
        "\"com.milad.micloner.stub.\"",
        "p.getProperty(\"hostPackage\", \"com.milad.micloner\")",
    )

    @Test
    fun noRuntimePathNeedsMiCloner() {
        val files = sources("clonestub") + sources("cloneloader")
        assertTrue("sources not found", files.size >= 10)
        val bad = ArrayList<String>()
        for (f in files) f.readLines().forEachIndexed { i, line ->
            val code = line.substringBefore("//").trim()
            if (code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
            if (!code.contains("\"com.milad.micloner")) return@forEachIndexed
            if (allowed.none { code.contains(it) }) bad += "${f.name}:${i + 1}: $code"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        // the host package is only used by the data helper's caller check
        val hostUsers = files.filter { it.readText().contains("cfg.hostPackage") || it.readText().contains(".hostPackage") }.map { it.name }.toSet()
        assertEquals(setOf("Guard.java"), hostUsers - setOf("StubConfig.java"))
        // nothing in the clone starts, binds or queries Mi Cloner
        for (f in files) {
            val t = f.readText()
            for (pattern in listOf("content://com.milad.micloner", "setPackage(cfg.", "new ComponentName(cfg.", "bindService(new Intent().setPackage(cfg.")) {
                assertFalse("${f.name} uses $pattern", t.contains(pattern))
            }
        }
    }

    @Test
    fun injectedManifestAsksNothingOfMiCloner() {
        val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
        val dir = kotlin.io.path.createTempDirectory("v171i").toFile()
        try {
            val stub = System.getProperty("stubDex")?.let(::File)?.takeIf { it.isFile }?.readBytes()
            org.junit.Assume.assumeTrue(stub != null)
            val info = ApkReader.read(sample)
            val req = CloneRequest(listOf(sample), PackageNames.cloneName(info.packageName, 7), signingKeyFor = { n -> FixedKeys.forPackage(n) },
                dataStub = DataStubSpec(stub!!, "com.milad.micloner", "12d350eaabfcfce05781e2bda09ee5d9950d2cdf785f2388db6c321fb47baa8b"))
            val ev = kotlinx.coroutines.runBlocking { CloneEngine(FixedKeys.shared()).clone(req, File(dir, "w")).toList() }
            val done = ev.filterIsInstance<CloneEvent.Finished>().single()
            ApkModule.loadApkFile(done.result.apks.first()).use { m ->
                val root = m.androidManifest.manifestElement
                val perms = root.listElements("uses-permission").mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }
                assertFalse(perms.toString(), perms.any { it.startsWith("com.milad.micloner") })
                assertTrue(root.listElements("queries").none { q -> q.listElements("package").any { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == "com.milad.micloner" } })
                // the helper provider is the only component guarded by Mi Cloner's permission, in its own process
                val guarded = m.androidManifest.applicationElement.recursiveElements().asSequence()
                    .filter { el -> el.searchAttributeByResourceId(ManifestPatcher.ID_PERMISSION)?.valueAsString == StubInjector.PERMISSION }.toList()
                assertEquals(listOf("provider"), guarded.map { it.name })
                // v1.7.1: a private gate is declared with the helper, so the lock can be turned on after install
                val gate = m.androidManifest.applicationElement.listElements("activity").single { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == StubInjector.GATE }
                assertFalse(gate.searchAttributeByResourceId(ManifestPatcher.ID_EXPORTED).valueAsBoolean)
                assertTrue(gate.listElements("intent-filter").isEmpty())
            }
        } finally { dir.deleteRecursively() }
    }
}
