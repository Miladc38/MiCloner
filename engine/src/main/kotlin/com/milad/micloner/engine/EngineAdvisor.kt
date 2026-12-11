package com.milad.micloner.engine

import java.io.File
import java.util.zip.ZipFile

/**
 * Automatic engine choice (research/16 §4; v1.7.2: internal only, no user choice). A read-only pre-scan of the
 * app's APKs picks the build path that is most likely to give a working copy.
 *
 *  - [Engine.LOADER]    protected apps (their code is left exactly as it is), framework apps (Flutter, React Native, Unity, Xamarin), apps whose native code names the package,
 *                       native-heavy apps and apps whose dex can't be rewritten in place: dex left untouched, names
 *                       redirected at runtime.
 *  - [Engine.REPACKAGE] everything else: the full rewrite with every clone option.
 */
object EngineAdvisor {
    enum class Engine { REPACKAGE, LOADER }

    enum class Reason {
        PROTECTED,          // anti-tamper / integrity / licensing / banking evidence
        FLUTTER, REACT_NATIVE, UNITY, XAMARIN,
        NATIVE_NAMES_PACKAGE, // a native library contains the package name
        NATIVE_HEAVY,         // most of the app is native code
        DEX_CONTAINER,        // dex 041 (container format): no rewrite in place
        PLAIN,                // nothing special: full repackage
        LOADER_UNAVAILABLE,   // wanted Loader, needs Android 9+
    }

    data class Advice(val engine: Engine, val reasons: List<Reason>, val evidence: Map<Reason, String>)

    data class Signals(
        val frameworks: Map<Reason, String>,
        val nativeBytes: Long,
        val totalBytes: Long,
        val nativeNamesPackage: String?,
        val dexContainer: Boolean,
        val protectedEvidence: String?,
    )

    private val FRAMEWORK_LIBS = linkedMapOf(
        Reason.FLUTTER to listOf("libflutter.so", "libapp.so"),
        Reason.REACT_NATIVE to listOf("libreactnativejni.so", "libhermes.so", "libjsc.so", "libreact_nativemodule_core.so"),
        Reason.UNITY to listOf("libunity.so", "libil2cpp.so", "libmain.so"),
        Reason.XAMARIN to listOf("libmonodroid.so", "libmonosgen-2.0.so", "libxamarin-app.so"),
    )

    fun signals(apks: List<File>, pkg: String): Signals {
        val fw = LinkedHashMap<Reason, String>()
        var nat = 0L; var total = 0L
        var namesPkg: String? = null
        var container = false
        for (f in apks) {
            total += f.length()
            runCatching {
                ZipFile(f).use { z ->
                    for (e in z.entries()) {
                        val n = e.name
                        if (n.startsWith("lib/") && n.endsWith(".so")) {
                            nat += e.compressedSize.coerceAtLeast(0)
                            val base = n.substringAfterLast('/')
                            for ((r, libs) in FRAMEWORK_LIBS) if (r !in fw && base in libs) {
                                // Unity's libmain.so alone is too generic: needs libunity or libil2cpp next to it
                                if (r == Reason.UNITY && base == "libmain.so") continue
                                fw[r] = base
                            }
                            if (namesPkg == null && e.size in 1..(48L shl 20)) {
                                val bytes = z.getInputStream(e).use { it.readBytes() }
                                if (NativeLibs.scan(n, bytes, pkg).isNotEmpty()) namesPkg = base
                            }
                        } else if (n == "assets/index.android.bundle" && Reason.REACT_NATIVE !in fw) {
                            fw[Reason.REACT_NATIVE] = "index.android.bundle"
                        } else if (Regex("classes\\d*\\.dex").matches(n) && !container) {
                            val head = ByteArray(8)
                            z.getInputStream(e).use { s -> var r = 0; while (r < 8) { val k = s.read(head, r, 8 - r); if (k < 0) break; r += k } }
                            if (String(head, 4, 3, Charsets.US_ASCII) >= "041") container = true
                        }
                    }
                }
            }
        }
        val risks = runCatching { CompatScanner.scan(apks) }.getOrNull()
        val prot = risks?.risks?.firstOrNull { it == CompatScanner.Risk.ANTI_TAMPER || it == CompatScanner.Risk.INTEGRITY || it == CompatScanner.Risk.BANKING || it == CompatScanner.Risk.LICENSING }
        return Signals(fw, nat, total, namesPkg, container, prot?.let { r -> r.name.lowercase() + (risks.evidence[r]?.let { ": $it" } ?: "") })
    }

    /** [loaderAvailable]: Android 9+ (helper stub). */
    fun advise(s: Signals, loaderAvailable: Boolean): Advice {
        val ev = LinkedHashMap<Reason, String>()
        val loaderReasons = ArrayList<Reason>()
        // protected apps check their own code: leave it untouched
        s.protectedEvidence?.let { loaderReasons += Reason.PROTECTED; ev[Reason.PROTECTED] = it }
        for ((r, lib) in s.frameworks) { loaderReasons += r; ev[r] = lib }
        s.nativeNamesPackage?.let { loaderReasons += Reason.NATIVE_NAMES_PACKAGE; ev[Reason.NATIVE_NAMES_PACKAGE] = it }
        if (s.totalBytes > 0 && s.nativeBytes * 100 / s.totalBytes >= 60 && s.nativeBytes >= (8L shl 20)) {
            loaderReasons += Reason.NATIVE_HEAVY; ev[Reason.NATIVE_HEAVY] = "${s.nativeBytes * 100 / s.totalBytes}% native code"
        }
        if (s.dexContainer) { loaderReasons += Reason.DEX_CONTAINER; ev[Reason.DEX_CONTAINER] = "dex 041" }
        if (loaderReasons.isNotEmpty()) {
            return if (loaderAvailable) Advice(Engine.LOADER, loaderReasons, ev)
            else Advice(Engine.REPACKAGE, loaderReasons + Reason.LOADER_UNAVAILABLE, ev)
        }
        return Advice(Engine.REPACKAGE, listOf(Reason.PLAIN), ev)
    }
}
