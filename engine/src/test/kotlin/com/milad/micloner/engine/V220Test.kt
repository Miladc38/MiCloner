package com.milad.micloner.engine

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException

/** v2.2.0: heavy-app progress, source-set checks, free-space preflight, error kinds, cleanup on failure. */
class V220Test {

    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    private fun info(pkg: String, split: String? = null) =
        ApkInfo(pkg, null, 1, "1", 21, 34, emptyList(), isSplit = split != null, splitName = split)

    // ---- ProgressPlan ----------------------------------------------------------------------------------------

    @Test
    fun slotsFollowApkSizes() {
        val mb = 1024L * 1024
        val slots = ProgressPlan.slots(listOf(400 * mb, 30 * 1024L, 30 * 1024L, 2 * mb))
        assertEquals(4, slots.size)
        assertEquals(ProgressPlan.PLAN_END, slots.first().start, 1e-6f)
        assertEquals(ProgressPlan.APKS_END, slots.last().end, 1e-5f)
        // contiguous, increasing
        for (k in 1 until slots.size) assertEquals(slots[k - 1].end, slots[k].start, 1e-5f)
        // the 400 MB base gets nearly all of it; a 30 KB split still gets a visible floor share
        assertTrue("base share ${slots[0].share}", slots[0].share > 0.75f)
        assertTrue("tiny split share ${slots[1].share}", slots[1].share >= 0.005f)
    }

    @Test
    fun slotsEqualForEqualSizesAndEdgeCases() {
        val s = ProgressPlan.slots(listOf(10L, 10L, 10L))
        assertEquals(s[0].share, s[1].share, 1e-6f)
        assertEquals(s[1].share, s[2].share, 1e-5f)
        assertTrue(ProgressPlan.slots(emptyList()).isEmpty())
        val zero = ProgressPlan.slots(listOf(0L, 0L))
        assertEquals(ProgressPlan.APKS_END, zero.last().end, 1e-5f)
        assertTrue(zero.all { it.share > 0f })
        val one = ProgressPlan.slots(listOf(5L)).single()
        assertEquals(ProgressPlan.APKS_END - ProgressPlan.PLAN_END, one.share, 1e-6f)
    }

    @Test
    fun stagesAreOrderedInsideASlot() {
        val slot = ProgressPlan.Slot(0.1f, 0.5f)
        val order = listOf(CloneStage.MANIFEST, CloneStage.RESOURCES, CloneStage.CODE, CloneStage.NATIVE, CloneStage.WRITE, CloneStage.SIGN)
        for (k in 1 until order.size) {
            assertTrue(slot.at(order[k]) > slot.at(order[k - 1]))
            assertEquals(slot.until(order[k - 1]), slot.at(order[k]), 1e-6f)
        }
        assertEquals(slot.end, slot.until(CloneStage.SIGN), 1e-6f)
        // write + sign read every byte: together they are most of an APK's slice
        assertTrue(ProgressPlan.stageEnd(CloneStage.SIGN) - ProgressPlan.stageStart(CloneStage.WRITE) >= 0.6f)
    }

    @Test
    fun creepMovesForwardButNeverReachesTheStageEnd() {
        // 40 % in 20 s; the current stage runs to 70 %
        val p = 0.4f; val until = 0.7f
        assertEquals(p, ProgressPlan.creep(p, until, 0L, 20_000L), 0f)
        var last = p
        for (t in listOf(500L, 2_000L, 8_000L, 30_000L, 600_000L)) {
            val c = ProgressPlan.creep(p, until, t, 20_000L)
            assertTrue("creep went back at $t: $c < $last", c >= last)
            assertTrue("creep reached the stage end at $t: $c", c < until)
            last = c
        }
        assertTrue("barely moved: $last", last > p + 0.25f)
        // no stage span (or a stale update past it): stays put
        assertEquals(0.5f, ProgressPlan.creep(0.5f, 0.5f, 10_000L, 1_000L), 0f)
        assertEquals(0.5f, ProgressPlan.creep(0.5f, 0.3f, 10_000L, 1_000L), 0f)
        // no pace yet: still moves (assumes about a minute)
        assertTrue(ProgressPlan.creep(0.01f, 0.1f, 5_000L, 100L) > 0.01f)
    }

    @Test
    fun etaOnlyOnceThereIsAPace() {
        assertEquals(null, ProgressPlan.etaMs(0.5f, 1_000L))
        assertEquals(null, ProgressPlan.etaMs(0.02f, 60_000L))
        assertEquals(null, ProgressPlan.etaMs(1f, 60_000L))
        assertEquals(30_000L, ProgressPlan.etaMs(0.5f, 30_000L))
        assertEquals(90_000L, ProgressPlan.etaMs(0.25f, 30_000L))
    }

    // ---- SourceSet -------------------------------------------------------------------------------------------

    @Test
    fun orderPutsBaseFirstAndReadsEachApkOnce() {
        val files = (0 until 8).map { File("/x/$it.apk") }
        val reads = HashMap<File, Int>()
        val infos = files.mapIndexed { k, f -> f to if (k == 5) info("com.a") else info("com.a", "config.s$k") }.toMap()
        val out = SourceSet.order(files) { f -> reads.merge(f, 1, Int::plus); infos.getValue(f) }
        assertEquals(files[5], out.first())
        assertEquals(files.filterIndexed { k, _ -> k != 5 }, out.drop(1))
        assertTrue("each APK read once: $reads", reads.values.all { it == 1 })
        assertEquals(files.size, reads.size)
    }

    @Test
    fun orderKeepsUnreadableFilesAsBefore() {
        val base = File("/x/base.apk"); val broken = File("/x/broken.apk")
        val out = SourceSet.order(listOf(broken, base)) { f -> if (f == broken) throw IOException("bad zip") else info("com.a") }
        assertEquals(listOf(base, broken), out)
        // a single file is passed through untouched (no read at all)
        assertEquals(listOf(broken), SourceSet.order(listOf(broken)) { fail("read"); info("x") })
    }

    @Test
    fun orderRejectsBrokenSets() {
        fun expectBad(msgPart: String, files: List<File>, infos: Map<File, ApkInfo>) {
            try {
                SourceSet.order(files) { infos.getValue(it) }
                fail("expected BAD_INPUT ($msgPart)")
            } catch (e: CloneException) {
                assertEquals(CloneException.Kind.BAD_INPUT, e.kind)
                assertTrue(e.message!!, e.message!!.contains(msgPart))
            }
        }
        val a = File("/x/a.apk"); val b = File("/x/b.apk"); val c = File("/x/c.apk")
        expectBad("2 base APKs", listOf(a, b), mapOf(a to info("com.a"), b to info("com.a")))
        expectBad("belongs to com.other", listOf(a, b), mapOf(a to info("com.a"), b to info("com.other", "config.xx")))
        expectBad("twice", listOf(a, b, c), mapOf(a to info("com.a"), b to info("com.a", "config.en"), c to info("com.a", "config.en")))
        expectBad("base APK is missing", listOf(b, c), mapOf(b to info("com.a", "config.en"), c to info("com.a", "config.fa")))
    }

    // ---- Preflight -------------------------------------------------------------------------------------------

    @Test
    fun preflightNeedsOutputsPlusLargestTempPlusMargin() {
        val sizes = listOf(300L, 100L, 50L)
        assertEquals(450L + 300L + Preflight.MARGIN, Preflight.engineBytes(sizes))
        assertEquals(450L + 450L + Preflight.MARGIN, Preflight.buildAndInstallBytes(sizes))
        // one big APK: signed output + (unsigned temp, later the install copy)
        assertEquals(2_000L + Preflight.MARGIN, Preflight.buildAndInstallBytes(listOf(1_000L)))
        assertEquals(Preflight.MARGIN, Preflight.engineBytes(emptyList()))
        Preflight.check(100, 100)   // exactly enough
        Preflight.check(100, 0)     // unknown free space never blocks
        Preflight.check(100, -1)
        try {
            Preflight.check(500L * 1024 * 1024, 120L * 1024 * 1024)
            fail("expected STORAGE")
        } catch (e: CloneException) {
            assertEquals(CloneException.Kind.STORAGE, e.kind)
            assertEquals(500L * 1024 * 1024, e.needBytes)
            assertEquals(120L * 1024 * 1024, e.freeBytes)
            assertTrue(e.message!!, e.message!!.contains("500 MB") && e.message!!.contains("120 MB"))
        }
    }

    // ---- CloneErrors -----------------------------------------------------------------------------------------

    @Test
    fun errorsAreClassifiedByWhatTheUserCanDo() {
        val enospc = IOException("write failed: ENOSPC (No space left on device)")
        assertEquals(CloneException.Kind.STORAGE, CloneErrors.classify(enospc).kind)
        // wrapped deep inside the engine's own exception
        val wrapped = CloneException(CloneException.Kind.IO, "Writing base.apk failed", RuntimeException("x", enospc))
        assertEquals(CloneException.Kind.STORAGE, CloneErrors.classify(wrapped).kind)
        assertEquals(CloneException.Kind.MEMORY, CloneErrors.classify(OutOfMemoryError("Java heap space")).kind)
        assertEquals(CloneException.Kind.MEMORY, CloneErrors.classify(CloneException(CloneException.Kind.PARSE, "p", OutOfMemoryError())).kind)
        val sign = CloneException(CloneException.Kind.SIGN, "Signing failed")
        assertSame(sign, CloneErrors.classify(sign))
        val bad = CloneException(CloneException.Kind.BAD_INPUT, "bad", IOException("No space left on device"))
        assertSame(bad, CloneErrors.classify(bad))
        assertEquals(CloneException.Kind.PATCH, CloneErrors.classify(IllegalStateException("boom")).kind)
        assertFalse(CloneErrors.isNoSpace(IOException("Permission denied")))
    }

    // ---- Engine ----------------------------------------------------------------------------------------------

    @Test
    fun progressIsMonotonicWithStagesAndBytes() = runBlocking {
        assertTrue("sample apk missing: $sample", sample.isFile)
        val work = File("build/test-v220-progress").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val req = CloneRequest(sourceApks = listOf(sample), newPackage = "com.example.hello.clone22")
        val events = CloneEngine(key).clone(req, File(work, "w")).toList()
        events.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        val ps = events.filterIsInstance<CloneEvent.Progress>()
        for (k in 1 until ps.size) assertTrue("progress went back: ${ps[k - 1]} → ${ps[k]}", ps[k].fraction >= ps[k - 1].fraction)
        for (p in ps) assertTrue("until < fraction: $p", p.until >= p.fraction - 1e-6f)
        val stages = ps.mapNotNull { it.stage }.toSet()
        for (st in CloneStage.values()) assertTrue("stage $st never reported: $stages", st in stages)
        assertTrue(ps.all { it.bytesTotal == sample.length() })
        assertEquals(1f, ps.last().fraction, 0f)
        assertTrue(ps.filter { it.stage == CloneStage.WRITE }.all { it.apk == 1 && it.apkCount == 1 })
    }

    @Test
    fun notEnoughSpaceFailsCleanlyBeforeWriting() = runBlocking {
        val work = File("build/test-v220-space").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val out = File(work, "w").apply { mkdirs() }
        val req = CloneRequest(sourceApks = listOf(sample), newPackage = "com.example.hello.clone23", freeBytes = { 1024L * 1024 })
        val events = CloneEngine(key).clone(req, out).toList()
        val failed = events.filterIsInstance<CloneEvent.Failed>().single()
        assertEquals(CloneException.Kind.STORAGE, failed.error.kind)
        assertTrue(failed.error.needBytes > failed.error.freeBytes)
        assertTrue(events.none { it is CloneEvent.Finished })
        assertTrue("nothing written: ${out.list()?.toList()}", out.list().isNullOrEmpty())
    }

    @Test
    fun failedBuildLeavesNoHalfWrittenOutput() = runBlocking {
        val work = File("build/test-v220-cleanup").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val out = File(work, "w").apply { mkdirs() }
        // the marker producer runs inside the patch pass (after the output dir exists) and fails there
        val req = CloneRequest(
            sourceApks = listOf(sample), newPackage = "com.example.hello.clone24",
            markerId = "abc", markerJson = { throw IllegalStateException("marker boom") },
        )
        val events = CloneEngine(key).clone(req, out).toList()
        val failed = events.filterIsInstance<CloneEvent.Failed>().singleOrNull()
        assertNotNull("expected a failure, got $events", failed)
        // it failed inside the patch pass, i.e. after the output dir had been created
        assertTrue(generateSequence<Throwable>(failed!!.error) { it.cause }.any { it.message.orEmpty().contains("marker boom") })
        assertTrue(events.filterIsInstance<CloneEvent.Progress>().any { it.stage == CloneStage.MANIFEST })
        assertFalse("output dir left behind", File(out, "com.example.hello.clone24").exists())
        assertFalse("plan dir left behind", File(out, "plan-com.example.hello.clone24").exists())
    }

    @Test
    fun twoCopiesOfTheSameApkAreRejectedUpFront() = runBlocking {
        val work = File("build/test-v220-twobase").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val copy = File(work, "copy.apk").also { sample.copyTo(it, overwrite = true) }
        val req = CloneRequest(sourceApks = listOf(sample, copy), newPackage = "com.example.hello.clone25")
        val failed = CloneEngine(key).clone(req, File(work, "w")).toList().filterIsInstance<CloneEvent.Failed>().single()
        assertEquals(CloneException.Kind.BAD_INPUT, failed.error.kind)
        assertTrue(failed.error.message!!, failed.error.message!!.contains("base APKs"))
    }
}
