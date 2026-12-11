package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.milad.micloner.stub.Json
import java.io.File
import java.net.URI
import java.security.MessageDigest

/**
 * v1.4.0 self-update from GitHub releases (https://api.github.com/repos/Miladx75/MiCloner/releases/latest).
 * Pure logic here (testable on the JVM); the HTTP + install side lives in the app (core/update/SelfUpdater).
 * A downloaded APK is installed only when its signer is Mi Cloner's release certificate.
 */
object SelfUpdate {
    const val API_LATEST = "https://api.github.com/repos/Miladx75/MiCloner/releases/latest"
    const val RELEASES_PAGE = "https://github.com/Miladx75/MiCloner/releases"
    /** Mi Cloner's release certificate (keystore/micloner-release.p12). */
    const val RELEASE_CERT_SHA256 = "12d350eaabfcfce05781e2bda09ee5d9950d2cdf785f2388db6c321fb47baa8b"
    private val ALLOWED_HOSTS = setOf("github.com", "api.github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    data class Release(val tag: String, val version: String, val name: String, val notes: String, val htmlUrl: String?,
                       val apkName: String?, val apkUrl: String?, val apkSize: Long, val publishedAt: String?)

    private fun parts(v: String): List<Int>? {
        val t = v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        if (t.isEmpty()) return null
        return t.split('.').map { it.toIntOrNull() ?: return null }
    }

    /** true when [remote] (tag like "v1.4.1") is a higher version than [local] ("1.4.0"). Unparseable → false. */
    fun isNewer(remote: String, local: String): Boolean {
        val a = parts(remote) ?: return false
        val b = parts(local) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun allowedUrl(url: String): Boolean = runCatching {
        val u = URI(url)
        u.scheme == "https" && u.host != null && (u.host in ALLOWED_HOSTS || u.host.endsWith(".githubusercontent.com"))
    }.getOrDefault(false)

    /** Parses /releases/latest. Drafts and prereleases are ignored (null). */
    fun parseRelease(json: String): Release? = runCatching {
        val o = Json.obj(Json.parse(json))
        if (o["draft"] == true || o["prerelease"] == true) return null
        val tag = Json.str(o, "tag_name") ?: return null
        val assets = (o["assets"] as? List<*>).orEmpty().map { Json.obj(it) }
        val apk = assets.filter { (Json.str(it, "name") ?: "").endsWith(".apk", ignoreCase = true) }
            .sortedByDescending { (Json.str(it, "name") ?: "").contains("MiCloner", ignoreCase = true) }.firstOrNull()
        Release(
            tag = tag, version = tag.removePrefix("v").removePrefix("V"), name = Json.str(o, "name") ?: tag,
            notes = Json.str(o, "body") ?: "", htmlUrl = Json.str(o, "html_url"),
            apkName = apk?.let { Json.str(it, "name") }, apkUrl = apk?.let { Json.str(it, "browser_download_url") }?.takeIf { allowedUrl(it) },
            apkSize = (apk?.get("size") as? Number)?.toLong() ?: 0L, publishedAt = Json.str(o, "published_at"),
        )
    }.getOrNull()

    /** SHA-256 of the (single) signer certificate, lower-case hex; null when the APK does not verify. */
    fun signerSha256(apk: File): String? = runCatching {
        val r = ApkVerifier.Builder(apk).build().verify()
        if (!r.isVerified) return null
        val certs = r.signerCertificates
        if (certs.size != 1) return null
        MessageDigest.getInstance("SHA-256").digest(certs[0].encoded).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun isOfficial(apk: File): Boolean = signerSha256(apk) == RELEASE_CERT_SHA256
}
