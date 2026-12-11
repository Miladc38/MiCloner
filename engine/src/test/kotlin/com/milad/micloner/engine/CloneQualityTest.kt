package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.dex.model.DexFile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO

/**
 * Regression tests for research/06 (clone quality, v1.2.1):
 *  - resources.arsc stays byte-identical except the package-name field (no ARSCLib re-encoding);
 *  - the icon entry is allocated above every split's ids and the type specs keep their entry counts;
 *  - the manifest changes only in the fields a clone must change;
 *  - same-length, order-preserving dex string rewriting keeps the dex valid.
 */
class CloneQualityTest {
    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun entry(f: File, name: String): ByteArray? = ZipFile(f).use { z -> z.getEntry(name)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
    private fun png(size: Int) = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()

    private fun cloneOf(apks: List<File>, newPkg: String, work: String, icon: Boolean = false, label: String? = null): CloneResult = runBlocking {
        val dir = File("build/$work").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val req = CloneRequest(apks, newPkg, label = label, icon = if (icon) IconPngs(ICON_DENSITIES.mapValues { png(it.value) }) else null)
        val ev = CloneEngine(key).clone(req, dir).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        ev.filterIsInstance<CloneEvent.Finished>().single().result
    }

    @Test
    fun resourceTableIsByteIdenticalExceptPackageName() {
        val orig = entry(sample, "resources.arsc")!!
        val r = cloneOf(listOf(sample), "com.example.hello.clone7", "q-arsc")
        val out = entry(r.apks.single(), "resources.arsc")!!
        assertEquals("table length must not change", orig.size, out.size)
        val nameOff = ArscPatcher.packages(orig).first().third + 12
        for (i in orig.indices) {
            if (i in nameOff until nameOff + 256) continue
            if (orig[i] != out[i]) throw AssertionError("byte $i changed outside the package name field")
        }
        assertEquals("com.example.hello.clone7", ArscPatcher.packages(out).first().second)
        assertEquals(ArscPatcher.describe(orig), ArscPatcher.describe(out))
        // Stored, like the original requirement for R+ (resources.arsc must be uncompressed and 4-byte aligned).
        ZipFile(r.apks.single()).use { z -> assertEquals(java.util.zip.ZipEntry.STORED, z.getEntry("resources.arsc").method) }
    }

    @Test
    fun arscPatcherAppendKeepsEverythingElse() {
        val orig = entry(sample, "resources.arsc")!!
        val type = if (ArscPatcher.hasType(orig, "drawable")) "drawable" else "mipmap"
        val idx = ArscPatcher.specEntryCount(orig, type) + 5
        val (out, id) = ArscPatcher.addFileEntry(orig, type, "x_icon", idx, listOf(
            ArscPatcher.FileVariant(0, "res/x/d.png"), ArscPatcher.FileVariant(480, "res/x/xx.png")))
        assertEquals(idx, id and 0xffff)
        assertEquals("res/x/d.png", ArscPatcher.stringValue(out, id))
        val before = ArscPatcher.describe(orig).associate { it.first to it }
        for (t in ArscPatcher.describe(out)) {
            val b = before[t.first]!!
            if (t.first == type) { assertEquals(idx + 1, t.second); assertEquals(b.third + 2, t.third) }
            else assertEquals(b, t)
        }
        // every pre-existing string/file resource still resolves to the same value
        var checked = 0
        for ((name, count, _) in ArscPatcher.describe(orig)) {
            val tid = ArscPatcher.typeId(orig, name)
            for (e in 0 until count) {
                val id = (0x7f shl 24) or (tid shl 16) or e
                val v = ArscPatcher.stringValue(orig, id) ?: continue
                assertEquals(v, ArscPatcher.stringValue(out, id)); checked++
            }
        }
        assertTrue(checked > 0)
    }

    /** A config split that defines drawables the base does not have (like Plus Messenger's density splits). */
    private fun splitWithExtraIds(work: File): Pair<File, Int> {
        val split = File(work, "split_config.xxhdpi.apk")
        val baseArsc = entry(sample, "resources.arsc")!!
        val type = if (ArscPatcher.hasType(baseArsc, "drawable")) "drawable" else "mipmap"
        val extraIdx = ArscPatcher.specEntryCount(baseArsc, type) + 3
        val (splitArsc, _) = ArscPatcher.addFileEntry(baseArsc, type, "split_only", extraIdx, listOf(ArscPatcher.FileVariant(480, "res/s/so.png")))
        ApkModule.loadApkFile(sample).use { m ->
            m.setLoadDefaultFramework(false)
            val man = m.androidManifest
            man.setSplit("config.xxhdpi", true)
            man.applicationElement.listElements("activity").forEach { it.removeSelf() }
            man.applicationElement.listElements("provider").forEach { it.removeSelf() }
            m.listDexFiles().forEach { m.removeInputSource(it.alias) }
            man.refreshFull()
            m.removeInputSource("resources.arsc")
            m.add(com.reandroid.archive.ByteInputSource(splitArsc, "resources.arsc").apply { method = java.util.zip.ZipEntry.STORED })
            m.writeApk(split)
        }
        return split to extraIdx
    }

    @Test
    fun iconEntryIsAllocatedAboveEverySplitId() {
        val work = File("build/q-split-src").apply { deleteRecursively(); mkdirs() }
        val (split, extraIdx) = splitWithExtraIds(work)
        val r = cloneOf(listOf(sample, split), "com.example.hello.clone8", "q-icon", icon = true, label = "Twin")
        val base = r.apks[0]
        val arsc = entry(base, "resources.arsc")!!
        val iconId = r.report.iconResId
        assertTrue("icon index ${iconId and 0xffff} must be above split-only index $extraIdx", (iconId and 0xffff) > extraIdx)
        assertEquals("res/mc_icon/ic_clone_default.png", ArscPatcher.stringValue(arsc, iconId))
        ApkModule.loadApkFile(base).use { m ->
            m.setLoadDefaultFramework(false)
            assertEquals(iconId, m.androidManifest.iconResourceId)
        }
        // the split keeps its own table (only renamed)
        val splitOut = entry(r.apks[1], "resources.arsc")!!
        assertEquals("com.example.hello.clone8", ArscPatcher.packages(splitOut).first().second)
        assertEquals(entry(split, "resources.arsc")!!.size, splitOut.size)
        r.apks.forEach { assertTrue(ApkVerifier.Builder(it).build().verify().isVerified) }
    }

    private fun canon(el: ResXmlElement, depth: Int, out: MutableList<String>) {
        val attrs = el.attributes.asSequence().map { a -> "${a.nameId.toString(16)}=${runCatching { a.valueAsString }.getOrNull() ?: a.data}" }.sorted()
        out += "  ".repeat(depth) + el.name + " " + attrs.joinToString(" ")
        for (c in el.getElements { true }.asSequence().filterIsInstance<ResXmlElement>().toList()) canon(c, depth + 1, out)
    }

    @Test
    fun manifestChangesOnlyExpectedFields() {
        val r = cloneOf(listOf(sample), "com.example.hello.clone9", "q-manifest")
        fun dump(f: File) = ApkModule.loadApkFile(f).use { m ->
            m.setLoadDefaultFramework(false)
            ArrayList<String>().also { canon(m.androidManifest.manifestElement, 0, it) }
        }
        val a = dump(sample); val b = dump(r.apks.single())
        assertEquals("element structure changed", a.map { it.substringBefore(' ') }, b.map { it.substringBefore(' ') })
        val allowed = setOf(
            "1010003" /* name of permission / uses-permission / provider authority owner */,
            "1010018" /* authorities */, "1010006", "1010007", "1010008" /* permission refs */,
            "1010012" /* taskAffinity */, "101000f" /* debuggable */,
        )
        for ((x, y) in a.zip(b)) {
            if (x == y) continue
            val ax = x.trim().split(' ').drop(1).toSet(); val by = y.trim().split(' ').drop(1).toSet()
            val changedKeys = ((ax - by) + (by - ax)).map { it.substringBefore('=') }.toSet()
            val ok = if (x.startsWith("manifest ")) (allowed + "0").containsAll(changedKeys) else allowed.containsAll(changedKeys)
            assertTrue("unexpected manifest change: $x  →  $y", ok)
            // class names are never touched (they must keep pointing at the original code)
            if (x.trim().startsWith("activity") || x.trim().startsWith("service") || x.trim().startsWith("receiver")) {
                assertEquals(ax.first { it.startsWith("1010003=") }, by.first { it.startsWith("1010003=") })
            }
        }
    }

    @Test
    fun dexStringRewriteIsSameLengthOrderPreservingAndValid() {
        assertTrue("stub dex missing: $stubDex", stubDex.isFile)
        val orig = stubDex.readBytes()
        val strings = DexStrings.strings(orig).map { it.value }
        val target = "com.milad.micloner"           // hostPackage default constant in StubConfig
        assertTrue(target in strings)
        val scan = DexStrings.scan("classes.dex", orig, listOf(target), "x.y")
        val usages = scan.usages[target]!!
        val repl = DexStrings.chooseReplacement(target, usages, "com.example.clone1") { false }!!
        assertEquals(target.length, repl.length)
        assertNotEquals(target, repl)
        val patched = orig.copyOf()
        assertEquals(1, DexStrings.patch(patched, mapOf(target to repl)))
        val after = DexStrings.strings(patched).map { it.value }
        assertEquals(strings.size, after.size)
        assertTrue(repl in after); assertTrue(target !in after)
        for (i in 1 until after.size) assertTrue("order broken at $i", after[i - 1] < after[i])
        // header checksum + signature valid
        val a = java.util.zip.Adler32().apply { update(patched, 12, patched.size - 12) }.value.toInt()
        assertEquals(a, java.nio.ByteBuffer.wrap(patched, 8, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int)
        assertArrayEquals(java.security.MessageDigest.getInstance("SHA-1").digest(patched.copyOfRange(32, patched.size)), patched.copyOfRange(12, 32))
        // a full dex parser still reads every class, and only that string's bytes changed
        val d = DexFile.read(patched)
        assertTrue(d.getDexClasses { true }.asSequence().count() > 5)
        val diff = (32 until orig.size).count { orig[it] != patched[it] }
        assertTrue("only the replaced chars may differ, got $diff", diff in 1..repl.length)
    }

    @Test
    fun replacementRespectsNeighboursSharingTheAuthority() {
        val a = "org.x.android.provider.content"
        val list = listOf("content://$a/name", "content://$a/newname", "content://$a/theme", "content://$a/uri")
        val all = (list + listOf("content://org.x.a/", "content://zzz")).sorted()
        val usages = list.map { v -> val i = all.indexOf(v); DexStrings.Usage("d", v, all.getOrNull(i - 1), all.getOrNull(i + 1), all.toSet()) }
        val c = DexStrings.chooseReplacement(a, usages, "seed") { false }
        assertNotNull(c)
        val after = all.map { if (DexStrings.refersTo(it, a)) DexStrings.substitute(it, a, c!!) else it }
        assertEquals(after.sorted(), after)
        // taken authorities are skipped
        val c2 = DexStrings.chooseReplacement(a, usages, "seed") { it == c }
        assertNotEquals(c, c2)
    }

    @Test
    fun fenceExpiresQuickly() {
        val dir = java.nio.file.Files.createTempDirectory("fence").toFile()
        com.milad.micloner.stub.Fence.write(dir, "t")
        assertTrue(com.milad.micloner.stub.Fence.isActive(dir))
        File(dir, com.milad.micloner.stub.Fence.NAME).writeText("t\n${System.currentTimeMillis() - 1}\n")
        assertTrue(!com.milad.micloner.stub.Fence.isActive(dir))
        assertTrue(com.milad.micloner.stub.Fence.TTL_MS <= 120_000)
        assertNull(null)
    }
}
