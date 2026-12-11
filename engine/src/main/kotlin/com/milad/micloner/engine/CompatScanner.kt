package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import java.io.File
import java.util.zip.ZipFile

/**
 * Pre-clone heuristics: does this app depend on things a re-signed copy can lose?
 *
 * v1.3.1: a risk is reported only with evidence the app really uses the feature (Milad: no warnings for things
 * the app doesn't use). Library leftovers in the manifest alone (e.g. play-services-auth's SignInHubActivity, the
 * c2dm permission every Play-services app gets) no longer count; the dex must reference the sign-in API, the app
 * must declare an FCM messaging service, etc. Every risk carries a short evidence string for the details sheet.
 * Also reads the original version / SDK / install-location values for the "Version & SDK" editor section.
 */
object CompatScanner {

    enum class Risk { GOOGLE_LOGIN, PUSH, LICENSING, BILLING, INTEGRITY, ANTI_TAMPER, BANKING }
    enum class Level { LOW, MEDIUM, HIGH }

    data class Report(
        val risks: Set<Risk>,
        val minSdk: Int,
        val targetSdk: Int,
        val splitCount: Int,
        val evidence: Map<Risk, String> = emptyMap(),
        val versionCode: Int = 0,
        val versionName: String? = null,
        /** null = attribute not set. */
        val installLocation: Int? = null,
        val largeHeap: Boolean? = null,
        val supportsRtl: Boolean? = null,
        val extractNativeLibs: Boolean? = null,
        val hasNativeLibs: Boolean = false,
    ) {
        val level: Level get() = when {
            risks.any { it == Risk.ANTI_TAMPER || it == Risk.BANKING || it == Risk.INTEGRITY } -> Level.HIGH
            risks.isNotEmpty() -> Level.MEDIUM
            else -> Level.LOW
        }
    }

    private val BANK_WORDS = listOf(
        "bank", "wallet", "pay", "finance", "mellat", "melli", "saman", "pasargad", "sadad",
        "tejarat", "sepah", "refah", "keshavarzi", "maskan", "parsian", "resalat", "ayandeh",
        "shahr", "sina", "eghtesad", "blu", "bale", "asanpardakht", "sekeh", "hamrahcard", "paypal",
        "revolut", "venmo", "cashapp",
    )
    private val TAMPER_LIBS = listOf(
        "libshield", "libpromon", "libdexprotector", "libdexguard", "libjiagu", "libsecexe",
        "libsecmain", "libapp-protect", "libnesec", "libtprt", "libappguard", "libliapp",
        "libarxan", "libtoolChecker", "libloader-guard", "libpairipcore",
    )

    /** Dex markers that prove the app calls the API (type descriptors / literals that survive R8). */
    val GOOGLE_LOGIN_DEX = listOf(
        "Lcom/google/android/gms/auth/api/signin/GoogleSignIn;",
        "Lcom/google/android/gms/auth/api/signin/GoogleSignInClient;",
        "Lcom/google/android/gms/auth/api/identity/SignInClient;",
        "Lcom/google/android/gms/auth/api/identity/BeginSignInRequest;",
        "Lcom/google/android/libraries/identity/googleid/GetGoogleIdOption;",
        "Lcom/google/android/libraries/identity/googleid/GetSignInWithGoogleOption;",
        "com.google.android.libraries.identity.googleid.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL",
        "Lcom/google/firebase/auth/GoogleAuthProvider;",
    )
    val INTEGRITY_DEX = listOf(
        "Lcom/google/android/play/core/integrity/IntegrityManager;",
        "Lcom/google/android/play/core/integrity/StandardIntegrityManager;",
        "Lcom/google/android/gms/safetynet/SafetyNetClient;",
    )
    private const val MESSAGING_EVENT = "com.google.firebase.MESSAGING_EVENT"
    private const val C2DM_RECEIVE = "com.google.android.c2dm.intent.RECEIVE"

    fun scanPackageName(pkg: String, label: String?): Set<Risk> {
        val hay = (pkg + " " + (label ?: "")).lowercase()
        // Match "pay" etc. only as a package segment-ish token to avoid false hits like "player".
        val tokens = hay.split('.', ' ', '_', '-')
        return if (BANK_WORDS.any { w -> tokens.any { it == w || (w.length >= 5 && it.contains(w)) } })
            setOf(Risk.BANKING) else emptySet()
    }

    /** Which [markers] occur in [dex] (plain byte search; descriptors and literals are ASCII in MUTF-8). */
    fun dexMarkers(dex: ByteArray, markers: List<String>): List<String> = markers.filter { indexOf(dex, it.toByteArray(Charsets.US_ASCII)) >= 0 }

    private fun indexOf(h: ByteArray, n: ByteArray): Int {
        if (n.isEmpty() || h.size < n.size) return -1
        val first = n[0]
        var i = 0
        val last = h.size - n.size
        outer@ while (i <= last) {
            if (h[i] != first) { i++; continue }
            for (j in 1 until n.size) if (h[i + j] != n[j]) { i++; continue@outer }
            return i
        }
        return -1
    }

    private fun name(el: ResXmlElement) = el.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString
    private fun bool(el: ResXmlElement?, id: Int): Boolean? =
        el?.searchAttributeByResourceId(id)?.takeIf { it.valueType == ValueType.BOOLEAN }?.valueAsBoolean

    fun scan(apks: List<File>, label: String? = null): Report {
        val risks = LinkedHashSet<Risk>()
        val ev = LinkedHashMap<Risk, String>()
        fun add(r: Risk, why: String) { risks += r; ev.putIfAbsent(r, why) }
        var minSdk = 1
        var targetSdk = 1
        var versionCode = 0
        var versionName: String? = null
        var installLocation: Int? = null
        var largeHeap: Boolean? = null
        var supportsRtl: Boolean? = null
        var extract: Boolean? = null
        var hasLibs = false
        for ((i, f) in apks.withIndex()) {
          // v1.7.1: one unreadable split (damaged or odd string pool) never takes the whole scan down
          try {
            val module = SafeApk.load(f)
            try {
                module.setLoadDefaultFramework(false)
                val m = module.androidManifest ?: continue
                val isBase = !m.isSplit
                if (isBase) {
                    minSdk = m.minSdkVersion ?: 1
                    targetSdk = m.targetSdkVersion ?: minSdk
                    versionCode = m.versionCode ?: 0
                    versionName = m.versionName
                    installLocation = m.manifestElement?.searchAttributeByResourceId(VersionEdits.ID_INSTALL_LOCATION)?.data
                    val app = m.applicationElement
                    largeHeap = bool(app, VersionEdits.ID_LARGE_HEAP)
                    supportsRtl = bool(app, VersionEdits.ID_SUPPORTS_RTL)
                    extract = bool(app, VersionEdits.ID_EXTRACT_NATIVE_LIBS)
                    if (scanPackageName(m.packageName ?: "", label).isNotEmpty()) add(Risk.BANKING, "name: ${m.packageName}")
                    val appName = app?.let { name(it) }
                    if (appName != null && appName.startsWith("com.pairip.")) add(Risk.ANTI_TAMPER, "app protection $appName")
                    val factory = app?.searchAttributeByResourceId(ManifestPatcher.ID_APP_COMPONENT_FACTORY)?.valueAsString
                    if (factory != null && looksPacked(factory)) add(Risk.ANTI_TAMPER, "protected loader $factory")
                }
                m.usesPermissions.forEach { p ->
                    if (p == "com.android.vending.CHECK_LICENSE") add(Risk.LICENSING, "permission CHECK_LICENSE")
                    if (p == "com.android.vending.BILLING") add(Risk.BILLING, "permission BILLING")
                }
                val app = m.applicationElement
                if (app != null) {
                    for (c in app.recursiveElements()) {
                        if (c.name == "service" && c.listElements("intent-filter").any { f2 -> f2.listElements("action").any { name(it) == MESSAGING_EVENT } })
                            add(Risk.PUSH, "FCM service ${name(c)?.substringAfterLast('.')}")
                        if (c.name == "receiver" && c.listElements("intent-filter").any { f2 -> f2.listElements("action").any { name(it) == C2DM_RECEIVE } })
                            add(Risk.PUSH, "push receiver ${name(c)?.substringAfterLast('.')}")
                        if (c.name == "meta-data" && name(c) == "com.google.android.gms.games.APP_ID") add(Risk.INTEGRITY, "Play Games sign-in")
                    }
                }
            } finally {
                runCatching { module.close() }
            }
            var hashedLibs = 0
            var hashedExample: String? = null
            ZipFile(f).use { z ->
                for (e in z.entries()) {
                    val n = e.name.lowercase()
                    if (n.startsWith("lib/") && n.endsWith(".so")) {
                        hasLibs = true
                        val file = n.substringAfterLast('/')
                        TAMPER_LIBS.firstOrNull { file.startsWith(it.lowercase()) }?.let { add(Risk.ANTI_TAMPER, "native library $file") }
                        if (HASHED_LIB.matches(file)) { hashedLibs++; if (hashedExample == null) hashedExample = file }
                    }
                    if (n.startsWith("assets/") && (n.contains("dexprotector") || n.contains("promon") || n.contains("jiagu")))
                        add(Risk.ANTI_TAMPER, "protector file ${e.name.substringAfterLast('/')}")
                    if (!e.isDirectory && Regex("classes\\d*\\.dex").matches(e.name) && (Risk.GOOGLE_LOGIN !in risks || Risk.INTEGRITY !in risks)) {
                        if (e.size > 160L * 1024 * 1024) continue
                        val bytes = z.getInputStream(e).use { it.readBytes() }
                        dexMarkers(bytes, GOOGLE_LOGIN_DEX).firstOrNull()?.let { add(Risk.GOOGLE_LOGIN, "code uses ${shortName(it)}") }
                        dexMarkers(bytes, INTEGRITY_DEX).firstOrNull()?.let { add(Risk.INTEGRITY, "code uses ${shortName(it)}") }
                    }
                }
            }
            if (hashedLibs >= 3) add(Risk.ANTI_TAMPER, "packed native code ($hashedLibs libraries like $hashedExample)")
          } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            if (i == 0 && apks.size == 1) throw t
          }
        }
        return Report(
            risks, minSdk, targetSdk, (apks.size - 1).coerceAtLeast(0), ev,
            versionCode, versionName, installLocation, largeHeap, supportsRtl, extract, hasLibs,
        )
    }

    /** Native libraries named by a hash ("liba72050.so"), as commercial packers ship them. */
    private val HASHED_LIB = Regex("lib[0-9a-f]{5,8}\\.so")

    /** A component factory in a one-letter package with an obfuscated name ("x.ewt"): a packer's loader. */
    fun looksPacked(factory: String): Boolean {
        val parts = factory.split('.')
        return parts.size == 2 && parts[0].length <= 2 && parts[1].length <= 4 && parts.all { p -> p.all { it.isLowerCase() || it.isDigit() } }
    }

    private fun shortName(marker: String) = marker.trimEnd(';').substringAfterLast('/').substringAfterLast('.')
}
