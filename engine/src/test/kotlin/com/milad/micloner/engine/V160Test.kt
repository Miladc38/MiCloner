package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.milad.micloner.stub.CalcEngine
import com.milad.micloner.stub.PatternCodec
import com.milad.micloner.stub.PinCheck
import com.milad.micloner.stub.StubConfig
import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Properties
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** v1.6.0: clone-core fixes + separated calculator code, variable PIN and pattern lock. */
class V160Test {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun hash(secret: String, salt: Int = 7): String {
        val s = ByteArray(16) { (it + salt).toByte() }
        val h = PinCheck.pbkdf2(secret.toCharArray(), s, 20_000)
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        return "${hex(s)}:20000:${hex(h)}"
    }

    private fun config(vararg kv: Pair<String, String>): StubConfig {
        val c = StubConfig::class.java.getDeclaredConstructor(Properties::class.java)
        c.isAccessible = true
        return c.newInstance(Properties().apply { kv.forEach { setProperty(it.first, it.second) } })
    }

    // ---------------------------------------------------------------------------------------------- lock / gate

    @Test
    fun patternGapRuleFromAosp() {
        fun draw(vararg cells: Int): String { val p = ArrayList<Int>(); cells.forEach { PatternCodec.add(p, it) }; return PatternCodec.encode(p) }
        assertEquals("012", draw(0, 2))          // straight over the middle of a row
        assertEquals("048", draw(0, 8))          // diagonal over the centre
        assertEquals("246", draw(2, 6))
        assertEquals("147", draw(1, 7))          // column
        assertEquals("05", draw(0, 5))           // knight move: nothing in between
        assertEquals("1402", draw(1, 4, 0, 2))   // middle already used: not added twice
        assertEquals("036", draw(0, 6, 3))       // a used cell is never added again
        assertTrue(PatternCodec.isValid("0124")); assertFalse(PatternCodec.isValid("012")); assertFalse(PatternCodec.isValid("0012"))
        assertFalse(PatternCodec.isValid("0129"))
    }

    @Test
    fun patternHashIsSaltedAndSeparate() {
        val stored = hash(PatternCodec.secret("03678"))
        assertTrue(PatternCodec.verify(listOf(0, 3, 6, 7, 8), stored))
        assertFalse(PatternCodec.verify(listOf(0, 3, 6, 7), stored))
        assertFalse(PatternCodec.verify(listOf(8, 7, 6, 3, 0), stored))       // order matters
        assertFalse(PinCheck.verify("03678", stored))                           // the same digits as a PIN do not open it
        assertFalse(stored.contains("03678"))
        val other = hash(PatternCodec.secret("03678"), salt = 99)
        assertTrue(other != stored)                                             // salted
    }

    @Test
    fun variablePinLengths() {
        val p16 = "1234567890123456"
        assertTrue(PinCheck.verify(p16, hash(p16)))
        assertTrue(CalcEngine.isCode("6292")); assertTrue(CalcEngine.isCode(p16))
        assertFalse(CalcEngine.isCode("629")); assertFalse(CalcEngine.isCode(p16 + "7"))
    }

    @Test
    fun calculatorCodeIsItsOwnSecret() {
        val pin = hash("1111"); val code = hash("62927", 3)
        val c = config("lock.type" to "pin", "lock.pin" to pin, "gate.calc" to "1", "gate.code" to code, "lock.bio" to "1")
        assertEquals("pin", c.lockType); assertTrue(c.lockBio); assertTrue(c.calcGate); assertTrue(c.hasLock())
        assertEquals(code, c.gateCode); assertEquals(pin, c.lockPin)
        assertTrue(PinCheck.verify("62927", c.gateCode)); assertFalse(PinCheck.verify("62927", c.lockPin))
        // pattern lock, no fingerprint, no disguise
        val p = config("lock.type" to "pattern", "lock.pattern" to hash(PatternCodec.secret("0124")))
        assertEquals("pattern", p.lockType); assertFalse(p.calcGate); assertFalse(p.lockBio); assertTrue(p.lockEnabled())
        // disguise only (no lock): the calculator alone guards the app
        val g = config("lock.type" to "", "gate.calc" to "1", "gate.code" to code)
        assertFalse(g.hasLock()); assertTrue(g.calcGate); assertTrue(g.lockEnabled())
        // a lock type without its secret is off; fingerprint needs a PIN or pattern behind it
        val none = config("lock.type" to "pattern", "lock.bio" to "1")
        assertFalse(none.hasLock()); assertFalse(none.lockBio); assertFalse(none.lockEnabled())
    }

    @Test
    fun legacy150PropsStillWork() {
        val pin = hash("2580")
        val calc = config("lock.pin" to pin, "lock.mode" to "pin", "gate.calc" to "1")
        assertTrue(calc.calcGate); assertEquals(pin, calc.gateCode); assertFalse(calc.hasLock())  // 1.5.0: one code, calculator only
        val bio = config("lock.pin" to pin, "lock.mode" to "bio")
        assertEquals("pin", bio.lockType); assertTrue(bio.lockBio); assertFalse(bio.calcGate)
        assertTrue(StubInjector.calcGateOn(mapOf("lock.pin" to pin, "gate.calc" to "1")))
        assertTrue(StubInjector.lockOn(mapOf("lock.pin" to pin, "lock.mode" to "pin")))
        assertFalse(StubInjector.calcGateOn(mapOf("lock.type" to "pin", "lock.pin" to pin, "gate.calc" to "1")))  // 1.6.0 needs gate.code
    }

    private fun cloneWith(dir: String, src: File, pkg: String, props: Map<String, String> = emptyMap(), hide: Boolean = false): CloneResult = runBlocking {
        val d = File("build/$dir").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(d, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val spec = DataStubSpec(stubDex.readBytes(), "com.milad.micloner", "ab".repeat(32))
        val ev = CloneEngine(key).clone(CloneRequest(listOf(src), pkg, dataStub = spec, stubProvider = false,
            stubProps = props, tweaks = ManifestTweaks(hideLauncher = hide)), d).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        ev.filterIsInstance<CloneEvent.Finished>().single().result
    }

    @Test
    fun separatedGateInjection() {
        val r = cloneWith("v160-gate", sample, "com.example.hello.clone6", mapOf(
            "lock.type" to "pattern", "lock.pattern" to "00:20000:00", "lock.bio" to "1", "gate.calc" to "1", "gate.code" to "11:20000:11"), hide = true)
        val apk = r.apks.single()
        ApkModule.loadApkFile(apk).use { m ->
            m.setLoadDefaultFramework(false)
            val gate = m.androidManifest.applicationElement.listElements("activity").single { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString == StubInjector.GATE }
            assertTrue(gate.searchAttributeByResourceId(ManifestPatcher.ID_EXPORTED).valueAsBoolean)
            assertTrue(StubInjector.USE_BIOMETRIC in m.androidManifest.usesPermissions)
        }
        val props = Properties().apply { ZipFile(apk).use { z -> load(z.getInputStream(z.getEntry(StubInjector.CONFIG_PATH))) } }
        assertEquals("11:20000:11", props.getProperty("gate.code")); assertEquals("00:20000:00", props.getProperty("lock.pattern"))
        // a calculator with no lock behind it: exported gate, no biometric permission
        val r2 = cloneWith("v160-calc", sample, "com.example.hello.clone7", mapOf("lock.type" to "", "gate.calc" to "1", "gate.code" to "11:20000:11"), hide = true)
        ApkModule.loadApkFile(r2.apks.single()).use { m ->
            m.setLoadDefaultFramework(false)
            assertTrue(m.androidManifest.applicationElement.listElements("activity").any { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString == StubInjector.GATE })
            assertFalse(StubInjector.USE_BIOMETRIC in m.androidManifest.usesPermissions)
        }
    }

    // ---------------------------------------------------------------------------------------------- clone core

    @Test
    fun signedOutputIsVerifiedAndStubDexIsRecognised() {
        val r = cloneWith("v160-verify", sample, "com.example.hello.clone8")
        assertEquals(1, r.report.signaturesVerified)
        assertTrue(ApkVerifier.Builder(r.apks.single()).build().verify().isVerified)
        assertTrue(StubInjector.isStubDex(stubDex.readBytes()))
        ZipFile(sample).use { z -> assertFalse(StubInjector.isStubDex(z.getInputStream(z.getEntry("classes2.dex")).readBytes())) }
    }

    @Test
    fun cloneOfACloneReplacesTheOldHelper() {
        val first = cloneWith("v160-c1", sample, "com.example.hello.clone9").apks.single()
        val second = cloneWith("v160-c2", first, "com.example.hello.clone9.clone1")
        assertEquals(1, second.report.staleStubsRemoved)
        ZipFile(second.apks.single()).use { z ->
            val dexes = z.entries().asSequence().map { it.name }.filter { Regex("classes\\d*\\.dex").matches(it) }.toList()
            val helpers = dexes.filter { StubInjector.isStubDex(z.getInputStream(z.getEntry(it)).readBytes()) }
            assertEquals(1, helpers.size)
            // contiguous classes.dex … classesN.dex (ART stops at the first gap)
            val idx = dexes.map { it.removePrefix("classes").removeSuffix(".dex").ifEmpty { "1" }.toInt() }.sorted()
            assertEquals((1..idx.size).toList(), idx)
        }
    }

    @Test
    fun stubDexStoredLikeTheAppsDex() {
        // the same app with uncompressed dex (as Play delivers on Android 10+)
        val stored = File("build/v160-stored-src.apk")
        ZipFile(sample).use { z ->
            ZipOutputStream(stored.outputStream()).use { out ->
                for (e in z.entries()) {
                    val b = z.getInputStream(e).readBytes()
                    val ne = ZipEntry(e.name)
                    if (e.name.endsWith(".dex") || e.method == ZipEntry.STORED) {
                        ne.method = ZipEntry.STORED; ne.size = b.size.toLong(); ne.compressedSize = b.size.toLong()
                        ne.crc = CRC32().apply { update(b) }.value
                    }
                    out.putNextEntry(ne); out.write(b); out.closeEntry()
                }
            }
        }
        val r = cloneWith("v160-storeddex", stored, "com.example.hello.clone10")
        ZipFile(r.apks.single()).use { z ->
            val name = r.report.dataStubDex!!
            assertEquals(ZipEntry.STORED, z.getEntry(name).method)
            assertEquals(ZipEntry.STORED, z.getEntry("classes.dex").method)
        }
        val r2 = cloneWith("v160-defl", sample, "com.example.hello.clone11")
        ZipFile(r2.apks.single()).use { z -> assertEquals(ZipEntry.DEFLATED, z.getEntry(r2.report.dataStubDex!!).method) }
    }

    @Test
    fun compressedTableIsStoredInTheClone() {
        // an older app whose resources.arsc is compressed: the clone must store it (Android 11+ rule for target 30+)
        val src = File("build/v160-deflated-arsc.apk")
        ZipFile(sample).use { z ->
            ZipOutputStream(src.outputStream()).use { out ->
                for (e in z.entries()) {
                    val b = z.getInputStream(e).readBytes()
                    val ne = ZipEntry(e.name)
                    if (e.name != "resources.arsc" && e.method == ZipEntry.STORED) {
                        ne.method = ZipEntry.STORED; ne.size = b.size.toLong(); ne.compressedSize = b.size.toLong()
                        ne.crc = CRC32().apply { update(b) }.value
                    }
                    out.putNextEntry(ne); out.write(b); out.closeEntry()
                }
            }
        }
        ZipFile(src).use { z -> assertEquals(ZipEntry.DEFLATED, z.getEntry("resources.arsc").method) }
        val r = cloneWith("v160-arsc", src, "com.example.hello.clone12")
        ZipFile(r.apks.single()).use { z ->
            assertEquals(ZipEntry.STORED, z.getEntry("resources.arsc").method)
            assertEquals(ZipEntry.STORED, z.getEntry("lib/arm64-v8a/libandroidx.graphics.path.so").method)   // untouched entries keep theirs
            assertEquals(ZipEntry.DEFLATED, z.getEntry("AndroidManifest.xml").method)
        }
    }

    @Test
    fun globalStringsRewrittenInPlace() {
        val arsc = ZipFile(sample).use { z -> z.getInputStream(z.getEntry("resources.arsc")).readBytes() }
        val seen = ArrayList<String>()
        ArscPatcher.rewriteGlobalStrings(arsc.copyOf()) { seen += it; null }
        val victim = seen.first { it.length >= 6 && it.all { ch -> ch.code < 0x80 } && seen.count { s -> s == it } == 1 }
        val repl = victim.reversed().let { if (it == victim) victim.dropLast(1) + "#" else it }
        val b = arsc.copyOf()
        val changed = ArscPatcher.rewriteGlobalStrings(b) { if (it == victim) repl else null }
        assertEquals(listOf(victim to repl), changed)
        assertEquals(arsc.size, b.size)
        val diff = arsc.indices.count { arsc[it] != b[it] }
        assertTrue("diff $diff", diff in 1..victim.length)
        val after = ArrayList<String>(); ArscPatcher.rewriteGlobalStrings(b.copyOf()) { after += it; null }
        assertTrue(repl in after)
        // a replacement of another length is never written
        val c = arsc.copyOf()
        assertTrue(ArscPatcher.rewriteGlobalStrings(c) { if (it == victim) "$victim!" else null }.isEmpty())
        assertTrue(arsc.contentEquals(c))
    }

    @Test
    fun libraryChunkFollowsTheRename() {
        fun le(n: Int, v: Int, out: java.io.ByteArrayOutputStream) { for (i in 0 until n) out.write((v shr (8 * i)) and 0xff) }
        fun name(s: String, out: java.io.ByteArrayOutputStream) { for (i in 0 until 128) le(2, if (i < s.length) s[i].code else 0, out) }
        val lib = java.io.ByteArrayOutputStream().apply { le(2, 0x0203, this); le(2, 12, this); le(4, 12 + 260, this); le(4, 1, this); le(4, 0x7f, this); name("com.a.app", this) }.toByteArray()
        val pkgSize = 288 + lib.size
        val pool = java.io.ByteArrayOutputStream().apply { le(2, 1, this); le(2, 28, this); le(4, 28, this); repeat(5) { le(4, 0, this) } }.toByteArray()
        val out = java.io.ByteArrayOutputStream()
        le(2, 2, out); le(2, 12, out); le(4, 12 + pool.size + pkgSize, out); le(4, 1, out)
        out.write(pool)
        le(2, 0x0200, out); le(2, 288, out); le(4, pkgSize, out); le(4, 0x80, out); name("com.a.app", out); repeat(5) { le(4, 0, out) }
        out.write(lib)
        val b = out.toByteArray()
        assertEquals(listOf(0x7f to "com.a.app"), ArscPatcher.libraryEntries(b))
        assertEquals(1, ArscPatcher.renamePackage(b, "com.a.app", "com.a.apq"))
        assertEquals(listOf(0x7f to "com.a.apq"), ArscPatcher.libraryEntries(b))
        assertEquals("com.a.apq", ArscPatcher.packages(b).single().second)
    }

    @Test
    fun bundletoolLayoutAndFeatureAbiSplits() {
        val bt = listOf("toc.pb", "splits/base-master.apk", "splits/base-arm64_v8a.apk", "splits/base-xxhdpi.apk",
            "standalones/standalone-arm64_v8a_xxhdpi.apk", "standalones/standalone-x86_xxhdpi.apk")
        assertEquals(listOf("splits/base-master.apk", "splits/base-arm64_v8a.apk", "splits/base-xxhdpi.apk"), BundleReader.pickEntries(bt))
        assertEquals(listOf("standalones/standalone-x86_xxhdpi.apk"),
            BundleReader.pickEntries(listOf("toc.pb", "standalones/standalone-arm64_v8a_xxhdpi.apk", "standalones/standalone-x86_xxhdpi.apk"), listOf("x86")))
        assertEquals(listOf("universal.apk"), BundleReader.pickEntries(listOf("toc.pb", "universal.apk")))
        val xapk = listOf("manifest.json", "icon.png", "com.app.apk", "config.arm64_v8a.apk", "config.xxhdpi.apk", "Android/obb/com.app/main.1.com.app.obb")
        assertEquals(listOf("com.app.apk", "config.arm64_v8a.apk", "config.xxhdpi.apk"), BundleReader.pickEntries(xapk))
        assertEquals("x86", BundleReader.ABI_SPLIT.matchEntire("camera.config.x86")?.groupValues?.get(1))
        assertEquals("arm64_v8a", BundleReader.ABI_SPLIT.matchEntire("config.arm64_v8a")?.groupValues?.get(1))
        assertEquals(null, BundleReader.ABI_SPLIT.matchEntire("config.xxhdpi"))
    }

    @Test
    fun permissionDeclaredInAnotherSplitFollows() {
        ApkModule.loadApkFile(sample).use { m ->
            m.setLoadDefaultFramework(false)
            val perm = "com.example.hello.permission.FEATURE_ONLY"
            m.androidManifest.addUsesPermission(perm)
            val mp = ManifestPatcher("com.example.hello", "com.example.hellq", siblingPermissions = setOf(perm))
            mp.patch(m, false, CloneRequest(listOf(sample), "com.example.hellq"), PatchReport())
            val used = m.androidManifest.usesPermissions
            assertTrue("com.example.hellq.permission.FEATURE_ONLY" in used)
            assertFalse(perm in used)
        }
    }
}
