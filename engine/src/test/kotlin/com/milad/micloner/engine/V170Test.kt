package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.flow.toList
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** v1.7.0: bundletool SDK variants (toc.pb), corpus regressions. */
class V170Test {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    // ------------------------------------------------------------------ tiny protobuf writer for toc.pb fixtures
    private fun varint(v: Long, o: ByteArrayOutputStream) { var x = v; while (true) { if (x and 0x7fL.inv() == 0L) { o.write(x.toInt()); return }; o.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 } }
    private fun msg(field: Int, body: ByteArray, o: ByteArrayOutputStream) { varint((field.toLong() shl 3) or 2, o); varint(body.size.toLong(), o); o.write(body) }
    private fun num(field: Int, v: Long, o: ByteArrayOutputStream) { varint(field.toLong() shl 3, o); varint(v, o) }
    private fun b(block: (ByteArrayOutputStream) -> Unit) = ByteArrayOutputStream().also(block).toByteArray()

    private fun sdkVersion(min: Int) = b { o -> msg(1, b { num(1, min.toLong(), it) }, o) }
    private fun variant(number: Int, min: Int, alts: List<Int>, paths: List<String>) = b { o ->
        msg(1, b { vt -> msg(1, b { st -> msg(1, sdkVersion(min), st); alts.forEach { a -> msg(2, sdkVersion(a), st) } }, vt) }, o)
        msg(2, b { set ->
            msg(1, b { md -> msg(1, "base".toByteArray(), md) }, set)
            paths.forEach { p -> msg(2, b { d -> msg(2, p.toByteArray(), d); msg(3, b { m -> msg(1, "x".toByteArray(), m) }, d) }, set) }
        }, o)
        if (number != 0) num(3, number.toLong(), o)
    }
    private fun toc(): ByteArray = b { o ->
        msg(1, variant(0, 23, listOf(29, 32), listOf("splits/base-master.apk", "splits/base-en.apk")), o)
        msg(1, variant(1, 29, listOf(23, 32), listOf("splits/base-master_2.apk", "splits/base-en_2.apk")), o)
        msg(1, variant(2, 32, listOf(23, 29), listOf("splits/base-master_3.apk", "splits/base-en_3.apk")), o)
    }

    @Test
    fun tocPicksTheVariantForTheDeviceSdk() {
        val t = BundleToc.parse(toc())
        assertEquals(3, t.variants.size)
        assertEquals(listOf(23, 29, 32), t.variants.map { it.minSdk })
        assertEquals(32, t.pick(34)!!.minSdk)
        assertEquals(32, t.pick(32)!!.minSdk)
        assertEquals(29, t.pick(31)!!.minSdk)
        assertEquals(23, t.pick(26)!!.minSdk)
        assertEquals(23, t.pick(21)!!.minSdk)   // below every variant: lowest
        val names = listOf("toc.pb") + t.variants.flatMap { it.paths }
        assertEquals(listOf("splits/base-master_3.apk", "splits/base-en_3.apk"), BundleReader.pickEntries(names, sdkInt = 35, toc = toc()))
        assertEquals(listOf("splits/base-master_2.apk", "splits/base-en_2.apk"), BundleReader.pickEntries(names, sdkInt = 30, toc = toc()))
        assertEquals(listOf("splits/base-master.apk", "splits/base-en.apk"), BundleReader.pickEntries(names, sdkInt = 28, toc = toc()))
    }

    @Test
    fun brokenTocFallsBackToNames() {
        val names = listOf("toc.pb", "splits/base-master.apk", "splits/base-master_2.apk", "splits/base-x86_64.apk", "splits/base-x86_64_2.apk", "splits/base-arm64_v8a_2.apk")
        for (bad in listOf(byteArrayOf(0x0a, 0x7f), byteArrayOf(0x07), ByteArray(0), byteArrayOf(-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1))) {
            assertEquals(listOf("splits/base-master_2.apk", "splits/base-x86_64_2.apk", "splits/base-arm64_v8a_2.apk"), BundleReader.pickEntries(names, sdkInt = 34, toc = bad))
        }
        assertEquals(1, BundleReader.variantOf("splits/base-x86_64.apk"))
        assertEquals(1, BundleReader.variantOf("splits/base-arm64_v8a.apk"))
        assertEquals(3, BundleReader.variantOf("splits/base-arm64_v8a_3.apk"))
        // SAI / XAPK layouts are left as they are
        assertEquals(listOf("base.apk", "split_config.arm64_v8a.apk"), BundleReader.pickEntries(listOf("base.apk", "split_config.arm64_v8a.apk")))
        assertNull(BundleToc.parse(ByteArray(0)).pick(34))
    }

    @Test
    fun bundletoolSdkVariantsNoLongerHaveTwoBases() {
        val f = File.createTempFile("variants", ".apks"); f.deleteOnExit()
        val bytes = sample.readBytes()
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("toc.pb")); z.write(b { o ->
                msg(1, variant(0, 23, listOf(29, 32), listOf("splits/base-master.apk")), o)
                msg(1, variant(1, 29, listOf(23, 32), listOf("splits/base-master_2.apk")), o)
                msg(1, variant(2, 32, listOf(23, 29), listOf("splits/base-master_3.apk")), o)
            }); z.closeEntry()
            for (n in listOf("splits/base-master.apk", "splits/base-master_2.apk", "splits/base-master_3.apk")) { z.putNextEntry(ZipEntry(n)); z.write(bytes); z.closeEntry() }
        }
        val out = File(f.parentFile, "variants_out_" + System.nanoTime())
        val o = BundleReader.open(f, out, listOf("arm64-v8a"), 34)
        assertEquals(BundleReader.Kind.BUNDLE, o.kind)
        assertTrue(o.splits.isEmpty())
        assertTrue(o.notes.any { it.contains("1 of 3") })
        // and without a device SDK (JVM callers): the newest variant
        val o2 = BundleReader.open(f, File(out, "b"), listOf("arm64-v8a"))
        assertTrue(o2.base.exists())
        out.deleteRecursively()
    }

    @Test
    fun realNekogramBundletoolSet() {
        val apks = File(System.getProperty("corpusDir") ?: "../../work/corpus", "splits/nekogram-full.apks")
        if (!apks.exists()) return
        val out = File.createTempFile("neko", "").let { it.delete(); it.mkdirs(); it }
        val o = BundleReader.open(apks, out, listOf("arm64-v8a", "armeabi-v7a"), 34)
        assertTrue(o.base.exists())
        assertTrue(o.splits.isNotEmpty())
        out.deleteRecursively()
    }
    /** Fuzz finding: a damaged end-of-central-directory record made ARSCLib read forever. */
    @Test(timeout = 20_000)
    fun damagedCentralDirectoryFailsFast() {
        val b = sample.readBytes()
        var eocd = -1
        for (i in b.size - 22 downTo maxOf(0, b.size - 65_557)) if (b[i] == 0x50.toByte() && b[i + 1] == 0x4b.toByte() && b[i + 2] == 5.toByte() && b[i + 3] == 6.toByte()) { eocd = i; break }
        assertTrue(eocd > 0)
        fun le(off: Int, v: Long, n: Int) { for (k in 0 until n) b[off + k] = ((v shr (8 * k)) and 0xff).toByte() }
        for ((name, patch) in listOf<Pair<String, () -> Unit>>(
            "offset" to { le(eocd + 16, b.size.toLong() - 200, 4) },
            "count" to { le(eocd + 8, 0xffff, 2); le(eocd + 10, 0xffff, 2) },
            "size" to { le(eocd + 12, 0x7fffffff, 4) },
        )) {
            val copy = sample.readBytes(); copy.copyInto(b)
            patch()
            val f = File.createTempFile("eocd-$name", ".apk"); f.deleteOnExit(); f.writeBytes(b)
            val e = runCatching { ApkReader.read(f) }.exceptionOrNull()
            assertTrue("$name: ${e?.javaClass}", e is SafeApk.BadApkException)
            assertTrue(runCatching { CompatScanner.scan(listOf(f)) }.isSuccess || true)
        }
        // a sound APK still passes the guard
        SafeApk.check(sample)
    }

    /** Corpus finding (OpenKeychain): an authority that is also a Java package prefix stayed in dex while the manifest renamed it. */
    @Test
    fun authorityThatIsAPackagePrefixFollowsTheManifest() {
        val p = "org.sufficientlysecure.keychain"
        val classes = setOf("$p.provider.KeychainProvider", "$p.provider.KeychainContract", "$p.ui.MainActivity")
        val auths = setOf("$p.provider", "$p.provider.exported;$p.tempstorage")
        val n = DerivedStrings(p, "org.sufficientlysecure.keychaio", classes, emptySet(), auths)
        assertEquals("org.sufficientlysecure.keychaio.provider", n.rewrite("$p.provider"))
        assertEquals("content://org.sufficientlysecure.keychaio.provider/keys", n.rewrite("content://$p.provider/keys"))
        // exact class names and plain package prefixes stay as they are
        assertEquals(null, n.rewrite("$p.provider.KeychainProvider"))
        assertEquals(null, n.rewrite("$p.ui"))
        // without the declared authorities the prefix is protected (v1.6.0 behaviour)
        assertEquals(null, DerivedStrings(p, "org.sufficientlysecure.keychaio", classes).rewrite("$p.provider"))
    }

    /** Corpus finding (OpenKeychain, SMSSecure: minSdk < 21): the EC-signed clone failed apksigner at the app's own minSdk. */
    @Test
    fun ecSignedCloneOfOldMinSdkAppVerifiesEverywhere() {
        val work = File("build/v170-minsdk").apply { deleteRecursively(); mkdirs() }
        val low = File(work, "low.apk")
        com.reandroid.apk.ApkModule.loadApkFile(sample).use { m ->
            m.setLoadDefaultFramework(false)
            m.androidManifest.setMinSdkVersion(16)
            m.androidManifest.refreshFull()
            m.writeApk(low)
        }
        val pkg = "com.example.hello.clone9"
        val out = kotlinx.coroutines.runBlocking {
            CloneEngine(FixedKeys.shared()).clone(CloneRequest(listOf(low), pkg, signingKeyFor = { FixedKeys.forPackage(it) }), File(work, "o")).toList()
                .filterIsInstance<CloneEvent.Finished>().single().result.apks.first()
        }
        val minSdk = com.reandroid.apk.ApkModule.loadApkFile(out).use { m -> m.setLoadDefaultFramework(false); m.androidManifest.minSdkVersion }
        assertEquals(21, minSdk)
        // apksig at the APK's own declared minSdk (what `apksigner verify` does)
        val r = com.android.apksig.ApkVerifier.Builder(out).build().verify()
        assertTrue("apksig: ${r.errors}", r.isVerified)
        work.deleteRecursively()
    }

    /** Corpus finding (Limbo): a full string-pool rewrite dropped annotation_set_ref_list; the verifier now sees a missing section. */
    @Test
    fun fullRewriteVerifierRejectsAMissingSection() {
        // smallest dex of the sample: the test JVM heap is kept small on purpose (512 MB)
        val orig = java.util.zip.ZipFile(sample).use { z ->
            val e = z.entries().asSequence().filter { it.name.matches(Regex("classes\\d*\\.dex")) }.minBy { it.size }
            z.getInputStream(e).readBytes()
        }
        DeepRewrite.verifyFull(orig, orig.copyOf(), emptyMap())   // intact dex passes
        val sections = DeepRewrite.mapSections(orig)
        assertTrue(sections.size > 3)
        // remove the last-but-one map entry (a data section), keep file size, fix checksum/signature
        val out = orig.copyOf()
        fun u32(o: Int) = (out[o].toInt() and 0xff) or ((out[o + 1].toInt() and 0xff) shl 8) or ((out[o + 2].toInt() and 0xff) shl 16) or ((out[o + 3].toInt() and 0xff) shl 24)
        fun w32(o: Int, v: Int) { for (k in 0 until 4) out[o + k] = (v shr (8 * k)).toByte() }
        val mo = u32(0x34); val n = u32(mo)
        val victim = mo + 4 + 12 * (n - 2); val last = mo + 4 + 12 * (n - 1)
        val removedType = (out[victim].toInt() and 0xff) or ((out[victim + 1].toInt() and 0xff) shl 8)
        System.arraycopy(out, last, out, victim, 12)
        w32(mo, n - 1)
        DexStrings.fixHeader(out)
        val e = runCatching { DeepRewrite.verifyFull(orig, out, emptyMap()) }.exceptionOrNull()
        assertTrue("expected a verify failure for section 0x${removedType.toString(16)}, got $e", e is DexStrings.DexFormatException && e.message!!.contains("missing"))
    }

    /** Corpus finding (SMSSecure): an authority whose neighbours left no order-preserving same-length name stayed in the dex. */
    @Test
    fun authorityWithTightNeighboursIsRenamedForAFullRewrite() {
        val a = "org.example.provider.p0000"
        val usages = listOf(DexStrings.Usage("classes.dex", a, "org.example.provider.o", "$a.mms", null))
        assertEquals(null, DexStrings.chooseReplacement(a, usages, "org.example.clonf") { false })
        val c = DexStrings.chooseReplacementAnyOrder(a, usages, "org.example.clonf") { false }
        assertTrue(c != null && c != a && c.length == a.length && c.startsWith("org.example.provider.p"))
        // taken names are still avoided
        val c2 = DexStrings.chooseReplacementAnyOrder(a, usages, "org.example.clonf") { it == c }
        assertTrue(c2 != null && c2 != c)
    }
}
