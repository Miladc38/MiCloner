package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import java.util.Properties

/** What the data helper needs at clone time. [hostCertSha256] = Mi Cloner's signing cert, hex (any case, ':' ok). */
class DataStubSpec(
    val dex: ByteArray,
    val hostPackage: String,
    hostCertSha256: String,
    val stubVersion: Int = 1,
) {
    val hostCertSha256: String = hostCertSha256.replace(":", "").lowercase()
    init { require(this.hostCertSha256.length == 64) { "cert digest must be SHA-256" } }
}

/**
 * Adds Mi Cloner's data helper to a clone's base APK (research/05 §2.2): the stub dex as the next free
 * `classesN.dex`, `micloner/stub.properties`, and in the manifest an `appComponentFactory` wrapper (chaining to
 * the app's own factory), meta-data, and an exported provider in its own process guarded by a signature
 * permission declared by Mi Cloner.
 */
object StubInjector {
    const val PROVIDER = "com.milad.micloner.stub.DataProvider"
    const val FACTORY = "com.milad.micloner.stub.StubFactory"
    const val PERMISSION = "com.milad.micloner.permission.CLONE_DATA"
    const val PROCESS = ":micloner_data"
    const val CONFIG_PATH = "micloner/stub.properties"
    const val META_STUB_VERSION = "micloner.stubVer"
    const val META_HOST = "micloner.hostPkg"
    const val META_CERT = "micloner.hostCert"
    const val META_ORIG_FACTORY = "micloner.origFactory"
    const val META_PROFILE = "micloner.profile"
    const val IDENTITY_PATH = DeviceIdentity.ASSET_PATH

    const val GATE = "com.milad.micloner.stub.GateActivity"
    const val ID_THEME = 0x01010000
    const val ID_CONFIG_CHANGES = 0x0101001f
    const val ID_TASK_AFFINITY = 0x01010012
    const val ID_EXCLUDE_RECENTS = 0x01010017
    /** android:style/Theme.Translucent.NoTitleBar (API 1): no starting window, the gate paints itself. */
    const val THEME_TRANSLUCENT = 0x01030010
    /** orientation|keyboardHidden|screenLayout|screenSize|smallestScreenSize (uiMode recreates for dark mode). */
    const val GATE_CONFIG_CHANGES = 0x80 or 0x20 or 0x100 or 0x400 or 0x800

    const val ID_PROCESS = 0x01010011
    const val ID_VALUE = 0x01010024

    fun authority(clonePackage: String) = "$clonePackage.micloner.data"

    class Result(val dexName: String, val originalFactory: String?, val staleRemoved: List<String> = emptyList())

    private const val STUB_MARKER = "Lcom/milad/micloner/stub/StubFactory;"

    /** Dex entries that are an earlier Mi Cloner helper (they define our StubFactory and nothing of the app's). */
    fun staleStubDexes(module: ApkModule): List<String> {
        val out = ArrayList<String>()
        for (src in module.zipEntryMap.listInputSources()) {
            val n = src.alias
            if (!Regex("classes\\d*\\.dex").matches(n) || src.length > 2L * 1024 * 1024) continue
            val bytes = runCatching { src.openStream().use { it.readBytes() } }.getOrNull() ?: continue
            if (isStubDex(bytes)) out += n
        }
        return out
    }

    /** True when every class this dex defines is in com.milad.micloner.stub and StubFactory is one of them. */
    fun isStubDex(b: ByteArray): Boolean = runCatching {
        if (b.size < 0x70 || b[0] != 'd'.code.toByte() || b[1] != 'e'.code.toByte() || b[2] != 'x'.code.toByte()) return false
        val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val stringIdsOff = bb.getInt(0x3C)
        val typeIdsOff = bb.getInt(0x44)
        val classDefsSize = bb.getInt(0x60); val classDefsOff = bb.getInt(0x64)
        if (classDefsSize <= 0) return false
        fun str(idx: Int): String {
            var p = bb.getInt(stringIdsOff + idx * 4)
            while (b[p].toInt() and 0x80 != 0) p++   // uleb128 length
            p++
            var e = p; while (b[e].toInt() != 0) e++
            return String(b, p, e - p, Charsets.UTF_8)
        }
        var marker = false
        for (i in 0 until classDefsSize) {
            val typeIdx = bb.getInt(classDefsOff + i * 32)
            val desc = str(bb.getInt(typeIdsOff + typeIdx * 4))
            if (!desc.startsWith("Lcom/milad/micloner/stub/")) return false
            if (desc == STUB_MARKER) marker = true
        }
        marker
    }.getOrDefault(false)

    fun nextDexName(existing: Set<String>): String {
        if ("classes.dex" !in existing) return "classes.dex"
        var i = 2
        while ("classes$i.dex" in existing) i++
        return "classes$i.dex"
    }

    fun inject(module: ApkModule, manifest: AndroidManifestBlock, clonePackage: String, spec: DataStubSpec, withProvider: Boolean = true, identityJson: String? = null, extraProps: Map<String, String> = emptyMap()): Result {
        // v1.6.0: a clone of a clone (or an APK exported from one) still carries an older Mi Cloner helper dex. ART
        // resolves a class from the FIRST dex that defines it, so the old helper would shadow the new one: drop it.
        val stale = staleStubDexes(module)
        for (n in stale) module.removeInputSource(n)
        val names = module.zipEntryMap.listInputSources().map { it.alias }.toSet()
        val dexName = nextDexName(names)
        // v1.6.0: stored like the app's own dex. Play delivers uncompressed dex on Android 10+, and an app with
        // android:useEmbeddedDex="true" fails to install when any dex is compressed.
        val dexMethod = module.getInputSource("classes.dex")?.method ?: java.util.zip.ZipEntry.DEFLATED
        module.add(ByteInputSource(spec.dex, dexName).apply { method = dexMethod })

        val app = manifest.orCreateApplicationElement
        val existing = app.searchAttributeByResourceId(ManifestPatcher.ID_APP_COMPONENT_FACTORY)
        val orig = existing?.takeIf { it.valueType == ValueType.STRING }?.valueAsString?.takeIf { it.isNotBlank() && it != FACTORY }
        app.getOrCreateAndroidAttribute("appComponentFactory", ManifestPatcher.ID_APP_COMPONENT_FACTORY).setValueAsString(FACTORY)

        val props = Properties().apply {
            setProperty("hostPackage", spec.hostPackage)
            setProperty("hostCert", spec.hostCertSha256)
            setProperty("origFactory", orig ?: "")
            setProperty("stubVersion", spec.stubVersion.toString())
            for ((k, v) in extraProps) setProperty(k, v)
        }
        val bytes = java.io.ByteArrayOutputStream().also { props.store(it, "Mi Cloner data helper") }.toByteArray()
        if (module.zipEntryMap.contains(CONFIG_PATH)) module.removeInputSource(CONFIG_PATH)
        module.add(ByteInputSource(bytes, CONFIG_PATH))
        // v1.3 device profile (canonical copy, read by the stub before the app's Application exists).
        if (module.zipEntryMap.contains(IDENTITY_PATH)) module.removeInputSource(IDENTITY_PATH)
        if (identityJson != null) module.add(ByteInputSource(identityJson.toByteArray(Charsets.UTF_8), IDENTITY_PATH))

        // Drop leftovers (a clone of a clone) before adding ours.
        app.listElements("provider").filter { attr(it, ManifestPatcher.ID_NAME) == PROVIDER }.forEach { it.removeSelf() }
        app.listElements("meta-data").filter { (attr(it, ManifestPatcher.ID_NAME) ?: "").startsWith("micloner.") }.forEach { it.removeSelf() }
        app.listElements("activity").filter { attr(it, ManifestPatcher.ID_NAME) == GATE }.forEach { it.removeSelf() }
        // v1.7.1: with the helper, a private gate is always declared so the lock can be turned on after install
        addGate(manifest, extraProps, always = withProvider)

        fun meta(name: String, value: String) {
            val m = app.newElement("meta-data")
            m.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(name)
            m.getOrCreateAndroidAttribute("value", ID_VALUE).setValueAsString(value)
        }
        meta(META_STUB_VERSION, spec.stubVersion.toString())
        meta(META_HOST, spec.hostPackage)
        meta(META_CERT, spec.hostCertSha256)
        if (orig != null) meta(META_ORIG_FACTORY, orig)
        if (identityJson != null) meta(META_PROFILE, "1")
        if (!withProvider) return Result(dexName, orig, stale)

        val p = app.newElement("provider")
        p.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(PROVIDER)
        p.getOrCreateAndroidAttribute("authorities", ManifestPatcher.ID_AUTHORITIES).setValueAsString(authority(clonePackage))
        p.getOrCreateAndroidAttribute("exported", ManifestPatcher.ID_EXPORTED).setValueAsBoolean(true)
        p.getOrCreateAndroidAttribute("permission", ManifestPatcher.ID_PERMISSION).setValueAsString(PERMISSION)
        p.getOrCreateAndroidAttribute("process", ID_PROCESS).setValueAsString(PROCESS)
        return Result(dexName, orig, stale)
    }

    /**
     * v1.5.0 #38/#39: the in-clone lock screen. A calculator disguise also makes it the launcher entry (the app's own
     * launcher activities are moved to the LOCKED category by ManifestPatcher.hideLauncher). Fingerprint unlock adds
     * the normal USE_BIOMETRIC permission.
     */
    fun addGate(manifest: AndroidManifestBlock, props: Map<String, String>, always: Boolean = false) {
        val calc = calcGateOn(props)
        val lock = lockOn(props) || calc
        if (!lock && !always) return
        val app = manifest.orCreateApplicationElement
        val a = app.newElement("activity")
        a.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(GATE)
        a.getOrCreateAndroidAttribute("exported", ManifestPatcher.ID_EXPORTED).setValueAsBoolean(calc)
        a.getOrCreateAndroidAttribute("theme", ID_THEME).setTypeAndData(ValueType.REFERENCE, THEME_TRANSLUCENT)
        a.getOrCreateAndroidAttribute("configChanges", ID_CONFIG_CHANGES).setTypeAndData(ValueType.HEX, GATE_CONFIG_CHANGES)
        if (calc) {
            a.getOrCreateAndroidAttribute("taskAffinity", ID_TASK_AFFINITY).setValueAsString("")
            a.getOrCreateAndroidAttribute("excludeFromRecents", ID_EXCLUDE_RECENTS).setValueAsBoolean(true)
            val f = a.newElement("intent-filter")
            f.newElement("action").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("android.intent.action.MAIN")
            f.newElement("category").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("android.intent.category.LAUNCHER")
        }
        val bio = props["lock.bio"] == "1" || props["lock.mode"] == "bio"
        if (bio && lockOn(props) && manifest.getUsesPermission(USE_BIOMETRIC) == null) manifest.addUsesPermission(USE_BIOMETRIC)
    }

    /** v1.6.0: calculator disguise with its own code ("gate.code"); 1.5.0 props used the PIN ("lock.pin"). */
    fun calcGateOn(props: Map<String, String>): Boolean =
        props["gate.calc"] == "1" && (!props["gate.code"].isNullOrEmpty() || (props["lock.type"] == null && !props["lock.pin"].isNullOrEmpty()))

    /** v1.6.0: a PIN or pattern lock ("lock.type"); 1.5.0 props: "lock.mode" + "lock.pin". */
    fun lockOn(props: Map<String, String>): Boolean = when (props["lock.type"]) {
        "pin" -> !props["lock.pin"].isNullOrEmpty()
        "pattern" -> !props["lock.pattern"].isNullOrEmpty()
        null -> !props["lock.pin"].isNullOrEmpty() && !props["lock.mode"].isNullOrEmpty()
        else -> false
    }

    const val USE_BIOMETRIC = "android.permission.USE_BIOMETRIC"

    private fun attr(el: ResXmlElement, id: Int): String? =
        el.searchAttributeByResourceId(id)?.takeIf { it.valueType == ValueType.STRING }?.valueAsString
}
