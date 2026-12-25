package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.milad.micloner.stub.Exporter
import com.milad.micloner.stub.Importer
import com.milad.micloner.stub.Index
import com.milad.micloner.stub.Tar
import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.sql.DriverManager
import java.util.Properties
import kotlin.random.Random

class DataExportTest {

    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")
    private val pw = KeySource.Password("correct horse".toCharArray(), iterations = 20_000)
    private val fakeHostCert = "ab".repeat(32)

    private fun tmp(name: String) = Files.createTempDirectory("mc-$name").toFile()

    private fun sha(b: ByteArray) = Index.hex(MessageDigest.getInstance("SHA-256").digest(b))

    /** rel path -> "d" | "l:target" | "f:sha" for every entry under [dir] (no link following). */
    private fun tree(dir: File, skipTop: Set<String> = emptySet()): Map<String, String> {
        val out = sortedMapOf<String, String>()
        fun walk(d: File, rel: String) {
            for (n in (d.list() ?: emptyArray()).sorted()) {
                val f = File(d, n)
                val r = if (rel.isEmpty()) n else "$rel/$n"
                if (rel.isEmpty() && n in skipTop) continue
                when {
                    Files.isSymbolicLink(f.toPath()) -> out[r] = "l:" + Files.readSymbolicLink(f.toPath())
                    f.isDirectory -> { out[r] = "d"; walk(f, r) }
                    else -> out[r] = "f:" + sha(f.readBytes())
                }
            }
        }
        walk(dir, "")
        return out
    }

    private fun roots(base: File) = linkedMapOf("ce" to File(base, "ce"), "de" to File(base, "de"), "ext" to File(base, "ext"))

    /** A realistic clone data dir: databases, prefs, odd names, deep paths, symlinks, excluded dirs. */
    private fun makeAppData(base: File, rnd: Random = Random(7)): LinkedHashMap<String, File> {
        val r = roots(base)
        val ce = r["ce"]!!.apply { mkdirs() }
        File(ce, "files").mkdirs()
        File(ce, "files/empty.bin").writeBytes(ByteArray(0))
        File(ce, "files/one.bin").writeBytes(byteArrayOf(42))
        File(ce, "files/tgnet.dat").writeBytes(rnd.nextBytes(3121))
        File(ce, "files/mib-1.bin").writeBytes(rnd.nextBytes((1 shl 20) - 1))
        File(ce, "files/mib+1.bin").writeBytes(rnd.nextBytes((1 shl 20) + 1))
        File(ce, "files/فارسی ✓ émoji 😀.txt").writeText("سلام")
        val deep = File(ce, "files/" + "d".repeat(60) + "/" + "e".repeat(60) + "/" + "f".repeat(40) + ".txt")
        deep.parentFile.mkdirs(); deep.writeText("long path")
        File(ce, "shared_prefs").mkdirs()
        File(ce, "shared_prefs/userconfing.xml").writeText("<map><string name=\"user\">x</string></map>")
        File(ce, "shared_prefs/com.google.android.gms.appid.xml").writeText("<map/>")
        File(ce, "databases").mkdirs()
        File(ce, "databases/cache4.db").writeBytes(rnd.nextBytes(8192))
        File(ce, "databases/cache4.db-wal").writeBytes(rnd.nextBytes(4096))
        File(ce, "databases/cache4.db-shm").writeBytes(rnd.nextBytes(32768))
        File(ce, "no_backup").mkdirs(); File(ce, "no_backup/session").writeText("nb")
        File(ce, "app_webview/Default/Cache").mkdirs(); File(ce, "app_webview/Default/Cache/x").writeText("c")
        File(ce, "app_webview/Default/Cookies").writeText("cookie")
        File(ce, "cache").mkdirs(); File(ce, "cache/tmp").writeText("cache")
        File(ce, "code_cache").mkdirs(); File(ce, "code_cache/x").writeText("code")
        File(ce, "emptydir").mkdirs()
        Files.createSymbolicLink(File(ce, "lib").toPath(), Paths.get("/system/lib64"))
        Files.createSymbolicLink(File(ce, "files/current").toPath(), Paths.get("tgnet.dat"))
        Files.createSymbolicLink(File(ce, "files/evil").toPath(), Paths.get("../../../etc/passwd"))
        val de = r["de"]!!.apply { mkdirs() }
        File(de, "shared_prefs").mkdirs(); File(de, "shared_prefs/de.xml").writeText("<map/>")
        val ext = r["ext"]!!.apply { mkdirs() }
        File(ext, "files/Telegram/Telegram Images").mkdirs()
        File(ext, "files/Telegram/Telegram Images/a.jpg").writeBytes(rnd.nextBytes(50_000))
        File(ext, "cache").mkdirs(); File(ext, "cache/c").writeText("c")
        return r
    }

    /** What an export with default options should contain, per root. */
    private fun expectedCe(ce: File) = tree(ce, setOf("lib", "code_cache", "cache")).filterKeys {
        it != "shared_prefs/com.google.android.gms.appid.xml" && !it.startsWith("app_webview/Default/Cache") && it != "files/evil"
    }

    private fun exportToMcData(roots: LinkedHashMap<String, File>, out: File, opts: Exporter.Options = Exporter.Options(), seg: Int = 64 * 1024): Index {
        val tarBytes = ByteArrayOutputStream()
        Exporter(roots, opts).export(tarBytes, null)
        out.outputStream().use { o ->
            val w = McDataWriter(o, listOf(pw), segmentSize = seg)
            w.putManifest("""{"format":"micloner-appdata","formatVersion":1,"source":{"originalPackage":"org.example"}}""")
            val ix = AppDataTransfer.helperTarToMcData(ByteArrayInputStream(tarBytes.toByteArray()), w)
            w.finish()
            return ix
        }
    }

    /** Mi Cloner's import order: full verification first, then stage + commit through the helper code. */
    private fun importMcData(file: File, roots: LinkedHashMap<String, File>, key: KeySource = pw) {
        file.inputStream().use { McDataReader.verify(it, key) }
        val tar = ByteArrayOutputStream()
        file.inputStream().use { AppDataTransfer.mcDataToHelperTar(McDataReader(it, key), tar) }
        val imp = Importer(roots)
        imp.stage(ByteArrayInputStream(tar.toByteArray()), null)
        imp.commit()
    }

    // ------------------------------------------------------------------------------------------------ injection

    private fun cloneWithStub(apk: File, work: File): Pair<CloneResult, File> = runBlocking {
        val info = ApkReader.read(apk)
        val key = SigningKeyStore(File(work, "k.p12"), "pw".toCharArray()).loadOrCreate()
        val req = CloneRequest(
            sourceApks = listOf(apk), newPackage = PackageNames.cloneName(info.packageName, 3),
            label = "Data clone", dataStub = DataStubSpec(stubDex.readBytes(), "com.milad.micloner", fakeHostCert),
        )
        val ev = CloneEngine(key).clone(req, work).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        val res = ev.filterIsInstance<CloneEvent.Finished>().single().result
        res to res.apks.first()
    }

    private fun checkInjected(out: File, newPkg: String, expectOrig: String?) {
        val m = ApkModule.loadApkFile(out)
        try {
            m.setLoadDefaultFramework(false)
            val names = m.zipEntryMap.listInputSources().map { it.alias }.toSet()
            val dexes = names.filter { Regex("classes\\d*\\.dex").matches(it) }.sortedBy { it.length * 100 + it.hashCode() % 100 }
            // contiguous numbering and the stub is the last one
            val n = names.count { Regex("classes\\d*\\.dex").matches(it) }
            for (i in 1..n) assertTrue("dex $i missing in $dexes", (if (i == 1) "classes.dex" else "classes$i.dex") in names)
            val last = if (n == 1) "classes.dex" else "classes$n.dex"
            assertTrue(m.getInputSource(last).openStream().readBytes().contentEquals(stubDex.readBytes()))
            val props = Properties().apply { load(m.getInputSource(StubInjector.CONFIG_PATH).openStream()) }
            assertEquals(fakeHostCert, props.getProperty("hostCert"))
            assertEquals(expectOrig ?: "", props.getProperty("origFactory"))

            val man = m.androidManifest
            val app = man.applicationElement
            assertEquals(StubInjector.FACTORY, app.searchAttributeByResourceId(ManifestPatcher.ID_APP_COMPONENT_FACTORY).valueAsString)
            val prov = app.listElements("provider").single { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString == StubInjector.PROVIDER }
            assertEquals("$newPkg.micloner.data", prov.searchAttributeByResourceId(ManifestPatcher.ID_AUTHORITIES).valueAsString)
            assertEquals(StubInjector.PERMISSION, prov.searchAttributeByResourceId(ManifestPatcher.ID_PERMISSION).valueAsString)
            assertEquals(StubInjector.PROCESS, prov.searchAttributeByResourceId(StubInjector.ID_PROCESS).valueAsString)
            assertTrue(prov.searchAttributeByResourceId(ManifestPatcher.ID_EXPORTED).valueAsBoolean)
            val ids = prov.attributes.asSequence().map { it.nameId }.toList()
            assertEquals("provider attributes must be sorted by resource id", ids.sorted(), ids)
            val appIds = app.attributes.asSequence().map { it.nameId }.filter { it != 0 }.toList()
            assertEquals("application attributes must be sorted", appIds.sorted(), appIds)
            val metas = app.listElements("meta-data").associate {
                it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString to it.searchAttributeByResourceId(StubInjector.ID_VALUE).valueAsString
            }
            assertEquals("1", metas[StubInjector.META_STUB_VERSION])
            assertEquals(fakeHostCert, metas[StubInjector.META_CERT])
            assertEquals(expectOrig, metas[StubInjector.META_ORIG_FACTORY])
        } finally { m.close() }
        val v = ApkVerifier.Builder(out).build().verify()
        assertTrue("apksig: ${v.errors}", v.isVerified)
        assertTrue(v.isVerifiedUsingV2Scheme && v.isVerifiedUsingV3Scheme)
    }

    @Test
    fun stubDexIsSmallAndPresent() {
        assertTrue("stub dex not built: $stubDex", stubDex.isFile)
        assertTrue("stub dex too big: ${stubDex.length()}", stubDex.length() < 180_000) // v2.8.0: +bar colors, audio/welcome/exit timer, cookies, rt overlay, install info (~163 KB)
        assertEquals("dex\n", String(stubDex.readBytes().copyOf(4), Charsets.ISO_8859_1))
    }

    @Test
    fun injectsHelperIntoSample() {
        val work = File("build/test-stub").apply { deleteRecursively(); mkdirs() }
        val (res, out) = cloneWithStub(sample, work)
        assertNotNull(res.report.dataStubDex)
        // The feasibility sample already declares androidx CoreComponentFactory: it must be chained, not lost.
        checkInjected(out, res.newPackage, res.report.originalComponentFactory)
    }

    @Test
    fun injectsHelperChainingExistingFactory() {
        // Mi Cloner's own release APK has androidx CoreComponentFactory and several dex files.
        val apk = File(System.getProperty("miclonerApk") ?: "")
        if (!apk.isFile) { println("skip: $apk not found"); return }
        val work = File("build/test-stub2").apply { deleteRecursively(); mkdirs() }
        val (res, out) = cloneWithStub(apk, work)
        assertEquals("androidx.core.app.CoreComponentFactory", res.report.originalComponentFactory)
        checkInjected(out, res.newPackage, "androidx.core.app.CoreComponentFactory")
    }

    @Test
    fun dexNaming() {
        assertEquals("classes.dex", StubInjector.nextDexName(setOf("AndroidManifest.xml")))
        assertEquals("classes2.dex", StubInjector.nextDexName(setOf("classes.dex")))
        assertEquals("classes4.dex", StubInjector.nextDexName(setOf("classes.dex", "classes2.dex", "classes3.dex")))
        assertEquals("classes3.dex", StubInjector.nextDexName(setOf("classes.dex", "classes2.dex", "classes5.dex")))
    }

    // ------------------------------------------------------------------------------------------------ archive

    @Test
    fun roundTripRestoresExactTree() {
        val src = tmp("src"); val srcRoots = makeAppData(src)
        val file = File(tmp("out"), "Telegram 2 – 2026-12-05.mcdata")
        val ix = exportToMcData(srcRoots, file)
        assertTrue(ix.skipped.any { it.contains("files/evil") })
        assertTrue(file.length() > 0)

        val (manifest, ix2) = file.inputStream().use { McDataReader.verify(it, pw) }
        assertTrue(manifest.contains("micloner-appdata"))
        assertEquals(ix.fileCount(), ix2.fileCount())

        // Target: an existing clone with other data, plus system-managed entries that must survive.
        val dst = tmp("dst"); val dstRoots = roots(dst)
        val dce = dstRoots["ce"]!!.apply { mkdirs() }
        File(dce, "files").mkdirs(); File(dce, "files/old-only.txt").writeText("old")
        File(dce, "databases").mkdirs(); File(dce, "databases/cache4.db-wal").writeText("STALE WAL")
        File(dce, "code_cache").mkdirs(); File(dce, "code_cache/keep").writeText("k")
        Files.createSymbolicLink(File(dce, "lib").toPath(), Paths.get("/data/app/x/lib"))
        dstRoots["de"]!!.mkdirs(); dstRoots["ext"]!!.mkdirs()
        importMcData(file, dstRoots)

        assertEquals(expectedCe(srcRoots["ce"]!!), tree(dce, setOf("lib", "code_cache", "cache")))
        assertEquals(tree(srcRoots["de"]!!), tree(dstRoots["de"]!!))
        assertEquals(tree(srcRoots["ext"]!!, setOf("cache")), tree(dstRoots["ext"]!!))
        assertFalse(File(dce, "files/old-only.txt").exists())
        assertEquals("l:/data/app/x/lib", tree(dce)["lib"])
        assertEquals("k", File(dce, "code_cache/keep").readText())
        assertFalse(Importer.hasLeftovers(dstRoots))
        assertEquals("سلام", File(dce, "files/فارسی ✓ émoji 😀.txt").readText())
    }

    @Test
    fun wrongPasswordFailsFast() {
        val src = tmp("wp"); val file = File(tmp("wpo"), "a.mcdata")
        exportToMcData(makeAppData(src), file)
        val t0 = System.nanoTime()
        try {
            file.inputStream().use { McDataReader.verify(it, KeySource.Password("nope".toCharArray(), 20_000)) }
            fail("wrong password accepted")
        } catch (e: McDataException) {
            assertEquals(McDataException.Kind.WRONG_PASSWORD, e.kind)
        }
        assertTrue((System.nanoTime() - t0) < 5_000_000_000L)
    }

    @Test
    fun tamperingIsDetectedBeforeAnyWrite() {
        val src = tmp("tsrc"); val srcRoots = makeAppData(src)
        val good = File(tmp("tout"), "good.mcdata")
        exportToMcData(srcRoots, good, seg = 16 * 1024)
        val bytes = good.readBytes()
        val hdrLen = McDataHeader.read(ByteArrayInputStream(bytes)).bytes.size
        val segTotal = 16 * 1024 + 16
        val nSeg = (bytes.size - hdrLen + segTotal - 1) / segTotal
        assertTrue("need several segments, got $nSeg", nSeg >= 4)

        val variants = linkedMapOf<String, ByteArray>()
        variants["magic"] = bytes.copyOf().also { it[2] = (it[2].toInt() xor 1).toByte() }
        variants["header flags"] = bytes.copyOf().also { it[11] = (it[11].toInt() xor 1).toByte() }
        variants["slot salt"] = bytes.copyOf().also { it[30] = (it[30].toInt() xor 1).toByte() }
        variants["wrapped key"] = bytes.copyOf().also { it[hdrLen - 10] = (it[hdrLen - 10].toInt() xor 1).toByte() }
        variants["segment 0"] = bytes.copyOf().also { it[hdrLen + 100] = (it[hdrLen + 100].toInt() xor 1).toByte() }
        variants["middle segment"] = bytes.copyOf().also { val p = hdrLen + segTotal * 2 + 7; it[p] = (it[p].toInt() xor 0x80).toByte() }
        variants["last byte"] = bytes.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte() }
        variants["drop last segment"] = bytes.copyOf(hdrLen + segTotal * (nSeg - 1))
        variants["truncate mid segment"] = bytes.copyOf(hdrLen + segTotal + 333)
        variants["append junk"] = bytes + ByteArray(40) { 7 }
        variants["swap segments"] = bytes.copyOf().also {
            val a = bytes.copyOfRange(hdrLen, hdrLen + segTotal); val b = bytes.copyOfRange(hdrLen + segTotal, hdrLen + 2 * segTotal)
            System.arraycopy(b, 0, it, hdrLen, segTotal); System.arraycopy(a, 0, it, hdrLen + segTotal, segTotal)
        }

        // Every flipped bit anywhere must fail, too (sampled positions across the file).
        val rnd = Random(3)
        repeat(12) { k ->
            val p = rnd.nextInt(bytes.size)
            variants["random bit $k @$p"] = bytes.copyOf().also { it[p] = (it[p].toInt() xor (1 shl rnd.nextInt(8))).toByte() }
        }

        for ((name, data) in variants) {
            val dst = tmp("tdst"); val dstRoots = roots(dst)
            val dce = dstRoots["ce"]!!.apply { mkdirs() }
            File(dce, "files").mkdirs(); File(dce, "files/keep.txt").writeText("original data")
            val before = tree(dst)
            val f = File(tmp("tv"), "bad.mcdata").apply { writeBytes(data) }
            try {
                importMcData(f, dstRoots)
                fail("tampered file accepted: $name")
            } catch (e: McDataException) {
                // expected: specific error
            }
            assertEquals("target changed by rejected import ($name)", before, tree(dst))
            assertFalse("leftovers after $name", Importer.hasLeftovers(dstRoots))
        }
    }

    @Test
    fun corruptHelperStreamIsRejected() {
        val src = tmp("hs"); val roots = makeAppData(src)
        val tar = ByteArrayOutputStream().also { Exporter(roots, Exporter.Options()).export(it, null) }.toByteArray()
        // Flip a data byte inside the helper TAR (simulates pipe corruption): checksum vs helper index must fail.
        val i = String(tar, Charsets.ISO_8859_1).indexOf("ce/files/tgnet.dat") + 512 + 10
        tar[i] = (tar[i].toInt() xor 1).toByte()
        val w = McDataWriter(ByteArrayOutputStream(), listOf(pw), segmentSize = 64 * 1024)
        w.putManifest("{}")
        try { AppDataTransfer.helperTarToMcData(ByteArrayInputStream(tar), w); fail("accepted corrupt stream") } catch (e: IOException) {
            assertTrue(e.message!!.contains("checksum"))
        }
        // Truncated helper stream (helper died): no index -> error.
        val cut = ByteArrayOutputStream().also { Exporter(roots, Exporter.Options()).export(it, null) }.toByteArray().let { it.copyOf(it.size / 2) }
        val w2 = McDataWriter(ByteArrayOutputStream(), listOf(pw), segmentSize = 64 * 1024)
        w2.putManifest("{}")
        try { AppDataTransfer.helperTarToMcData(ByteArrayInputStream(cut), w2); fail("accepted truncated stream") } catch (_: IOException) { }
    }

    @Test
    fun rawKeySlotAndBothSlots() {
        val key = ByteArray(32) { it.toByte() }
        val out = ByteArrayOutputStream()
        val w = McDataWriter(out, listOf(KeySource.RawKey(key), pw), segmentSize = 8192)
        w.putManifest("{\"x\":1}")
        w.putDir("ce/")
        val data = Random(1).nextBytes(50_000)
        w.putFile("ce/a", data.size.toLong(), 384, 0, ByteArrayInputStream(data))
        w.finish()
        val a = McDataReader.verify(ByteArrayInputStream(out.toByteArray()), KeySource.RawKey(key))
        val b = McDataReader.verify(ByteArrayInputStream(out.toByteArray()), pw)
        assertEquals(1, a.second.fileCount()); assertEquals(1, b.second.fileCount())
        try { McDataReader.verify(ByteArrayInputStream(out.toByteArray()), KeySource.RawKey(ByteArray(32))); fail() } catch (e: McDataException) {
            assertEquals(McDataException.Kind.WRONG_PASSWORD, e.kind)
        }
    }

    // ------------------------------------------------------------------------------------------------ SQLite WAL

    @Test
    fun walDatabaseSurvivesExportImport() {
        val src = tmp("wal"); val roots = roots(src)
        val db = File(roots["ce"], "databases/cache4.db").apply { parentFile.mkdirs() }
        roots["de"]!!.mkdirs()
        val conn = DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}")
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA wal_autocheckpoint=0")
            st.execute("CREATE TABLE messages(id INTEGER PRIMARY KEY, body TEXT)")
        }
        conn.autoCommit = false
        conn.prepareStatement("INSERT INTO messages(body) VALUES (?)").use { ps ->
            for (i in 1..1000) { ps.setString(1, "message $i"); ps.addBatch() }
            ps.executeBatch()
        }
        conn.commit()
        try {
            val wal = File(db.path + "-wal")
            assertTrue("WAL should hold the rows", wal.isFile && wal.length() > 0)
            // Export while the "app" still holds the files exactly as a killed process leaves them.
            val file = File(tmp("walo"), "db.mcdata")
            exportToMcData(roots, file)

            // Control: the main db file alone does not have the rows (proves the WAL matters).
            val lonely = File(tmp("lonely"), "cache4.db").apply { writeBytes(db.readBytes()) }
            val controlRows = runCatching {
                DriverManager.getConnection("jdbc:sqlite:${lonely.absolutePath}").use { c ->
                    c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM messages").use { it.next(); it.getInt(1) } }
                }
            }.getOrDefault(-1)
            assertTrue("db without -wal unexpectedly complete ($controlRows)", controlRows != 1000)

            val dst = tmp("wald"); val dstRoots = roots(dst)
            dstRoots["ce"]!!.mkdirs(); dstRoots["de"]!!.mkdirs()
            importMcData(file, dstRoots)
            val restored = File(dstRoots["ce"], "databases/cache4.db")
            assertTrue(File(restored.path + "-wal").isFile)
            DriverManager.getConnection("jdbc:sqlite:${restored.absolutePath}").use { c ->
                c.createStatement().use { s ->
                    s.executeQuery("SELECT count(*), max(body) FROM messages").use { rs ->
                        rs.next(); assertEquals(1000, rs.getInt(1))
                    }
                    s.executeQuery("PRAGMA integrity_check").use { rs -> rs.next(); assertEquals("ok", rs.getString(1)) }
                }
            }
        } finally { conn.close() }
    }

    // ------------------------------------------------------------------------------------------------ journal

    private fun buildArchiveTar(): ByteArray {
        val src = tmp("jsrc"); val r = roots(src)
        val ce = r["ce"]!!.apply { mkdirs() }
        File(ce, "files").mkdirs(); File(ce, "files/new.txt").writeText("NEW")
        File(ce, "shared_prefs").mkdirs(); File(ce, "shared_prefs/p.xml").writeText("<new/>")
        File(ce, "databases").mkdirs(); File(ce, "databases/d.db").writeText("newdb")
        r["de"]!!.mkdirs(); File(r["de"], "de_new").writeText("DE NEW")
        return ByteArrayOutputStream().also { Exporter(r, Exporter.Options().apply { includeExternal = false }).export(it, null) }.toByteArray()
    }

    private fun oldTarget(): Pair<File, LinkedHashMap<String, File>> {
        val dst = tmp("jdst"); val r = roots(dst)
        val ce = r["ce"]!!.apply { mkdirs() }
        File(ce, "files").mkdirs(); File(ce, "files/old.txt").writeText("OLD")
        File(ce, "shared_prefs").mkdirs(); File(ce, "shared_prefs/p.xml").writeText("<old/>")
        File(ce, "old_dir").mkdirs(); File(ce, "old_dir/x").writeText("x")
        File(ce, "code_cache").mkdirs(); File(ce, "code_cache/c").writeText("c")
        Files.createSymbolicLink(File(ce, "lib").toPath(), Paths.get("/data/app/lib"))
        r["de"]!!.mkdirs(); File(r["de"], "de_old").writeText("DE OLD")
        r["ext"]!!.mkdirs(); File(r["ext"], "ext_old").writeText("EXT")
        return dst to r
    }

    @Test
    fun journaledSwapRecoversFromCrashAtEveryStep() {
        val tar = buildArchiveTar()
        val (_, refRoots) = oldTarget()
        val oldCe = tree(refRoots["ce"]!!); val oldDe = tree(refRoots["de"]!!); val oldExt = tree(refRoots["ext"]!!)
        // Reference "new" state: run once without faults.
        val (_, newRoots) = oldTarget()
        Importer(newRoots).apply { stage(ByteArrayInputStream(tar), null); commit() }
        val newCe = tree(newRoots["ce"]!!); val newDe = tree(newRoots["de"]!!)
        assertTrue(newCe.containsKey("files/new.txt") && !newCe.containsKey("files/old.txt") && newCe.containsKey("lib") && newCe.containsKey("code_cache/c"))
        assertEquals(oldExt, tree(newRoots["ext"]!!)) // ext not in archive -> untouched

        // Count the fault points of a full run.
        val steps = ArrayList<String>()
        Importer(oldTarget().second).apply { setFaultHook { steps += it }; stage(ByteArrayInputStream(tar), null); commit() }
        assertTrue(steps.size > 6)
        var rolledBack = 0; var rolledForward = 0
        for (k in steps.indices) {
            val (_, r) = oldTarget()
            val imp = Importer(r)
            var n = 0
            imp.setFaultHook { if (n++ == k) throw IOException("simulated crash at $it") }
            imp.stage(ByteArrayInputStream(tar), null)
            try { imp.commit(); fail("no crash at step $k") } catch (_: IOException) { }
            Importer.recover(r) // as the helper / StubFactory would on the next start
            val ce = tree(r["ce"]!!); val de = tree(r["de"]!!)
            if (ce == oldCe) { assertEquals("step ${steps[k]}: DE must match CE (old)", oldDe, de); rolledBack++ }
            else { assertEquals("step ${steps[k]}: mixed state", newCe, ce); assertEquals(newDe, de); rolledForward++ }
            assertEquals(oldExt, tree(r["ext"]!!))
            assertFalse("leftovers after step ${steps[k]}", Importer.hasLeftovers(r))
            Importer.recover(r) // idempotent
            assertEquals(ce, tree(r["ce"]!!))
        }
        assertEquals("only the pre-marker step rolls back", 1, rolledBack)
        assertTrue(rolledForward >= steps.size - 1)

        // Crash during staging (stream dies midway): data untouched after recovery.
        val (_, r) = oldTarget()
        try { Importer(r).stage(ByteArrayInputStream(tar.copyOf(tar.size / 2)), null); fail() } catch (_: IOException) { }
        Importer.recover(r)
        assertEquals(oldCe, tree(r["ce"]!!))
        assertFalse(Importer.hasLeftovers(r))
    }

    // ------------------------------------------------------------------------------------------------ path safety

    private fun craft(vararg entries: Triple<String, Char, String?>): ByteArray {
        val bos = ByteArrayOutputStream()
        val w = Tar.Writer(bos)
        val ix = Index()
        for ((p, t, v) in entries) when (t) {
            Tar.DIR -> { w.putDir(p, 448, 0); ix.rows += Index.Row().apply { path = if (p.endsWith("/")) p else "$p/"; type = "d" } }
            Tar.SYMLINK -> { w.putSymlink(p, v, 0); ix.rows += Index.Row().apply { path = p; type = "l"; link = v } }
            else -> {
                val b = (v ?: "x").toByteArray()
                w.putFile(p, b.size.toLong(), 384, 0, ByteArrayInputStream(b), null, null)
                ix.rows += Index.Row().apply { path = p; type = "f"; size = b.size.toLong(); sha256 = sha(b) }
            }
        }
        w.putBytes(Index.INDEX_PATH, ix.toJson().toByteArray(), 0)
        w.finish()
        return bos.toByteArray()
    }

    @Test
    fun maliciousArchivesAreRejected() {
        val cases = listOf(
            craft(Triple("ce/", Tar.DIR, null), Triple("ce/../escape", Tar.FILE, "x")),
            craft(Triple("/etc/passwd", Tar.FILE, "x")),
            craft(Triple("zz/x", Tar.FILE, "x")),
            craft(Triple("ce/", Tar.DIR, null), Triple("ce/a", Tar.SYMLINK, "/etc")),
            craft(Triple("ce/", Tar.DIR, null), Triple("ce/a", Tar.SYMLINK, "../../x")),
            craft(Triple("ce/", Tar.DIR, null), Triple("ce/a", Tar.SYMLINK, "sub"), Triple("ce/a/b", Tar.FILE, "x")),
            craft(Triple("ce/", Tar.DIR, null), Triple("ce/.micloner_txn", Tar.FILE, "x")),
            craft(Triple("ce/", Tar.DIR, null), Triple("ce/lib/x.so", Tar.FILE, "x")),
            craft(Triple("ce/", Tar.DIR, null), Triple("ce/./x", Tar.FILE, "x")),
        )
        for ((i, tar) in cases.withIndex()) {
            val base = tmp("mal"); val r = roots(base)
            r["ce"]!!.mkdirs(); File(r["ce"], "keep").writeText("k")
            val outside = base.list()!!.toSet()
            try { Importer(r).stage(ByteArrayInputStream(tar), null); fail("case $i accepted") } catch (e: Exception) {
                assertTrue("case $i: ${e.javaClass}", e is SecurityException || e is IOException)
            }
            Importer.recover(r)
            assertEquals("case $i wrote outside", outside, base.list()!!.toSet())
            assertEquals(mapOf("keep" to "f:" + sha("k".toByteArray())), tree(r["ce"]!!))
            assertFalse(File(base, "escape").exists())
        }
        // A legit relative link inside the root is fine.
        val ok = craft(Triple("ce/", Tar.DIR, null), Triple("ce/files/", Tar.DIR, null), Triple("ce/files/t", Tar.FILE, "x"), Triple("ce/files/cur", Tar.SYMLINK, "t"))
        val base = tmp("okl"); val r = roots(base); r["ce"]!!.mkdirs()
        Importer(r).apply { stage(ByteArrayInputStream(ok), null); commit() }
        assertEquals("l:t", tree(r["ce"]!!)["files/cur"])
    }

    @Test
    fun indexTotalsMustMatch() {
        val ix = Index().apply { rows += Index.Row().apply { path = "ce/a"; type = "f"; size = 3; sha256 = "00" } }
        val bad = ix.toJson().replace("\"count\":1", "\"count\":2")
        try { Index.parse(bad); fail() } catch (_: IllegalArgumentException) { }
        assertEquals(1, Index.parse(ix.toJson()).fileCount())
    }

    // ------------------------------------------------------------------------------------------------ large files

    @Test
    fun largeFileStreamsWithoutOutOfMemory() {
        val src = tmp("big"); val r = roots(src)
        val big = File(r["ce"], "files/big.bin").apply { parentFile.mkdirs() }
        val size = 1_200L * 1024 * 1024 + 12_345 // 1.2 GiB + odd tail, far above the 512 MB test heap
        RandomAccessFile(big, "rw").use { raf ->
            raf.setLength(size)
            raf.seek(size - 4096); raf.write(Random(9).nextBytes(4096))
            raf.seek(500L * 1024 * 1024); raf.write(Random(10).nextBytes(8192))
        }
        r["de"]!!.mkdirs()
        assertTrue(Runtime.getRuntime().maxMemory() < size)
        val file = File(tmp("bigo"), "big.mcdata")
        // Stream helper TAR -> mcdata through a pipe (no in-memory TAR here).
        val pin = java.io.PipedInputStream(1 shl 20)
        val pout = java.io.PipedOutputStream(pin)
        val t = Thread { pout.use { Exporter(r, Exporter.Options()).export(it, null) } }.apply { start() }
        file.outputStream().buffered(1 shl 16).use { o ->
            val w = McDataWriter(o, listOf(pw))
            w.putManifest("{}")
            AppDataTransfer.helperTarToMcData(pin, w)
            w.finish()
        }
        t.join()
        val (_, ix) = file.inputStream().buffered(1 shl 16).use { McDataReader.verify(it, pw) }
        assertEquals(size, ix.byPath()["ce/files/big.bin"]!!.size)
        val expectedSha = big.inputStream().buffered(1 shl 20).use { inp ->
            val md = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 20)
            while (true) { val n = inp.read(b); if (n < 0) break; md.update(b, 0, n) }
            Index.hex(md.digest())
        }
        assertEquals(expectedSha, ix.byPath()["ce/files/big.bin"]!!.sha256)
        big.delete(); file.delete()
    }
}
