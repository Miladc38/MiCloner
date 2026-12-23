package com.milad.micloner.engine

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Tests for v2.5.3 quality improvements: 6-entry LRU cache in [SourceAnalysis].
 */
class V253QualityTest {
    private fun fakeResult(pkg: String) = SourceAnalysis.Result(
        oldPkg = pkg,
        authorities = emptySet(),
        queries = emptySet(),
        blocking = emptyList(),
        scans = emptyList(),
        classNames = emptySet(),
        bare = 0,
        modernFp = false,
        scanLog = emptyList(),
    )

    @Test
    fun sourceAnalysisLruRetainsRecentAppsAcrossMixedBatchAndEvictsOldest() {
        SourceAnalysis.clear()
        val a = fakeResult("com.a")
        val b = fakeResult("com.b")
        val c = fakeResult("com.c")
        try {
            SourceAnalysis.put("kA", a)
            SourceAnalysis.put("kB", b)
            SourceAnalysis.put("kC", c)
            // Previously a 1-slot cache evicted kA immediately on kB.
            assertSame(a, SourceAnalysis.get("kA"))
            assertSame(b, SourceAnalysis.get("kB"))
            assertSame(c, SourceAnalysis.get("kC"))

            // Touch kA so kB becomes least recently used, then overflow past MAX_ENTRIES (6).
            assertNotNull(SourceAnalysis.get("kA"))
            for (i in 1..4) SourceAnalysis.put("kExtra$i", fakeResult("com.extra$i"))
            assertNull("Least recently used entry kB should be evicted", SourceAnalysis.get("kB"))
            assertNotNull("Recently accessed kA should still be cached", SourceAnalysis.get("kA"))
            assertNotNull("Newest entry kExtra4 should be cached", SourceAnalysis.get("kExtra4"))
        } finally {
            SourceAnalysis.clear()
        }
    }
}
