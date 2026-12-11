package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import java.io.File
import java.util.Base64

/**
 * v1.8.0 "Bypass signature check": read the ORIGINAL signing certificate(s) from the source APK (before Mi Cloner
 * re-signs it). The DER bytes are baked into the clone's helper ([StubInjector] stub.properties `sig.orig`) and
 * handed back to the app at runtime by `com.milad.micloner.stub.SigKill`.
 *
 * v1.8.1: apksig's verifier rejects an APK when the checked platform range starts below the scheme it was signed with
 * (a v2/v3-only app, minSdk 24/28, fails if checked from API 1), which made the whole feature silently skip. We now
 * check from the app's own minSdk and fall back across a few floors, and we accept the signer certificates even when
 * full verification does not pass (we only need the certificate bytes, not a trust decision). Every source APK of the
 * set is tried, so a split set still yields the base's signer.
 */
object OriginalSignature {

    /** Base64 DER of every signer certificate found across [apks], joined by ';'. Null if none could be read. */
    fun derBase64(apks: List<File>): String? {
        for (f in apks) {
            val certs = certificates(f)
            if (certs.isNotEmpty()) return certs.joinToString(";") { Base64.getEncoder().encodeToString(it) }
        }
        return null
    }

    fun derBase64(apk: File): String? = derBase64(listOf(apk))

    /** DER bytes of each signer certificate of [apk]. Tries the app's minSdk first, then a few floors. Empty on failure. */
    fun certificates(apk: File): List<ByteArray> {
        val min = minSdkOf(apk)
        for (floor in listOf(min, 24, 21, 1).distinct()) {
            val certs = runCatching {
                ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(floor.coerceAtLeast(1)).build().verify().signerCertificates
            }.getOrNull()
            if (!certs.isNullOrEmpty()) return certs.map { it.encoded }
        }
        return emptyList()
    }

    private fun minSdkOf(apk: File): Int = runCatching {
        SafeApk.load(apk).use { m -> m.setLoadDefaultFramework(false); m.androidManifest?.minSdkVersion ?: 1 }
    }.getOrDefault(1)
}
