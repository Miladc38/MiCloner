package com.milad.micloner.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.9.6 "Bypass root detection": the RootBeer tree is a target prefix, the common detector names are in the sweep
 * list, and non-dex input is a no-op.
 */
class RootDetectionNeuterTest {
    @Test
    fun rootBeerIsALibPrefix() {
        assertTrue(RootDetectionNeuter.LIB_PREFIXES.any { "Lcom/scottyab/rootbeer/RootBeer;".startsWith(it) })
    }

    @Test
    fun commonDetectorNamesAreSwept() {
        for (n in listOf("isrooted", "isdevicerooted", "isjailbroken", "checkroot", "checksuexists", "detecttestkeys")) {
            assertTrue("$n should be a known detector name", n in RootDetectionNeuter.NAME_HITS)
        }
        // An ordinary app method name is not swept.
        assertFalse("onCreate" in RootDetectionNeuter.NAME_HITS)
        assertFalse("getuser" in RootDetectionNeuter.NAME_HITS)
    }

    @Test
    fun nonDexBytesAreIgnored() {
        assertFalse(RootDetectionNeuter.contains(ByteArray(16)))
        assertNull(RootDetectionNeuter.neuter(ByteArray(16)).bytes)
    }
}
