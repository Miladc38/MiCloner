package com.milad.micloner.engine

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.4.3: the "Version & SDK" card reads only the manifest and always ends in a result or an error. */
class VersionInfoTest {
    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    @Test
    fun manifestOnlyMatchesFullScan() {
        val v = AppVersionInfo.readManifest(listOf(sample))
        val r = CompatScanner.scan(listOf(sample))
        assertEquals(r.versionName, v.versionName)
        assertEquals(r.versionCode.toLong(), v.versionCode)
        assertEquals(r.minSdk, v.minSdk)
        assertEquals(r.targetSdk, v.targetSdk)
        assertEquals(r.installLocation, v.installLocation)
        assertEquals(r.largeHeap, v.largeHeap)
        assertEquals(r.supportsRtl, v.supportsRtl)
        assertEquals(r.extractNativeLibs, v.extractNativeLibs)
        assertEquals(r.hasNativeLibs, v.hasNativeLibs)
        assertTrue(v.exact)
    }

    @Test
    fun readsEditedValuesBack() = runBlocking {
        val dir = File("build/vi-edit").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val ev = CloneEngine(key).clone(CloneRequest(listOf(sample), "com.example.hello.clone7",
            tweaks = ManifestTweaks(versionName = "7.7", versionCode = 777, minSdk = 24, targetSdk = 34, installLocation = 2, largeHeap = true)), dir)
            .toList()
        val out = ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.single()
        val v = AppVersionInfo.readManifest(listOf(out))
        assertEquals("7.7", v.versionName); assertEquals(777L, v.versionCode)
        assertEquals(24, v.minSdk); assertEquals(34, v.targetSdk); assertEquals(2, v.installLocation); assertEquals(true, v.largeHeap)
    }

    @Test
    fun missingApkIsAnErrorNotAHang() {
        // unreadable input → clear error, never a hang
        val err = runCatching { AppVersionInfo.readManifest(listOf(File("build/does-not-exist.apk"))) }.exceptionOrNull()
        assertTrue(err != null)
    }

    @Test
    fun mergePrefersPackageManagerForResolvedValues() {
        val fast = AppVersionInfo("1.0", 10, 26, 34, compileSdk = 35, largeHeap = true)
        val exact = AppVersionInfo(null, 10, 26, 34, compileSdk = null, largeHeap = null, supportsRtl = false, exact = true)
        val m = AppVersionInfo.merge(fast, exact)!!
        assertEquals("1.0", m.versionName); assertEquals(35, m.compileSdk)
        assertNull(m.largeHeap); assertEquals(false, m.supportsRtl); assertTrue(m.exact)
        assertEquals(fast, AppVersionInfo.merge(fast, null))
    }

    @Test
    fun fastValuesShowFirstThenExact() = runBlocking {
        val fast = AppVersionInfo("pm", 5, 26, 33)
        val states = VersionInfoLoader.load(listOf(sample), { fast }).toList()
        assertEquals(VersionState.Loading, states[0])
        assertEquals(VersionState.Ready(fast, refining = true), states[1])
        val last = states.last() as VersionState.Ready
        assertTrue(!last.refining && last.info.exact)
        assertEquals("pm", last.info.versionName)
    }

    @Test
    fun hangingReaderTimesOutWithError() = runBlocking {
        val t0 = System.nanoTime()
        val states = VersionInfoLoader.load(listOf(sample), { null }, timeoutMs = 300) { Thread.sleep(10_000); error("unreachable") }.toList()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("took $ms ms", ms < 3_000)
        assertTrue(states.last() is VersionState.Failed)
    }

    @Test
    fun hangingReaderKeepsFastValues() = runBlocking {
        val fast = AppVersionInfo("pm", 5, 26, 33)
        val states = VersionInfoLoader.load(listOf(sample), { fast }, timeoutMs = 300) { Thread.sleep(10_000); error("unreachable") }.toList()
        assertEquals(VersionState.Ready(fast, refining = false), states.last())
    }

    @Test
    fun readerErrorEndsInFailedNotSpinner() = runBlocking {
        val states = VersionInfoLoader.load(listOf(sample), { throw RuntimeException("pm") }) { throw OutOfMemoryError("big dex") }.toList()
        val last = states.last()
        assertTrue(last is VersionState.Failed && last.reason.contains("big dex"))
    }

    /** Optional: REAL_APK=/path/base.apk — prints manifest-only vs full-scan time. */
    @Test
    fun timingOnRealApk() {
        val f = System.getenv("REAL_APK")?.let(::File)?.takeIf { it.isFile } ?: return
        repeat(2) { AppVersionInfo.readManifest(listOf(f)); CompatScanner.scan(listOf(f)) } // warm up
        val t0 = System.nanoTime(); AppVersionInfo.readManifest(listOf(f)); val a = (System.nanoTime() - t0) / 1_000_000
        val t1 = System.nanoTime(); CompatScanner.scan(listOf(f)); val b = (System.nanoTime() - t1) / 1_000_000
        println("VersionInfoTest timing ${f.name} (${f.length() / 1024} KB): manifest-only $a ms, full compat scan $b ms")
        assertTrue(a < b)
    }
}
