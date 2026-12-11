package com.milad.micloner.engine

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * v1.7.0 robustness (research/15 §fuzz): every parser that reads a user-supplied file gets truncated / corrupted zips,
 * duplicate entries, odd name encodings, path tricks and huge entries. Each call must end within its time limit with a
 * result or an ordinary exception — never an Error (OOM, stack overflow) and never a hang.
 */
class FuzzTest {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val work = File(System.getProperty("java.io.tmpdir"), "mc-fuzz-" + System.nanoTime()).apply { mkdirs() }
    private val pool = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
    private val problems = ArrayList<String>()

    /** Runs [block]; records an Error, an escaped non-Exception throwable or a timeout as a problem. */
    private fun guard(name: String, seconds: Long = 30, block: () -> Unit) {
        val f = pool.submit<Throwable?> { try { block(); null } catch (e: Exception) { null } catch (t: Throwable) { t } }
        try {
            val t = f.get(seconds, TimeUnit.SECONDS)
            if (t != null) problems += "$name: ${t.javaClass.simpleName}: ${t.message}"
        } catch (_: TimeoutException) { f.cancel(true); problems += "$name: no result after ${seconds}s" }
    }

    private fun zip(file: File, entries: List<Pair<String, ByteArray>>, stored: Boolean = false): File {
        ZipOutputStream(file.outputStream()).use { z ->
            for ((n, b) in entries) {
                val e = ZipEntry(n)
                if (stored) { e.method = ZipEntry.STORED; e.size = b.size.toLong(); e.compressedSize = b.size.toLong(); e.crc = CRC32().also { it.update(b) }.value }
                z.putNextEntry(e); z.write(b); z.closeEntry()
            }
        }
        return file
    }

    /** A zip whose central directory names the same entry twice (ZipOutputStream refuses, so it is patched in). */
    private fun duplicateZip(file: File, name: String, a: ByteArray, b: ByteArray): File {
        val tmpName = name.dropLast(1) + "~"
        zip(file, listOf(name to a, tmpName to b), stored = true)
        val bytes = file.readBytes()
        val from = tmpName.toByteArray(); val to = name.toByteArray()
        var i = 0
        while (i <= bytes.size - from.size) {
            if ((from.indices).all { bytes[i + it] == from[it] }) { to.copyInto(bytes, i) }
            i++
        }
        file.writeBytes(bytes)
        return file
    }

    private fun parsers(f: File, tag: String) {
        guard("$tag sniff") { BundleReader.sniff(f) }
        guard("$tag open") { BundleReader.open(f, File(work, "o-$tag-${System.nanoTime()}"), listOf("arm64-v8a"), 34) }
        guard("$tag read") { ApkReader.read(f) }
        guard("$tag inspect") { ApkInspector.inspect(listOf(f)) }
        guard("$tag manifestXml") { ApkInspector.manifestXml(f) }
        guard("$tag compat") { CompatScanner.scan(listOf(f)) }
        guard("$tag version") { AppVersionInfo.readManifest(listOf(f)) }
    }

    @Test
    fun corruptAndTruncatedApks() {
        val orig = sample.readBytes()
        val rnd = Random(1707)
        // truncations at fixed fractions and around the central directory
        for (frac in listOf(0.0, 0.01, 0.1, 0.5, 0.9, 0.99)) {
            val f = File(work, "trunc_$frac.apk"); f.writeBytes(orig.copyOf((orig.size * frac).toInt())); parsers(f, "trunc$frac")
        }
        File(work, "tail.apk").also { it.writeBytes(orig.copyOf(orig.size - 10)); parsers(it, "tail") }
        // random byte flips (headers, data, central directory)
        repeat(24) { k ->
            val b = orig.copyOf()
            repeat(1 + rnd.nextInt(64)) { val i = if (k % 3 == 0) b.size - 1 - rnd.nextInt(minOf(4096, b.size)) else rnd.nextInt(b.size); b[i] = rnd.nextInt(256).toByte() }
            val f = File(work, "flip_$k.apk"); f.writeBytes(b); parsers(f, "flip$k")
        }
        // garbage, empty, non-zip
        File(work, "empty.apk").also { it.writeBytes(ByteArray(0)); parsers(it, "empty") }
        File(work, "garbage.apk").also { it.writeBytes(ByteArray(70_000).also(rnd::nextBytes)); parsers(it, "garbage") }
        File(work, "text.apk").also { it.writeText("PK not really a zip"); parsers(it, "text") }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun oddZipStructures() {
        val orig = sample.readBytes()
        val rnd = Random(7)
        val manifest = java.util.zip.ZipFile(sample).use { z -> z.getInputStream(z.getEntry("AndroidManifest.xml")).readBytes() }
        // duplicate manifest / duplicate split inside a bundle
        parsers(duplicateZip(File(work, "dupman.apk"), "AndroidManifest.xml", manifest, manifest.copyOf(manifest.size / 2)), "dupman")
        parsers(duplicateZip(File(work, "dupsplit.apks"), "base.apk", orig, orig), "dupsplit")
        // names: path traversal, absolute, backslashes, non-ASCII, very long, control characters
        val names = listOf("../../evil.apk", "/abs/base.apk", "a\\b\\base.apk", "بسته/پایه.apk", "x".repeat(4000) + ".apk", "ctl\u0001\u0002.apk", "splits/ .apk")
        for ((i, n) in names.withIndex()) {
            val f = zip(File(work, "names_$i.apks"), listOf(n to orig))
            parsers(f, "name$i")
            File(work, "evil.apk").let { assertTrue("zip slip via $n", !it.exists()) }
        }
        // bundle members that are not APKs / are bundles themselves / are garbage
        parsers(zip(File(work, "nested.apks"), listOf("inner.apk" to zip(File(work, "inner.zip"), listOf("base.apk" to orig)).readBytes())), "nested")
        parsers(zip(File(work, "junk.apks"), listOf("base.apk" to ByteArray(5000).also(rnd::nextBytes), "split_config.en.apk" to ByteArray(10))), "junk")
        parsers(zip(File(work, "onlytoc.apks"), listOf("toc.pb" to ByteArray(300).also(rnd::nextBytes))), "onlytoc")
        // bundletool layout with a random toc.pb
        parsers(zip(File(work, "badtoc.apks"), listOf("toc.pb" to ByteArray(2000).also(rnd::nextBytes), "splits/base-master.apk" to orig, "splits/base-master_2.apk" to orig)), "badtoc")
        // CP437 names (no UTF-8 flag): written raw, read back by Java's ZipFile with a fallback
        val cp = File(work, "cp437.apks")
        ZipOutputStream(cp.outputStream(), charset("IBM437")).use { z -> z.putNextEntry(ZipEntry("bäse.apk")); z.write(orig); z.closeEntry() }
        parsers(cp, "cp437")
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun hugeEntries() {
        // 300 MB of zeros deflates to ~300 KB: a bundle member, a dex and a resource table that inflate huge
        val big = File(work, "big.apks")
        ZipOutputStream(big.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("base.apk")); val zero = ByteArray(1 shl 20); repeat(300) { z.write(zero) }; z.closeEntry()
        }
        parsers(big, "bigmember")
        val bigDex = File(work, "bigdex.apk")
        java.util.zip.ZipFile(sample).use { src ->
            ZipOutputStream(bigDex.outputStream()).use { z ->
                for (e in src.entries()) { if (e.name == "classes.dex" || e.name == "resources.arsc") continue; z.putNextEntry(ZipEntry(e.name)); src.getInputStream(e).copyTo(z); z.closeEntry() }
                for (n in listOf("classes.dex", "resources.arsc")) { z.putNextEntry(ZipEntry(n)); val zero = ByteArray(1 shl 20); repeat(200) { z.write(zero) }; z.closeEntry() }
            }
        }
        parsers(bigDex, "bigdex")
        guard("bigdex clone", 180) { runBlocking { CloneEngine(FixedKeys.shared()).clone(CloneRequest(listOf(bigDex), "com.fuzz.clone"), File(work, "cw")).toList() } }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun containerFormats() {
        val rnd = Random(42)
        guard("toc random") { repeat(2000) { BundleToc.parse(ByteArray(rnd.nextInt(200)).also(rnd::nextBytes)) } }
        // deeply nested length-delimited fields
        guard("toc nested") { val o = ByteArrayOutputStream(); var body = ByteArray(0); repeat(2000) { val n = ByteArrayOutputStream(); n.write(0x0a); var l = body.size; while (l >= 0x80) { n.write((l and 0x7f) or 0x80); l = l ushr 7 }; n.write(l); n.write(body); body = n.toByteArray() }; o.write(body); BundleToc.parse(o.toByteArray()) }
        guard("backup random") { repeat(200) { runCatching { BackupCodec.decode(ByteArray(rnd.nextInt(400)).also(rnd::nextBytes), "pw".toCharArray()) }.exceptionOrNull()?.let { if (it is Error) throw it } } }
        guard("mcdata random", 60) {
            repeat(200) {
                val b = ByteArray(rnd.nextInt(2000)).also(rnd::nextBytes)
                if (it % 4 == 0 && b.size > 8) McData.MAGIC.copyInto(b)
                runCatching { McDataReader(b.inputStream(), KeySource.Password("pw".toCharArray(), 1000)).read { _, _ -> } }.exceptionOrNull()?.let { e -> if (e is Error) throw e }
            }
        }
        // a real backup, then every truncation length bucket and byte flips
        val good = BackupCodec.encode("{\"clones\":[]}", "pw".toCharArray(), pbkdf2Iterations = 1000)
        guard("backup trunc") { for (n in 0 until good.size step maxOf(1, good.size / 64)) runCatching { BackupCodec.decode(good.copyOf(n), "pw".toCharArray()) }.exceptionOrNull()?.let { if (it is Error) throw it } }
        guard("backup flip") { repeat(200) { val b = good.copyOf(); b[rnd.nextInt(b.size)] = rnd.nextInt(256).toByte(); runCatching { BackupCodec.decode(b, "pw".toCharArray()) }.exceptionOrNull()?.let { if (it is Error) throw it } } }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }
}
