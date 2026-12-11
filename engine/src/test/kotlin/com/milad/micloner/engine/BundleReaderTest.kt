package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** v1.3.1 S5: .apks / .xapk / .apkm bundles fabricated from the sample + fake config splits. */
class BundleReaderTest {
    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val work = File("build/bundles").apply { mkdirs() }

    private fun split(name: String): File {
        val out = File(work, "split_$name.apk")
        ApkModule.loadApkFile(sample).use { m ->
            m.setLoadDefaultFramework(false)
            val man = m.androidManifest
            man.setSplit(name, true)
            man.applicationElement.listElements("activity").forEach { it.removeSelf() }
            man.applicationElement.listElements("provider").forEach { it.removeSelf() }
            m.listDexFiles().forEach { m.removeInputSource(it.alias) }
            man.refreshFull()
            m.writeApk(out)
        }
        return out
    }

    private fun zip(name: String, entries: Map<String, ByteArray>): File {
        val f = File(work, name)
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return f
    }

    @Test
    fun apksXapkApkm() {
        val arm = split("config.arm64_v8a").readBytes()
        val x86 = split("config.x86").readBytes()
        val dpi = split("config.xxhdpi").readBytes()
        val base = sample.readBytes()
        val bundles = listOf(
            zip("t.apks", linkedMapOf("split_config.arm64_v8a.apk" to arm, "base.apk" to base, "split_config.x86.apk" to x86, "info.json" to "{}".toByteArray())),
            zip("t.xapk", linkedMapOf("manifest.json" to "{}".toByteArray(), "com.example.hello.apk" to base, "config.xxhdpi.apk" to dpi,
                "config.arm64_v8a.apk" to arm, "Android/obb/com.example.hello/main.1.obb" to ByteArray(10))),
            zip("t.apkm", linkedMapOf("info.json" to "{}".toByteArray(), "base.apk" to base, "split_config.x86.apk" to x86)),
        )
        val abis = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        val r1 = BundleReader.open(bundles[0], File(work, "o1").apply { deleteRecursively() }, abis)
        assertEquals(BundleReader.Kind.BUNDLE, r1.kind)
        assertEquals(false, ApkReader.read(r1.base).isSplit)
        assertEquals(1, r1.splits.size); assertEquals(listOf("config.x86"), r1.skipped)
        val r2 = BundleReader.open(bundles[1], File(work, "o2").apply { deleteRecursively() }, abis)
        assertEquals(2, r2.splits.size); assertTrue(r2.notes.single().startsWith("obb ignored"))
        val r3 = BundleReader.open(bundles[2], File(work, "o3").apply { deleteRecursively() }, abis)
        assertEquals(0, r3.splits.size)
        // plain apk passes through
        assertEquals(BundleReader.Kind.APK, BundleReader.open(sample, File(work, "o4"), abis).kind)
        // encrypted / not-a-zip apkm is refused with a clear reason
        val enc = File(work, "enc.apkm").apply { writeBytes(ByteArray(64) { 7 }) }
        assertNull(BundleReader.sniff(enc))
        val e = runCatching { BundleReader.open(enc, File(work, "o5"), abis) }.exceptionOrNull() as BundleReader.BundleException
        assertEquals("not_zip", e.reason)
        // the opened set clones as base + split in one go
        val dir = File("build/bundle-clone").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val ev = kotlinx.coroutines.runBlocking { CloneEngine(key).clone(CloneRequest(r2.all, "com.example.hello.clone4"), dir).toList() }
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        assertEquals(3, ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.size)
    }
}
