package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogTriageTest {
    // Lines from Milad's 1.3.0 report (Xiaomi 22101320G, HyperOS 2).
    private val sample = """
12-06 13:05:49.363  9317  9317 E .milad.micloner: Can't find memory status under: /sys/block/zram0/
12-06 13:05:49.361  9317  9317 W re-initialized>: type=1400 audit(0.0:36171): avc:  denied  { search } for  name="zram0"
12-06 13:05:49.477  9317  9317 W .milad.micloner: type=1400 audit(0.0:36173): avc:  denied  { read } for  name="u:object_r:vendor_displayfeature_prop:s0"
12-06 13:05:54.950  9317  9347 E .milad.micloner: FrameInsert open fail: No such file or directory
12-06 13:05:49.969  9317  9317 I Choreographer: Skipped 51 frames!  The application may be doing too much work on its main thread.
12-06 13:06:01.000  9317  9400 E MiCloner: clone failed: boom
12-06 13:06:01.001  9317  9317 E AndroidRuntime: FATAL EXCEPTION: main
""".trimIndent()

    @Test
    fun hyperOsNoiseIsHiddenAndRealErrorsCounted() {
        val r = LogTriage.filter(sample)
        assertEquals(2, r.errors)
        assertEquals(4, r.noiseHidden)
        assertTrue(r.text.contains("Choreographer"))
        assertTrue(r.text.contains("‼ 12-06 13:06:01.000"))
        assertFalse(r.text.contains("zram"))
        assertFalse(r.text.contains("FrameInsert"))
    }

    // v1.4.0: the 5 "errors" in Milad's 1.3.2 report (2026-12-07 01:57) were all HyperOS framework noise:
    // Xiaomi's ActivityThread.deliverResultsIfNeeded (not in AOSP; seen in unrelated apps on Redmi phones) and
    // LongScreenshotUtils (MIUI screenshot service, logs "inLargeScreen false" at E level).
    @Test
    fun hyperOs132ReportNoise() {
        val log = """
12-07 01:49:28.919 14809 14809 E ActivityThread:  fail in deliverResultsIfNeeded java.lang.NullPointerException: Attempt to invoke virtual method 'java.lang.String android.os.Bundle.getString(java.lang.String)' on a null object reference
12-07 01:49:28.920 14809 14809 E ActivityThread:  fail in deliverResultsIfNeeded java.lang.NullPointerException: Attempt to invoke virtual method 'java.lang.String android.os.Bundle.getString(java.lang.String)' on a null object reference
12-07 01:49:52.593 14809 15116 E LongScreenshotUtils: inLargeScreen false
12-07 01:48:33.729 14809 14853 W .milad.micloner: Monitor::Inflate: Install failed 0x2b51fb8
12-07 01:50:00.000 14809 14809 E MiCloner: real problem
""".trimIndent()
        val r = LogTriage.filter(log)
        assertEquals(1, r.errors)
        assertFalse(r.text.contains("deliverResultsIfNeeded"))
        assertFalse(r.text.contains("LongScreenshotUtils"))
    }
}
