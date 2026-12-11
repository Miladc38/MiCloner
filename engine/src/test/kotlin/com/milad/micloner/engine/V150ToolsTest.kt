package com.milad.micloner.engine

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.5.0: #40 tracker components, #42 App Ops parser, #83 APK info, #84 manifest text + diff. */
class V150ToolsTest {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    @Test
    fun trackerComponents() {
        val comps = listOf(
            "com.example.MainActivity",
            "com.google.android.gms.measurement.AppMeasurementReceiver",
            "com.google.android.gms.measurement.AppMeasurementService",
            "com.google.android.gms.ads.AdActivity",
            "com.google.android.gms.ads.MobileAdsInitProvider",   // never (SDK start-up)
            "com.google.firebase.messaging.FirebaseMessagingService", // never (push)
            "com.google.firebase.provider.FirebaseInitProvider",  // never
            "androidx.work.impl.WorkManagerInitializer",          // never
            "com.appsflyer.SingleInstallBroadcastReceiver",
            "com.facebook.FacebookActivity",                      // never (login)
            "com.facebook.ads.AudienceNetworkActivity",
            "io.sentry.android.core.SentryInitProvider",
        )
        val hits = TrackerComponents.find(comps)
        assertEquals(listOf(
            "com.google.android.gms.measurement.AppMeasurementReceiver", "com.google.android.gms.measurement.AppMeasurementService",
            "com.google.android.gms.ads.AdActivity", "com.appsflyer.SingleInstallBroadcastReceiver",
            "com.facebook.ads.AudienceNetworkActivity", "io.sentry.android.core.SentryInitProvider",
        ), hits.map { it.component })
        assertEquals("Firebase Analytics", hits.first().tracker)
        assertTrue(TrackerComponents.isNeverDisabled("com.google.firebase.messaging.FirebaseMessagingService"))
        assertNull(TrackerComponents.trackerOf("com.example.licensing.LicenseChecker"))
    }

    @Test
    fun appOpsParser() {
        val now = 1_000_000_000_000L
        val out = """
            Uid mode: COARSE_LOCATION: foreground
            CAMERA: allow; time=+2h3m4s5ms ago; duration=+12s30ms
            RECORD_AUDIO: allow; time=+5s ago (running)
            COARSE_LOCATION: allow; time=+1d ago
            READ_CLIPBOARD: ignore; rejectTime=+30m ago
            WAKE_LOCK: allow; time=+1m ago; duration=+1s
            READ_CONTACTS: allow
            No operations.
        """.trimIndent()
        val e = AppOpsHistory.parse(out, now).associateBy { it.op }
        assertEquals(now - (2 * 3600_000L + 3 * 60_000L + 4_000L + 5), e["CAMERA"]!!.lastAccess)
        assertEquals(12_030L, e["CAMERA"]!!.durationMs)
        assertTrue(e["RECORD_AUDIO"]!!.running)
        assertEquals("allow", e["COARSE_LOCATION"]!!.mode)
        assertEquals(now - 86_400_000L, e["COARSE_LOCATION"]!!.lastAccess)
        assertEquals(now - 30 * 60_000L, e["READ_CLIPBOARD"]!!.lastReject)
        assertNull(e["READ_CONTACTS"]!!.lastAccess)
        val tl = AppOpsHistory.timeline(e.values.toList())
        assertEquals(listOf("RECORD_AUDIO", "READ_CLIPBOARD", "CAMERA", "COARSE_LOCATION"), tl.map { it.op })
        assertEquals(5, AppOpsHistory.timeline(e.values.toList(), includeOther = true).size)
        assertEquals(0L, AppOpsHistory.duration("0"))
        assertEquals(61_001L, AppOpsHistory.duration("+1m1s1ms"))
        assertEquals(3 * 60_000L, AppOpsHistory.duration("+3m"))
        assertNull(AppOpsHistory.duration("soon"))
    }

    @Test
    fun apkInfoAndManifestDiff() = runBlocking {
        val i = ApkInspector.inspect(listOf(sample))
        assertEquals("com.example.hello", i.packageName)
        assertTrue(i.verified); assertTrue(i.schemes.isNotEmpty()); assertTrue(i.signers.isNotEmpty())
        assertEquals(95, i.signers.first().sha256.length) // 32 bytes as AA:BB:…
        assertTrue(i.dexCount >= 1)
        assertNull(i.miClonerHelper)
        val origXml = ApkInspector.manifestXml(sample)
        assertTrue(origXml.contains("<manifest") && origXml.contains("package=\"com.example.hello\"") && origXml.contains("android:name="))

        // clone it with the helper and compare
        val d = File("build/v150-tools").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(d, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val stub = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")
        val ev = CloneEngine(key).clone(CloneRequest(listOf(sample), "com.example.hello.clone6", label = "Hello Two",
            dataStub = DataStubSpec(stub.readBytes(), "com.milad.micloner", "ab".repeat(32), 4)), d).toList()
        val apk = ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.single()
        val ci = ApkInspector.inspect(listOf(apk))
        assertEquals("com.example.hello.clone6", ci.packageName)
        assertEquals(4, ci.miClonerHelper)
        assertNotNull(ci.appComponentFactory)
        assertFalse(ci.signers.first().sha256 == i.signers.first().sha256)
        val cloneXml = ApkInspector.manifestXml(apk)
        val diff = ApkInspector.diff(origXml, cloneXml)
        assertTrue(diff.any { it.change == ApkInspector.Change.ADDED && it.text.contains("com.example.hello.clone6") })
        assertTrue(diff.any { it.change == ApkInspector.Change.REMOVED && it.text.contains("package=\"com.example.hello\"") })
        assertTrue(diff.any { it.change == ApkInspector.Change.ADDED && it.text.contains(StubInjector.FACTORY) })
        // the diff reproduces both sides
        assertEquals(origXml.lines(), diff.filter { it.change != ApkInspector.Change.ADDED }.map { it.text })
        assertEquals(cloneXml.lines(), diff.filter { it.change != ApkInspector.Change.REMOVED }.map { it.text })
    }
}
