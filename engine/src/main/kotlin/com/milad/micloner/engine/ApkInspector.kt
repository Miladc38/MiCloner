package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.github.difflib.DiffUtils
import com.github.difflib.patch.DeltaType
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import java.io.File
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.util.zip.ZipFile

/**
 * v1.5.0 #83 APK info / signature viewer and #84 manifest viewer + diff, for originals, files and clones.
 *
 * Fields follow APKEditor's `info` command (REAndroid, Apache-2.0: package, versions, SDKs, activities, permissions,
 * signatures) and APK Editor Studio's signature viewer; signatures are verified with apksig (which also tells which
 * schemes are present). The manifest is decoded with ARSCLib and printed as indented XML; the diff uses
 * java-diff-utils (Myers algorithm, Apache-2.0).
 */
object ApkInspector {
    data class Signer(
        val subject: String, val issuer: String, val sha256: String, val sha1: String,
        val notBefore: Long, val notAfter: Long, val keyAlgorithm: String, val keyBits: Int, val serial: String,
    )

    data class Info(
        val packageName: String, val versionName: String?, val versionCode: Long,
        val minSdk: Int?, val targetSdk: Int?, val compileSdk: Int?,
        val debuggable: Boolean, val appComponentFactory: String?,
        val apkCount: Int, val totalBytes: Long, val abis: List<String>, val dexCount: Int, val splitNames: List<String>,
        val activities: Int, val services: Int, val receivers: Int, val providers: Int, val permissions: Int,
        val schemes: List<String>, val verified: Boolean, val problems: List<String>, val signers: List<Signer>,
        /** Mi Cloner helper version baked into a clone (meta-data micloner.stubVer), or null. */
        val miClonerHelper: Int?,
        val nativeLibs: Int,
    )

    private fun hex(b: ByteArray) = b.joinToString(":") { "%02X".format(it) }

    fun signer(c: X509Certificate): Signer {
        val enc = c.encoded
        val key = c.publicKey
        val bits = when (key) {
            is RSAPublicKey -> key.modulus.bitLength()
            is ECPublicKey -> key.params.curve.field.fieldSize
            else -> 0
        }
        return Signer(
            c.subjectX500Principal.name, c.issuerX500Principal.name,
            hex(MessageDigest.getInstance("SHA-256").digest(enc)), hex(MessageDigest.getInstance("SHA-1").digest(enc)),
            c.notBefore.time, c.notAfter.time, key.algorithm, bits, c.serialNumber.toString(16),
        )
    }

    fun inspect(apks: List<File>): Info {
        require(apks.isNotEmpty())
        val base = apks.first()
        val m = SafeApk.load(base)
        var pkg = ""; var vn: String? = null; var vc = 0L; var min: Int? = null; var target: Int? = null; var compile: Int? = null
        var debuggable = false; var factory: String? = null; var helper: Int? = null
        var act = 0; var svc = 0; var rcv = 0; var prv = 0; var perms = 0
        try {
            m.setLoadDefaultFramework(false)
            val man = m.androidManifest ?: throw IllegalArgumentException("no manifest")
            pkg = man.packageName ?: ""
            vn = man.versionName
            vc = (man.versionCode ?: 0).toLong() and 0xffffffffL
            min = man.minSdkVersion; target = man.targetSdkVersion
            compile = runCatching { man.compileSdkVersion }.getOrNull() ?: runCatching { man.platformBuildVersionCode }.getOrNull()
            val app = man.applicationElement
            debuggable = runCatching { man.isDebuggable }.getOrDefault(false)
            factory = app?.searchAttributeByResourceId(ManifestPatcher.ID_APP_COMPONENT_FACTORY)?.valueAsString
            perms = man.usesPermissions?.size ?: 0
            app?.let { a ->
                act = a.listElements("activity").size + a.listElements("activity-alias").size
                svc = a.listElements("service").size; rcv = a.listElements("receiver").size; prv = a.listElements("provider").size
                helper = a.listElements("meta-data").firstOrNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == StubInjector.META_STUB_VERSION }
                    ?.searchAttributeByResourceId(ManifestPatcher.ID_VALUE)?.let { it.valueAsString?.toIntOrNull() ?: it.data }
            }
        } finally { runCatching { m.close() } }

        val abis = java.util.TreeSet<String>(); var dex = 0; var libs = 0
        val splits = ArrayList<String>()
        for ((i, f) in apks.withIndex()) runCatching {
            ZipFile(f).use { z ->
                for (e in z.entries()) {
                    val n = e.name
                    if (n.startsWith("lib/") && n.endsWith(".so")) { n.split('/').getOrNull(1)?.let { abis += it }; libs++ }
                    if (Regex("classes\\d*\\.dex").matches(n)) dex++
                }
            }
            if (i > 0) splits += splitName(f) ?: f.name
        }

        // signatures (apksig; the base decides the signer, every split must match)
        val schemes = ArrayList<String>(); val problems = ArrayList<String>(); val signers = ArrayList<Signer>()
        var verified = true
        for ((i, f) in apks.withIndex()) {
            val r = runCatching { ApkVerifier.Builder(f).build().verify() }.getOrElse { problems += "${f.name}: ${it.message}"; verified = false; null } ?: continue
            if (!r.isVerified) { verified = false; r.errors.take(3).forEach { problems += "${f.name}: $it" } }
            if (i == 0) {
                if (r.isVerifiedUsingV1Scheme) schemes += "v1 (JAR)"
                if (r.isVerifiedUsingV2Scheme) schemes += "v2"
                if (r.isVerifiedUsingV3Scheme) schemes += "v3"
                if (runCatching { r.isVerifiedUsingV31Scheme }.getOrDefault(false)) schemes += "v3.1"
                if (r.isVerifiedUsingV4Scheme) schemes += "v4"
                r.signerCertificates.forEach { signers += signer(it) }
            }
        }
        return Info(pkg, vn, vc, min, target, compile, debuggable, factory, apks.size, apks.sumOf { it.length() }, abis.toList(), dex, splits,
            act, svc, rcv, prv, perms, schemes, verified, problems, signers, helper, libs)
    }

    private fun splitName(f: File): String? = runCatching {
        val m = SafeApk.load(f)
        try { m.setLoadDefaultFramework(false); m.androidManifest?.split } finally { m.close() }
    }.getOrNull()

    // ---- #84 manifest ------------------------------------------------------------------------------------------

    /** The binary AndroidManifest.xml of [apk] as indented XML text (references printed as @0x… / resolved names). */
    fun manifestXml(apk: File): String {
        val m = SafeApk.load(apk)
        try {
            m.setLoadDefaultFramework(false)
            val man = m.androidManifest ?: return ""
            val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
            write(sb, man.manifestElement, 0, true)
            return sb.toString()
        } finally { runCatching { m.close() } }
    }

    private fun attrValue(a: ResXmlAttribute): String {
        val t = a.valueType
        return runCatching {
            when (t) {
                ValueType.STRING -> a.valueAsString ?: ""
                ValueType.BOOLEAN -> a.valueAsBoolean.toString()
                ValueType.DEC -> a.data.toString()
                ValueType.HEX -> "0x" + Integer.toHexString(a.data)
                ValueType.REFERENCE, ValueType.DYNAMIC_REFERENCE -> runCatching { a.decodeValue() }.getOrNull()?.takeIf { it.startsWith("@") } ?: ("@0x" + "%08x".format(a.data))
                ValueType.ATTRIBUTE -> "?0x" + "%08x".format(a.data)
                else -> runCatching { a.decodeValue() }.getOrNull() ?: a.data.toString()
            }
        }.getOrDefault(a.data.toString())
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")

    private fun write(sb: StringBuilder, el: ResXmlElement, depth: Int, root: Boolean) {
        val ind = "    ".repeat(depth)
        sb.append(ind).append('<').append(el.name)
        if (root) sb.append(" xmlns:android=\"http://schemas.android.com/apk/res/android\"")
        val attrs = (0 until el.attributeCount).map { el.getAttributeAt(it) }
        val oneLine = attrs.size <= 1
        for (a in attrs) {
            val n = runCatching { a.getName(true) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: a.name ?: "?"
            val name = if (!n.contains(':') && a.nameId != 0 && (a.nameId ushr 24) == 0x01) "android:$n" else n
            if (oneLine) sb.append(' ') else sb.append('\n').append(ind).append("    ")
            sb.append(name).append("=\"").append(esc(attrValue(a))).append('"')
        }
        val kids = ArrayList<ResXmlElement>()
        val it = el.getElements { true }
        while (it.hasNext()) kids += it.next() as ResXmlElement
        if (kids.isEmpty()) { sb.append(" />\n"); return }
        sb.append(">\n")
        for (k in kids) write(sb, k, depth + 1, false)
        sb.append(ind).append("</").append(el.name).append(">\n")
    }

    enum class Change { SAME, ADDED, REMOVED }
    data class DiffLine(val change: Change, val text: String, val leftNo: Int?, val rightNo: Int?)

    /** Line diff (left = original, right = clone) with every line kept; the UI folds long unchanged runs. */
    fun diff(left: String, right: String): List<DiffLine> {
        val a = left.lines(); val b = right.lines()
        val patch = DiffUtils.diff(a, b)
        val out = ArrayList<DiffLine>()
        var i = 0; var j = 0
        for (d in patch.deltas) {
            while (i < d.source.position) { out += DiffLine(Change.SAME, a[i], i + 1, j + 1); i++; j++ }
            if (d.type == DeltaType.DELETE || d.type == DeltaType.CHANGE) d.source.lines.forEach { out += DiffLine(Change.REMOVED, it, i + 1, null); i++ }
            if (d.type == DeltaType.INSERT || d.type == DeltaType.CHANGE) d.target.lines.forEach { out += DiffLine(Change.ADDED, it, null, j + 1); j++ }
        }
        while (i < a.size) { out += DiffLine(Change.SAME, a[i], i + 1, j + 1); i++; j++ }
        return out
    }
}
