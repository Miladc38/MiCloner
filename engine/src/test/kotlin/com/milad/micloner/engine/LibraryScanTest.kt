package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.4.0 #8 tracker / library scan (read-only; our own signature list, not Exodus data). */
class LibraryScanTest {
    @Test
    fun findsTrackersAndLibrariesAndTheirComponents() {
        val dex = ("dex\n035\u0000 junk Lcom/appsflyer/AppsFlyerLib; Lokhttp3/OkHttpClient; Lio/flutter/embedding/engine/FlutterEngine; " +
            "Lcom/google/firebase/analytics/FirebaseAnalytics;").toByteArray(Charsets.US_ASCII)
        val comps = listOf("com.appsflyer.SingleInstallBroadcastReceiver", "com.example.MainActivity",
            "com.google.firebase.analytics.connector.internal.AnalyticsConnectorRegistrar")
        val r = LibraryScan.scan(listOf(dex), comps)
        val names = r.associateBy { it.name }
        assertTrue(names.getValue("AppsFlyer").tracker)
        assertEquals(listOf("com.appsflyer.SingleInstallBroadcastReceiver"), names.getValue("AppsFlyer").components)
        assertTrue(names.getValue("Firebase Analytics").tracker)
        assertEquals(1, names.getValue("Firebase Analytics").components.size)
        assertFalse(names.getValue("OkHttp").tracker)
        assertFalse(names.getValue("Flutter").tracker)
        assertFalse("Adjust" in names)
        // trackers first
        assertTrue(r.first().tracker)
    }
}
