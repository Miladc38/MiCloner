package com.milad.micloner.engine

import com.milad.micloner.stub.Json
import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.value.ValueType
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * v1.3.2 (research/10): every clone describes itself, so Mi Cloner can always find and fully manage the clones it
 * made — after "Clear data", an uninstall/reinstall, a restore to a new install or a lost database.
 *
 *  - manifest `<meta-data android:name="com.milad.micloner.CLONE" android:value="<cloneId>">` (+ `…CLONE_VER`):
 *    found with one `getInstalledApplications(GET_META_DATA)` call, no APK parsing;
 *  - `assets/micloner/clone.json` ([CloneManifest]): everything needed to rebuild the editor state (the app's
 *    CloneRecord as an opaque object + ids, key fingerprint, group). Never secrets: no keys, no PIN, no passwords.
 */
object CloneMarker {
    const val META_ID = "com.milad.micloner.CLONE"
    const val META_VER = "com.milad.micloner.CLONE_VER"
    const val ASSET = "assets/micloner/clone.json"
    /** The clone's edited launcher icon (192 px PNG) when it has a custom one — restores the editor exactly. */
    const val ICON_ASSET = "assets/micloner/icon.png"
    /** Bumped when clone.json changes shape (readers ignore unknown keys). */
    const val VERSION = 1

    /** Writes the marker into the base APK's manifest + assets (replacing any marker of a clone-of-a-clone). */
    fun apply(module: ApkModule, manifest: AndroidManifestBlock, cloneId: String, json: String, iconPng: ByteArray? = null) {
        val app = manifest.orCreateApplicationElement
        app.listElements("meta-data").filter {
            val n = it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.takeIf { a -> a.valueType == ValueType.STRING }?.valueAsString
            n == META_ID || n == META_VER
        }.forEach { it.removeSelf() }
        fun meta(name: String, value: String) {
            val m = app.newElement("meta-data")
            m.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(name)
            m.getOrCreateAndroidAttribute("value", StubInjector.ID_VALUE).setValueAsString(value)
        }
        meta(META_ID, cloneId)
        meta(META_VER, VERSION.toString())
        if (module.zipEntryMap.contains(ASSET)) module.removeInputSource(ASSET)
        module.add(ByteInputSource(json.toByteArray(Charsets.UTF_8), ASSET))
        if (module.zipEntryMap.contains(ICON_ASSET)) module.removeInputSource(ICON_ASSET)
        if (iconPng != null) module.add(ByteInputSource(iconPng, ICON_ASSET))
    }

    fun readIcon(apk: File): ByteArray? = runCatching {
        ZipFile(apk).use { z -> z.getEntry(ICON_ASSET)?.takeIf { it.size in 1..(2L * 1024 * 1024) }?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
    }.getOrNull()

    /** clone.json of an APK file (installed clones: ApplicationInfo.publicSourceDir is world-readable). */
    fun read(apk: File): CloneManifest? = runCatching {
        ZipFile(apk).use { z ->
            val e = z.getEntry(ASSET) ?: return null
            if (e.size > 4L * 1024 * 1024) return null
            CloneManifest.fromJson(z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) })
        }
    }.getOrNull()

    fun hasEntry(apk: File, name: String): Boolean = runCatching { ZipFile(apk).use { it.getEntry(name) != null } }.getOrDefault(false)

    fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Lower-case hex without ':' (what [CloneManifest.keySha256] stores). */
    fun normFp(fp: String?): String? = fp?.replace(":", "")?.lowercase()?.takeIf { it.length == 64 }
}

/**
 * The self-description stored in each clone (`assets/micloner/clone.json`).
 * [record] = the app module's CloneRecord JSON (opaque here, device-local paths removed);
 * [group] = {id,name,color} of its colour group so groups come back without any other backup.
 */
data class CloneManifest(
    val cloneId: String,
    val clonePackage: String,
    val sourcePackage: String,
    val label: String,
    val engineVersion: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** SHA-256 of the signing certificate (hex, lower case). */
    val keySha256: String?,
    /** Own-key id (null = Mi Cloner's shared key) and how the key can be re-created: "derived-v1" or "random". */
    val keyId: String?,
    val keyKind: String?,
    val record: String,
    val group: String? = null,
    val writer: String = "",
    val markerVersion: Int = CloneMarker.VERSION,
) {
    fun toJson(): String {
        val m = Json.map()
        m["schema"] = markerVersion.toLong(); m["cloneId"] = cloneId; m["clonePackage"] = clonePackage
        m["sourcePackage"] = sourcePackage; m["label"] = label; m["engineVersion"] = engineVersion.toLong()
        m["createdAt"] = createdAt; m["updatedAt"] = updatedAt
        m["keySha256"] = keySha256; m["keyId"] = keyId; m["keyKind"] = keyKind
        m["record"] = Json.parse(record)
        m["group"] = group?.let { Json.parse(it) }
        m["writer"] = writer
        return Json.write(m)
    }

    companion object {
        fun fromJson(s: String): CloneManifest? = runCatching {
            val m = Json.obj(Json.parse(s))
            CloneManifest(
                cloneId = Json.str(m, "cloneId")!!, clonePackage = Json.str(m, "clonePackage")!!,
                sourcePackage = Json.str(m, "sourcePackage")!!, label = Json.str(m, "label") ?: "",
                engineVersion = Json.num(m, "engineVersion", 0).toInt(),
                createdAt = Json.num(m, "createdAt", 0), updatedAt = Json.num(m, "updatedAt", 0),
                keySha256 = CloneMarker.normFp(Json.str(m, "keySha256")), keyId = Json.str(m, "keyId"), keyKind = Json.str(m, "keyKind"),
                record = Json.write(m["record"] ?: Json.map()),
                group = m["group"]?.let { Json.write(it) },
                writer = Json.str(m, "writer") ?: "",
                markerVersion = Json.num(m, "schema", 1).toInt(),
            )
        }.getOrNull()
    }
}

/**
 * Clones made by Mi Cloner 1.0–1.3.1 have no marker. Evidence we can still read from the installed package:
 *  - every Mi Cloner key (shared or per-clone, all versions) is self-signed with `O=Mi Cloner` and a CN that starts
 *    with "Mi Cloner Clone" (SigningKeyStore.generate) — the strongest signal, present since 1.0.0;
 *  - 1.2.0+: our appComponentFactory, `micloner.*` meta-data, the `<pkg>.micloner.data` provider, stub.properties;
 *  - 1.3.0+: identity.json; a certificate fingerprint we hold in the key vault.
 * Package-name patterns (`.cloneN`, same-length names) are only used to guess the original app.
 */
object LegacyClones {
    data class Signals(
        val packageName: String,
        val metaKeys: Set<String> = emptySet(),
        val appComponentFactory: String? = null,
        val authorities: List<String> = emptyList(),
        /** X.500 subject and issuer of the (first) signing certificate. */
        val certSubject: String? = null,
        val certIssuer: String? = null,
        val certSha256: String? = null,
        val hasStubProperties: Boolean = false,
        val hasIdentityJson: Boolean = false,
        /** Class names declared in the manifest (application, activities…) — used to guess the original package. */
        val classNames: List<String> = emptyList(),
    )

    enum class Strength { NONE, WEAK, STRONG }

    data class Verdict(val strength: Strength, val reasons: List<String>)

    private val MI_CLONER_O = Regex("""(^|,\s*)O=Mi Cloner(\s*,|$)""")

    fun isMiClonerCert(subject: String?, issuer: String?): Boolean {
        if (subject == null) return false
        val selfSigned = issuer == null || issuer == subject
        return selfSigned && MI_CLONER_O.containsMatchIn(subject) && subject.contains("CN=Mi Cloner Clone")
    }

    fun classify(s: Signals, knownFingerprints: Set<String> = emptySet(), hostPackage: String = "com.milad.micloner"): Verdict {
        val r = ArrayList<String>()
        if (isMiClonerCert(s.certSubject, s.certIssuer)) r += "cert"
        CloneMarker.normFp(s.certSha256)?.let { if (it in knownFingerprints.mapNotNull(CloneMarker::normFp)) r += "vault-key" }
        if (s.appComponentFactory == StubInjector.FACTORY) r += "factory"
        if (s.metaKeys.any { it == StubInjector.META_STUB_VERSION || it == StubInjector.META_HOST || it == StubInjector.META_CERT }) r += "meta"
        if (s.authorities.any { it == StubInjector.authority(s.packageName) }) r += "provider"
        if (s.hasStubProperties) r += "stub.properties"
        if (s.hasIdentityJson || StubInjector.META_PROFILE in s.metaKeys) r += "identity"
        if (s.packageName == hostPackage) return Verdict(Strength.NONE, emptyList())
        if (r.isNotEmpty()) return Verdict(Strength.STRONG, r)
        if (CLONE_N.matches(s.packageName)) return Verdict(Strength.WEAK, listOf("name"))
        return Verdict(Strength.NONE, emptyList())
    }

    private val CLONE_N = Regex("""^(.+)\.clone(\d+)$""")

    /**
     * Best guess of the original package: `.cloneN` suffix, else an installed package of the same length that differs
     * only in the last two characters (1.3 "compatible" names), else the manifest class-name prefix of that shape.
     */
    fun guessSource(clonePkg: String, installed: Collection<String>, classNames: List<String> = emptyList()): Pair<String?, Int> {
        CLONE_N.find(clonePkg)?.let { return it.groupValues[1] to it.groupValues[2].toInt() }
        fun compatible(o: String) = o != clonePkg && o.length == clonePkg.length && o.dropLast(2) == clonePkg.dropLast(2)
        installed.firstOrNull { compatible(it) && classNames.any { c -> c.startsWith("$it.") } }?.let { return it to 0 }
        installed.firstOrNull(::compatible)?.let { return it to 0 }
        for (c in classNames) {
            var i = c.lastIndexOf('.')
            while (i > 0) {
                val p = c.substring(0, i)
                if (compatible(p)) return p to 0
                i = p.lastIndexOf('.')
            }
        }
        return null to 0
    }
}
