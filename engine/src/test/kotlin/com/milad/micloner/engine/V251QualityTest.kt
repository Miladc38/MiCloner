package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.5.1 regression tests: SelfUpdate repo/certificate parity and monotonic two-phase batch progress math.
 */
class V251QualityTest {
    @Test
    fun selfUpdatePointsToActiveRepoAndReleaseCert() {
        assertEquals("https://api.github.com/repos/Miladc38/MiCloner/releases/latest", SelfUpdate.API_LATEST)
        assertEquals("https://github.com/Miladc38/MiCloner/releases", SelfUpdate.RELEASES_PAGE)
        assertEquals(
            "8de712eb7214761320b39075f5456d31eaa65c226130074dc1ab0acf14981648",
            SelfUpdate.RELEASE_CERT_SHA256,
        )
    }

    @Test
    fun batchProgressMathIsStrictlyMonotonicAcrossBuildAndInstallPhases() {
        // 3 clones: build all to 0.8 first
        val phase1End = listOf(
            BatchProgressMath.itemOverall(finished = false, builtWaiting = true, installOnly = false, progress = 0.8f),
            BatchProgressMath.itemOverall(finished = false, builtWaiting = true, installOnly = false, progress = 0.8f),
            BatchProgressMath.itemOverall(finished = false, builtWaiting = true, installOnly = false, progress = 0.8f),
        )
        val p1 = BatchProgressMath.overall(phase1End)
        assertEquals(0.8f, p1, 0.0001f)

        // Phase 2 begins installing clone #0 at installOnly progress = 0f -> must NOT drop below 0.8f
        val phase2Start = listOf(
            BatchProgressMath.itemOverall(finished = false, builtWaiting = false, installOnly = true, progress = 0f),
            BatchProgressMath.itemOverall(finished = false, builtWaiting = true, installOnly = false, progress = 0.8f),
            BatchProgressMath.itemOverall(finished = false, builtWaiting = true, installOnly = false, progress = 0.8f),
        )
        val p2Start = BatchProgressMath.overall(phase2Start)
        assertTrue("overall must not go backward ($p2Start < $p1)", p2Start >= p1 - 0.0001f)

        // Halfway through clone #0 install
        val phase2Mid = listOf(
            BatchProgressMath.itemOverall(finished = false, builtWaiting = false, installOnly = true, progress = 0.5f),
            BatchProgressMath.itemOverall(finished = false, builtWaiting = true, installOnly = false, progress = 0.8f),
            BatchProgressMath.itemOverall(finished = false, builtWaiting = true, installOnly = false, progress = 0.8f),
        )
        val p2Mid = BatchProgressMath.overall(phase2Mid)
        assertTrue("overall must advance during install ($p2Mid > $p2Start)", p2Mid > p2Start)

        // All finished -> 1.0f
        val done = listOf(
            BatchProgressMath.itemOverall(finished = true, builtWaiting = false, installOnly = true, progress = 1f),
            BatchProgressMath.itemOverall(finished = true, builtWaiting = false, installOnly = true, progress = 1f),
            BatchProgressMath.itemOverall(finished = true, builtWaiting = false, installOnly = true, progress = 1f),
        )
        assertEquals(1f, BatchProgressMath.overall(done), 0.0001f)
    }

    @Test
    fun batchProgressMathHandlesEmptyList() {
        assertEquals(1f, BatchProgressMath.overall(emptyList()), 0.0001f)
    }
}
