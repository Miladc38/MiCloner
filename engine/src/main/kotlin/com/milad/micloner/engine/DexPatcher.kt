package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21ih
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21s
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22s
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31i
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.milad.micloner.stub.Json
import java.io.File

/**
 * v1.7.7 dex-level code patches (research/18): "Remove ads" and "Allow screenshots", done with Google's smali/dexlib2
 * (BSD-3-Clause) in Mi Cloner's own engine.
 *
 * Two phases so a phone can run it: [plan] reads every dex of the app (light: dexlib2 reads lazily from the bytes) and
 * decides what to patch, including the obfuscated-AdMob analysis that needs the class hierarchy across dex files;
 * [patch] rewrites ONE dex with that plan (heavy: the app runs it in its separate `:dexrw` process).
 *
 * Ad entry points end through the SDK's own failure callbacks ([com.milad.micloner.rt.CloneRt.failLoad] & co.) so an
 * app that waits for an ad continues. FLAG_SECURE call sites are redirected to CloneRt wrappers that strip the bit and
 * call the same framework method; constants that only feed such a call are also cleared (0x2000 → 0).
 */
object DexPatcher {
    const val RT = "Lcom/milad/micloner/rt/CloneRt;"
    private const val RT_PKG = "Lcom/milad/micloner/rt/"
    private const val OWN_PKG = "Lcom/milad/micloner/"
    const val FLAG_SECURE = 0x2000

    // ---- plan ---------------------------------------------------------------------------------------------------

    class AdmobLoad(val cls: String, val name: String, val desc: String, val fail: String, val err: String)

    class Plan(
        val removeAds: Boolean,
        val allowShots: Boolean,
        /** "Lcls;->name(params)R" → obfuscated (or plain) AdMob full-screen load. */
        val admobLoads: Map<String, AdmobLoad>,
        /** "Lcls;->name(params)R" of BaseAdView.loadAd (any obfuscation). */
        val admobViews: Set<String>,
        /** class descriptor → bit set of framework roots it extends ([K_SURFACE] …). */
        val kinds: Map<String, Int>,
        /** networks found (id → evidence count), for diagnostics. */
        val found: Map<String, Int>,
        /** v1.7.8: string resource ids of the app's own ad-wait texts ([AdGate]); methods loading one get the ad-wait redirects. */
        val adWaitIds: Set<Int> = emptySet(),
        // v2.6.2 runtime patches (all default false)
        val privateClipboard: Boolean = false,
        val spoofAndroidId: Boolean = false,
        val hideDevOptions: Boolean = false,
        val hideVpn: Boolean = false,
        val hideMockLocation: Boolean = false,
        val disableVibration: Boolean = false,
        val blockWakeLocks: Boolean = false,
        val webViewUserAgent: Boolean = false,
        val fakeLocation: Boolean = false,
        // v2.8.0 runtime patches
        val spoofInstaller: Boolean = false,
        val hideAccessibility: Boolean = false,
        val fakeBattery: Boolean = false,
        val fakeOperator: Boolean = false,
        val hideWifiInfo: Boolean = false,
        val fakeTime: Boolean = false,
        val disableLogcat: Boolean = false,
        val hideProxyProps: Boolean = false,
        val disableSentry: Boolean = false,
        val disableAudioFocus: Boolean = false,
        val disableWebJs: Boolean = false,
        val blockPlayStore: Boolean = false,
    ) {
        fun toJson(): String = Json.write(LinkedHashMap<String, Any>().apply {
            put("removeAds", removeAds); put("allowShots", allowShots)
            put("admob", admobLoads.values.map { linkedMapOf("c" to it.cls, "n" to it.name, "d" to it.desc, "f" to it.fail, "e" to it.err) })
            put("views", admobViews.toList()); put("kinds", kinds.mapValues { it.value.toLong() }); put("found", found.mapValues { it.value.toLong() })
            put("adWait", adWaitIds.sorted().map { it.toLong() })
            if (privateClipboard) put("privClip", true)
            if (spoofAndroidId) put("spoofAid", true)
            if (hideDevOptions) put("hideDev", true)
            if (hideVpn) put("hideVpn", true)
            if (hideMockLocation) put("hideMock", true)
            if (disableVibration) put("noVib", true)
            if (blockWakeLocks) put("noWl", true)
            if (webViewUserAgent) put("webUa", true)
            if (fakeLocation) put("fakeLoc", true)
            if (spoofInstaller) put("spInst", true)
            if (hideAccessibility) put("hideAcc", true)
            if (fakeBattery) put("fakeBat", true)
            if (fakeOperator) put("fakeOp", true)
            if (hideWifiInfo) put("hideWifi", true)
            if (fakeTime) put("fakeTime", true)
            if (disableLogcat) put("noLog", true)
            if (hideProxyProps) put("hidePrx", true)
            if (disableSentry) put("noSentry", true)
            if (disableAudioFocus) put("noFocus", true)
            if (disableWebJs) put("noJs", true)
            if (blockPlayStore) put("noPlay", true)
        })
        companion object {
            fun fromJson(s: String): Plan {
                val o = Json.obj(Json.parse(s))
                val loads = Json.arr(o["admob"]).map { Json.obj(it) }.map { m ->
                    AdmobLoad(Json.str(m, "c")!!, Json.str(m, "n")!!, Json.str(m, "d")!!, Json.str(m, "f")!!, Json.str(m, "e")!!)
                }
                return Plan(
                    Json.bool(o, "removeAds", false), Json.bool(o, "allowShots", false),
                    loads.associateBy { key(it.cls, it.name, it.desc) },
                    Json.arr(o["views"]).map { it.toString() }.toSet(),
                    Json.obj(o["kinds"]).mapValues { (it.value as Number).toInt() },
                    Json.obj(o["found"]).mapValues { (it.value as Number).toInt() },
                    (o["adWait"]?.let { Json.arr(it) } ?: emptyList<Any?>()).mapNotNull { (it as? Number)?.toInt() }.toSet(),
                    privateClipboard = Json.bool(o, "privClip", false),
                    spoofAndroidId = Json.bool(o, "spoofAid", false),
                    hideDevOptions = Json.bool(o, "hideDev", false),
                    hideVpn = Json.bool(o, "hideVpn", false),
                    hideMockLocation = Json.bool(o, "hideMock", false),
                    disableVibration = Json.bool(o, "noVib", false),
                    blockWakeLocks = Json.bool(o, "noWl", false),
                    webViewUserAgent = Json.bool(o, "webUa", false),
                    fakeLocation = Json.bool(o, "fakeLoc", false),
                    spoofInstaller = Json.bool(o, "spInst", false),
                    hideAccessibility = Json.bool(o, "hideAcc", false),
                    fakeBattery = Json.bool(o, "fakeBat", false),
                    fakeOperator = Json.bool(o, "fakeOp", false),
                    hideWifiInfo = Json.bool(o, "hideWifi", false),
                    fakeTime = Json.bool(o, "fakeTime", false),
                    disableLogcat = Json.bool(o, "noLog", false),
                    hideProxyProps = Json.bool(o, "hidePrx", false),
                    disableSentry = Json.bool(o, "noSentry", false),
                    disableAudioFocus = Json.bool(o, "noFocus", false),
                    disableWebJs = Json.bool(o, "noJs", false),
                    blockPlayStore = Json.bool(o, "noPlay", false),
                )
            }
        }
        val any get() = removeAds || allowShots || privateClipboard || spoofAndroidId ||
            hideDevOptions || hideVpn || hideMockLocation || disableVibration || blockWakeLocks ||
            webViewUserAgent || fakeLocation ||
            spoofInstaller || hideAccessibility || fakeBattery || fakeOperator || hideWifiInfo ||
            fakeTime || disableLogcat || hideProxyProps || disableSentry || disableAudioFocus ||
            disableWebJs || blockPlayStore
    }

    const val K_SURFACE = 1
    const val K_ACTIVITY = 2
    const val K_VIEW = 4
    const val K_WEBVIEW = 8
    const val K_TEXT = 16
    const val K_DIALOG = 32

    private val ROOTS = mapOf(
        "Landroid/view/SurfaceView;" to K_SURFACE, "Landroid/opengl/GLSurfaceView;" to K_SURFACE, "Landroid/widget/VideoView;" to K_SURFACE,
        "Landroid/app/Activity;" to K_ACTIVITY, "Landroid/view/View;" to K_VIEW, "Landroid/webkit/WebView;" to K_WEBVIEW,
        "Landroid/widget/TextView;" to K_TEXT, "Landroid/app/Dialog;" to K_DIALOG,
    )
    /** Framework classes between a root and an app class (their supers are not in the app's dex). */
    private val FRAMEWORK_SUPERS = mapOf(
        "Landroid/view/ViewGroup;" to "Landroid/view/View;", "Landroid/widget/FrameLayout;" to "Landroid/view/ViewGroup;",
        "Landroid/widget/LinearLayout;" to "Landroid/view/ViewGroup;", "Landroid/widget/RelativeLayout;" to "Landroid/view/ViewGroup;",
        "Landroid/widget/AbsoluteLayout;" to "Landroid/view/ViewGroup;", "Landroid/webkit/WebView;" to "Landroid/widget/AbsoluteLayout;",
        "Landroid/widget/TextView;" to "Landroid/view/View;", "Landroid/widget/ImageView;" to "Landroid/view/View;",
        "Landroid/view/SurfaceView;" to "Landroid/view/View;", "Landroid/opengl/GLSurfaceView;" to "Landroid/view/SurfaceView;",
        "Landroid/widget/VideoView;" to "Landroid/view/SurfaceView;", "Landroid/view/TextureView;" to "Landroid/view/View;",
        "Landroid/app/ListActivity;" to "Landroid/app/Activity;", "Landroid/app/NativeActivity;" to "Landroid/app/Activity;",
        "Landroid/accounts/AccountAuthenticatorActivity;" to "Landroid/app/Activity;", "Landroid/preference/PreferenceActivity;" to "Landroid/app/ListActivity;",
        "Landroid/widget/Button;" to "Landroid/widget/TextView;", "Landroid/widget/EditText;" to "Landroid/widget/TextView;",
        "Landroid/widget/CheckedTextView;" to "Landroid/widget/TextView;", "Landroid/widget/CompoundButton;" to "Landroid/widget/Button;",
        "Landroid/widget/CheckBox;" to "Landroid/widget/CompoundButton;", "Landroid/widget/Chronometer;" to "Landroid/widget/TextView;",
        "Landroid/app/AlertDialog;" to "Landroid/app/Dialog;", "Landroid/app/ProgressDialog;" to "Landroid/app/AlertDialog;",
        "Landroid/app/DatePickerDialog;" to "Landroid/app/AlertDialog;", "Landroid/app/TimePickerDialog;" to "Landroid/app/AlertDialog;",
    )

    private fun key(cls: String, name: String, desc: String) = "$cls->$name$desc"
    private val INVOKES = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_SUPER, Opcode.INVOKE_DIRECT, Opcode.INVOKE_STATIC, Opcode.INVOKE_INTERFACE,
        Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_SUPER_RANGE, Opcode.INVOKE_DIRECT_RANGE, Opcode.INVOKE_STATIC_RANGE, Opcode.INVOKE_INTERFACE_RANGE)
    /** invoke-super / invoke-direct are left alone: a subclass calling super.setFlags() inside its own override. */
    private fun isInvoke(o: Opcode) = o in INVOKES && o != Opcode.INVOKE_SUPER && o != Opcode.INVOKE_SUPER_RANGE && o != Opcode.INVOKE_DIRECT && o != Opcode.INVOKE_DIRECT_RANGE
    private fun desc(m: Method) = "(" + m.parameterTypes.joinToString("") + ")" + m.returnType

    private fun open(b: ByteArray): DexBackedDexFile = DexBackedDexFile(Opcodes.forDexVersion(dexVersion(b)), b)
    private fun dexVersion(b: ByteArray) = runCatching { String(b, 4, 3, Charsets.US_ASCII).toInt() }.getOrDefault(35)

    /** Reads every dex of the app once and decides what to patch. */
    fun plan(
        dexes: List<ByteArray>,
        removeAds: Boolean,
        allowShots: Boolean,
        adWaitIds: Set<Int> = emptySet(),
        privateClipboard: Boolean = false,
        spoofAndroidId: Boolean = false,
        hideDevOptions: Boolean = false,
        hideVpn: Boolean = false,
        hideMockLocation: Boolean = false,
        disableVibration: Boolean = false,
        blockWakeLocks: Boolean = false,
        webViewUserAgent: Boolean = false,
        fakeLocation: Boolean = false,
        spoofInstaller: Boolean = false,
        hideAccessibility: Boolean = false,
        fakeBattery: Boolean = false,
        fakeOperator: Boolean = false,
        hideWifiInfo: Boolean = false,
        fakeTime: Boolean = false,
        disableLogcat: Boolean = false,
        hideProxyProps: Boolean = false,
        disableSentry: Boolean = false,
        disableAudioFocus: Boolean = false,
        disableWebJs: Boolean = false,
        blockPlayStore: Boolean = false,
    ): Plan {
        val supers = HashMap<String, String?>()
        val classes = HashMap<String, ClassDef>()
        val found = sortedMapOf<String, Int>()
        val strings = HashSet<String>()
        for (b in dexes) {
            val dex = runCatching { open(b) }.getOrNull() ?: continue
            for (c in dex.classes) { supers[c.type] = c.superclass; classes[c.type] = c }
            if (removeAds) for (s in DexStrings.strings(b)) {
                val v = s.value
                if (v.startsWith("L") && v.endsWith(";")) AdRules.networkOfClass(v)?.let { found.merge(it.id, 1, Int::plus) }
                else if (v.length in 8..120) strings += v
            }
        }
        // SDK strings count; a bare ad host name alone (a video app's own host list) does not make a network
        if (removeAds) for (n in AdRules.NETWORKS) if (n.markers.any { it in strings && !AdRules.isHostMarker(it) }) found.merge(n.id, 1, Int::plus)

        // framework roots by walking super chains (app classes + the few framework links in between)
        val kinds = HashMap<String, Int>()
        fun kindOf(t: String, depth: Int = 0): Int {
            kinds[t]?.let { return it }
            if (depth > 40) return 0
            var k = ROOTS[t] ?: 0
            val s = supers[t] ?: FRAMEWORK_SUPERS[t]
            if (s != null) k = k or kindOf(s, depth + 1)
            kinds[t] = k
            return k
        }
        for (t in classes.keys) kindOf(t)
        val appKinds = kinds.filter { it.value != 0 && it.key in classes }

        val loads = HashMap<String, AdmobLoad>()
        val views = HashSet<String>()
        if (removeAds) {
            for (c in classes.values) {
                if (c.type.startsWith(OWN_PKG)) continue
                for (m in c.methods) {
                    val impl = m.implementation ?: continue
                    if (!hasAdmobAnchor(impl.instructions)) continue
                    val params = m.parameterTypes.map { it.toString() }
                    val static = AccessFlags.STATIC.isSet(m.accessFlags)
                    if (static && m.returnType == "V" && params.size in 4..5 && params[0] == "Landroid/content/Context;" && params[1] == "Ljava/lang/String;" &&
                        hasString(impl.instructions, ::isAdUnitNullText)) {
                        val cb = params.last()
                        val fail = failureMethod(cb, classes) ?: continue
                        loads[key(c.type, m.name, desc(m))] = AdmobLoad(c.type, m.name, desc(m), fail.first, fail.second)
                    } else if (!static && m.returnType == "V" && params.size == 1 && (kinds[c.type] ?: 0) and K_VIEW != 0 &&
                        c.methods.any { it.name == "getAdUnitId" }) {
                        views += key(c.type, m.name, desc(m))
                    }
                }
            }
            if (loads.isNotEmpty() || views.isNotEmpty()) found.merge("admob", 0, Int::plus)
        }
        return Plan(
            removeAds, allowShots, loads, views, appKinds, found, if (removeAds) adWaitIds else emptySet(),
            privateClipboard = privateClipboard,
            spoofAndroidId = spoofAndroidId,
            hideDevOptions = hideDevOptions,
            hideVpn = hideVpn,
            hideMockLocation = hideMockLocation,
            disableVibration = disableVibration,
            blockWakeLocks = blockWakeLocks,
            webViewUserAgent = webViewUserAgent,
            fakeLocation = fakeLocation,
            spoofInstaller = spoofInstaller,
            hideAccessibility = hideAccessibility,
            fakeBattery = fakeBattery,
            fakeOperator = fakeOperator,
            hideWifiInfo = hideWifiInfo,
            fakeTime = fakeTime,
            disableLogcat = disableLogcat,
            hideProxyProps = hideProxyProps,
            disableSentry = disableSentry,
            disableAudioFocus = disableAudioFocus,
            disableWebJs = disableWebJs,
            blockPlayStore = blockPlayStore,
        )
    }

    private fun hasAdmobAnchor(ins: Iterable<Instruction>) = hasString(ins) { it == "#008 Must be called on the main UI thread." }
    private fun isAdUnitNullText(s: String) = s.equals("adUnitId cannot be null.", ignoreCase = true)

    private fun hasString(ins: Iterable<Instruction>, p: (String) -> Boolean): Boolean {
        for (i in ins) if (i is ReferenceInstruction && (i.opcode == Opcode.CONST_STRING || i.opcode == Opcode.CONST_STRING_JUMBO)) {
            if (p((i.reference as StringReference).string)) return true
        }
        return false
    }

    /**
     * The load callback's failure method and LoadAdError class, by structure (names are obfuscated): a one-argument void
     * method on the callback type (or a super) whose argument class has an (int, String, String, …) constructor of 4–5
     * parameters — AdMob's LoadAdError(code, message, domain, cause, responseInfo).
     */
    private fun failureMethod(cbType: String, classes: Map<String, ClassDef>): Pair<String, String>? {
        val hits = LinkedHashSet<Pair<String, String>>()
        var t: String? = cbType
        var guard = 0
        while (t != null && guard++ < 12) {
            val c = classes[t] ?: break
            for (m in c.methods) {
                if (m.returnType != "V" || m.parameterTypes.size != 1) continue
                if (m.name == "onAdFailedToLoad") return m.name to dotted(m.parameterTypes[0].toString())
                val p = m.parameterTypes[0].toString()
                val pc = classes[p] ?: continue
                if (pc.methods.any { it.name == "<init>" && it.parameterTypes.size in 4..5 && it.parameterTypes[0] == "I" &&
                        it.parameterTypes[1] == "Ljava/lang/String;" && it.parameterTypes[2] == "Ljava/lang/String;" }) hits += m.name to dotted(p)
            }
            t = c.superclass
        }
        return hits.singleOrNull()
    }

    private fun dotted(d: String) = d.removePrefix("L").removeSuffix(";").replace('/', '.')

    // ---- patch --------------------------------------------------------------------------------------------------

    class Stats {
        /** network id → entry points ended through callbacks (or no-op'd). */
        val adPatched = sortedMapOf<String, Int>()
        val adDetails = ArrayList<String>()
        var windowCalls = 0
        var layoutParamsWrites = 0
        var constsCleared = 0
        var surfaceSecure = 0
        var recents = 0
        var sensitivity = 0
        var captureCallbacks = 0
        var netCalls = 0
        var highRegisterSkips = 0
        /** v1.7.8: setText / dialog show calls of the app's own ad-wait UI routed through CloneRt. */
        var adWaitSites = 0
        /** v2.6.2: privacy, stealth, vibration, wakelock, and WebView UA calls routed through CloneRt. */
        var runtimeCalls = 0
        val secureDetails = ArrayList<String>()
        fun merge(o: Stats) {
            o.adPatched.forEach { (k, v) -> adPatched.merge(k, v, Int::plus) }; adDetails += o.adDetails
            windowCalls += o.windowCalls; layoutParamsWrites += o.layoutParamsWrites; constsCleared += o.constsCleared
            surfaceSecure += o.surfaceSecure; recents += o.recents; sensitivity += o.sensitivity; captureCallbacks += o.captureCallbacks
            netCalls += o.netCalls; highRegisterSkips += o.highRegisterSkips; secureDetails += o.secureDetails
            adWaitSites += o.adWaitSites
            runtimeCalls += o.runtimeCalls
        }
        val adTotal get() = adPatched.values.sum()
        val secureTotal get() = windowCalls + layoutParamsWrites + surfaceSecure + recents + sensitivity + captureCallbacks
        fun toJson(): String = Json.write(linkedMapOf<String, Any>(
            "ad" to adPatched.mapValues { it.value.toLong() }, "adDetails" to adDetails.take(200),
            "win" to windowCalls.toLong(), "lp" to layoutParamsWrites.toLong(), "consts" to constsCleared.toLong(),
            "surface" to surfaceSecure.toLong(), "recents" to recents.toLong(), "sens" to sensitivity.toLong(),
            "capture" to captureCallbacks.toLong(), "net" to netCalls.toLong(), "high" to highRegisterSkips.toLong(),
            "adWait" to adWaitSites.toLong(), "rtCalls" to runtimeCalls.toLong(),
            "secDetails" to secureDetails.take(200),
        ))
        companion object {
            fun fromJson(s: String): Stats = Stats().apply {
                val o = Json.obj(Json.parse(s))
                Json.obj(o["ad"]).forEach { (k, v) -> adPatched[k] = (v as Number).toInt() }
                Json.arr(o["adDetails"]).forEach { adDetails += it.toString() }
                windowCalls = Json.num(o, "win", 0).toInt(); layoutParamsWrites = Json.num(o, "lp", 0).toInt()
                constsCleared = Json.num(o, "consts", 0).toInt(); surfaceSecure = Json.num(o, "surface", 0).toInt()
                recents = Json.num(o, "recents", 0).toInt(); sensitivity = Json.num(o, "sens", 0).toInt()
                captureCallbacks = Json.num(o, "capture", 0).toInt(); netCalls = Json.num(o, "net", 0).toInt()
                highRegisterSkips = Json.num(o, "high", 0).toInt()
                adWaitSites = Json.num(o, "adWait", 0).toInt()
                runtimeCalls = Json.num(o, "rtCalls", 0).toInt()
                Json.arr(o["secDetails"]).forEach { secureDetails += it.toString() }
            }
        }
    }

    /** [extra] = the patched classes in a dex of their own, when the patched dex would pass 64K method / field refs. */
    class Result(val bytes: ByteArray?, val stats: Stats, val extra: ByteArray? = null)

    /** Framework call → CloneRt wrapper (screenshots). Matched by name + descriptor + receiver kind. */
    private class Redirect(val owner: String?, val kind: Int, val name: String, val desc: String, val rtName: String, val rtDesc: String, val bucket: String)

    private val SECURE_REDIRECTS = listOf(
        Redirect("Landroid/view/Window;", 0, "setFlags", "(II)V", "setFlags", "(Landroid/view/Window;II)V", "win"),
        Redirect("Landroid/view/Window;", 0, "addFlags", "(I)V", "addFlags", "(Landroid/view/Window;I)V", "win"),
        Redirect("Landroid/view/Window;", 0, "setAttributes", "(Landroid/view/WindowManager\$LayoutParams;)V", "setAttributes", "(Landroid/view/Window;Landroid/view/WindowManager\$LayoutParams;)V", "win"),
        Redirect("Landroid/view/WindowManager;", 0, "addView", "(Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "addView", "(Landroid/view/ViewManager;Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "win"),
        Redirect("Landroid/view/ViewManager;", 0, "addView", "(Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "addView", "(Landroid/view/ViewManager;Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "win"),
        Redirect("Landroid/view/WindowManager;", 0, "updateViewLayout", "(Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "updateViewLayout", "(Landroid/view/ViewManager;Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "win"),
        Redirect("Landroid/view/ViewManager;", 0, "updateViewLayout", "(Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "updateViewLayout", "(Landroid/view/ViewManager;Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V", "win"),
        Redirect(null, K_SURFACE, "setSecure", "(Z)V", "setSecure", "(Landroid/view/SurfaceView;Z)V", "surface"),
        Redirect(null, K_ACTIVITY, "setRecentsScreenshotEnabled", "(Z)V", "recents", "(Landroid/app/Activity;Z)V", "recents"),
        Redirect(null, K_VIEW, "setContentSensitivity", "(I)V", "contentSensitivity", "(Landroid/view/View;I)V", "sens"),
        Redirect(null, K_ACTIVITY, "registerScreenCaptureCallback", "(Ljava/util/concurrent/Executor;Landroid/app/Activity\$ScreenCaptureCallback;)V", "noCapture", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V", "capture"),
        Redirect(null, K_ACTIVITY, "unregisterScreenCaptureCallback", "(Landroid/app/Activity\$ScreenCaptureCallback;)V", "noCapture", "(Ljava/lang/Object;Ljava/lang/Object;)V", "capture"),
        Redirect("Landroid/view/WindowManager;", 0, "addScreenRecordingCallback", "(Ljava/util/concurrent/Executor;Ljava/util/function/Consumer;)I", "noRecording", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)I", "capture"),
        Redirect("Landroid/view/WindowManager;", 0, "removeScreenRecordingCallback", "(Ljava/util/function/Consumer;)V", "noRecording", "(Ljava/lang/Object;Ljava/lang/Object;)V", "capture"),
    )

    private val NET_REDIRECTS = listOf(
        Redirect("Ljava/net/URL;", 0, "openConnection", "()Ljava/net/URLConnection;", "open", "(Ljava/net/URL;)Ljava/net/URLConnection;", "net"),
        Redirect("Ljava/net/URL;", 0, "openConnection", "(Ljava/net/Proxy;)Ljava/net/URLConnection;", "open", "(Ljava/net/URL;Ljava/net/Proxy;)Ljava/net/URLConnection;", "net"),
        Redirect("Ljava/net/URL;", 0, "openStream", "()Ljava/io/InputStream;", "openStream", "(Ljava/net/URL;)Ljava/io/InputStream;", "net"),
        Redirect("Ljava/net/InetAddress;", 0, "getAllByName", "(Ljava/lang/String;)[Ljava/net/InetAddress;", "allByName", "(Ljava/lang/String;)[Ljava/net/InetAddress;", "net"),
        Redirect("Ljava/net/InetAddress;", 0, "getByName", "(Ljava/lang/String;)Ljava/net/InetAddress;", "byName", "(Ljava/lang/String;)Ljava/net/InetAddress;", "net"),
        Redirect(null, K_WEBVIEW, "loadUrl", "(Ljava/lang/String;)V", "loadUrl", "(Landroid/webkit/WebView;Ljava/lang/String;)V", "net"),
        Redirect(null, K_WEBVIEW, "loadUrl", "(Ljava/lang/String;Ljava/util/Map;)V", "loadUrl", "(Landroid/webkit/WebView;Ljava/lang/String;Ljava/util/Map;)V", "net"),
        Redirect(null, K_WEBVIEW, "loadDataWithBaseURL", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "loadDataWithBaseURL", "(Landroid/webkit/WebView;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "net"),
    )

    private fun ownerKind(owner: String, plan: Plan): Int = plan.kinds[owner] ?: frameworkKind(owner)

    /** Root bits of a framework class along its known framework super chain (TextView → K_TEXT | K_VIEW). */
    private fun frameworkKind(owner: String): Int {
        var k = 0
        var t: String? = owner
        var n = 0
        while (t != null && n++ < 12) { k = k or (ROOTS[t] ?: 0); t = FRAMEWORK_SUPERS[t] }
        return k
    }

    /**
     * v1.7.8 ad-wait redirects (research/19), applied only inside methods that load one of [Plan.adWaitIds]: the text goes
     * on screen through CloneRt, which hides it (and its emptied box) when it is an ad-wait text, and a dialog showing one
     * is not shown. Any other text or dialog passes through unchanged.
     */
    private val AD_WAIT_REDIRECTS = listOf(
        Redirect(null, K_TEXT, "setText", "(Ljava/lang/CharSequence;)V", "adText", "(Landroid/widget/TextView;Ljava/lang/CharSequence;)V", "adwait"),
        Redirect(null, K_TEXT, "setText", "(I)V", "adTextRes", "(Landroid/widget/TextView;I)V", "adwait"),
        Redirect(null, K_DIALOG, "show", "()V", "adDialogShow", "(Landroid/app/Dialog;)V", "adwait"),
        Redirect("Landroid/app/AlertDialog\$Builder;", 0, "show", "()Landroid/app/AlertDialog;", "adBuilderShow", "(Landroid/app/AlertDialog\$Builder;)Landroid/app/AlertDialog;", "adwait"),
    )

    /** The method loads one of the plan's ad-wait string ids (const / const/high16). */
    private fun loadsAdWaitId(ins: Iterable<Instruction>, plan: Plan): Boolean {
        if (!plan.removeAds || plan.adWaitIds.isEmpty()) return false
        for (i in ins) if ((i.opcode == Opcode.CONST || i.opcode == Opcode.CONST_HIGH16) && i is NarrowLiteralInstruction && i.narrowLiteral in plan.adWaitIds) return true
        return false
    }

    private val CLIPBOARD_REDIRECTS = listOf(
        Redirect("Landroid/content/ClipboardManager;", 0, "setPrimaryClip", "(Landroid/content/ClipData;)V", "clipSetPrimary", "(Landroid/content/ClipboardManager;Landroid/content/ClipData;)V", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "setText", "(Ljava/lang/CharSequence;)V", "clipSetText", "(Landroid/content/ClipboardManager;Ljava/lang/CharSequence;)V", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "getPrimaryClip", "()Landroid/content/ClipData;", "clipGetPrimary", "(Landroid/content/ClipboardManager;)Landroid/content/ClipData;", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "getPrimaryClipDescription", "()Landroid/content/ClipDescription;", "clipGetDescription", "(Landroid/content/ClipboardManager;)Landroid/content/ClipDescription;", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "hasPrimaryClip", "()Z", "clipHasPrimary", "(Landroid/content/ClipboardManager;)Z", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "getText", "()Ljava/lang/CharSequence;", "clipGetText", "(Landroid/content/ClipboardManager;)Ljava/lang/CharSequence;", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "clearPrimaryClip", "()V", "clipClearPrimary", "(Landroid/content/ClipboardManager;)V", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "addPrimaryClipChangedListener", "(Landroid/content/ClipboardManager\$OnPrimaryClipChangedListener;)V", "clipAddListener", "(Landroid/content/ClipboardManager;Landroid/content/ClipboardManager\$OnPrimaryClipChangedListener;)V", "rt"),
        Redirect("Landroid/content/ClipboardManager;", 0, "removePrimaryClipChangedListener", "(Landroid/content/ClipboardManager\$OnPrimaryClipChangedListener;)V", "clipRemoveListener", "(Landroid/content/ClipboardManager;Landroid/content/ClipboardManager\$OnPrimaryClipChangedListener;)V", "rt"),
    )

    private val SETTINGS_SECURE_STRING_REDIRECTS = listOf(
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getString", "(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;", "secureGetString", "(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;", "rt"),
    )

    private val SETTINGS_ALL_REDIRECTS = listOf(
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getString", "(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;", "secureGetString", "(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getInt", "(Landroid/content/ContentResolver;Ljava/lang/String;I)I", "secureGetInt", "(Landroid/content/ContentResolver;Ljava/lang/String;I)I", "rt"),
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getInt", "(Landroid/content/ContentResolver;Ljava/lang/String;)I", "secureGetInt", "(Landroid/content/ContentResolver;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getLong", "(Landroid/content/ContentResolver;Ljava/lang/String;J)J", "secureGetLong", "(Landroid/content/ContentResolver;Ljava/lang/String;J)J", "rt"),
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getLong", "(Landroid/content/ContentResolver;Ljava/lang/String;)J", "secureGetLong", "(Landroid/content/ContentResolver;Ljava/lang/String;)J", "rt"),
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;F)F", "secureGetFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;F)F", "rt"),
        Redirect("Landroid/provider/Settings\$Secure;", 0, "getFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;)F", "secureGetFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;)F", "rt"),
        Redirect("Landroid/provider/Settings\$Global;", 0, "getString", "(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;", "globalGetString", "(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/provider/Settings\$Global;", 0, "getInt", "(Landroid/content/ContentResolver;Ljava/lang/String;I)I", "globalGetInt", "(Landroid/content/ContentResolver;Ljava/lang/String;I)I", "rt"),
        Redirect("Landroid/provider/Settings\$Global;", 0, "getInt", "(Landroid/content/ContentResolver;Ljava/lang/String;)I", "globalGetInt", "(Landroid/content/ContentResolver;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/provider/Settings\$Global;", 0, "getLong", "(Landroid/content/ContentResolver;Ljava/lang/String;J)J", "globalGetLong", "(Landroid/content/ContentResolver;Ljava/lang/String;J)J", "rt"),
        Redirect("Landroid/provider/Settings\$Global;", 0, "getLong", "(Landroid/content/ContentResolver;Ljava/lang/String;)J", "globalGetLong", "(Landroid/content/ContentResolver;Ljava/lang/String;)J", "rt"),
        Redirect("Landroid/provider/Settings\$Global;", 0, "getFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;F)F", "globalGetFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;F)F", "rt"),
        Redirect("Landroid/provider/Settings\$Global;", 0, "getFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;)F", "globalGetFloat", "(Landroid/content/ContentResolver;Ljava/lang/String;)F", "rt"),
    )

    private val VPN_REDIRECTS = listOf(
        Redirect("Landroid/net/NetworkCapabilities;", 0, "hasTransport", "(I)Z", "ncHasTransport", "(Landroid/net/NetworkCapabilities;I)Z", "rt"),
        Redirect("Landroid/net/NetworkCapabilities;", 0, "hasCapability", "(I)Z", "ncHasCapability", "(Landroid/net/NetworkCapabilities;I)Z", "rt"),
        Redirect("Landroid/net/ConnectivityManager;", 0, "getNetworkInfo", "(I)Landroid/net/NetworkInfo;", "cmGetNetworkInfo", "(Landroid/net/ConnectivityManager;I)Landroid/net/NetworkInfo;", "rt"),
    )

    private val MOCK_LOC_REDIRECTS = listOf(
        Redirect("Landroid/location/Location;", 0, "isFromMockProvider", "()Z", "locIsFromMockProvider", "(Landroid/location/Location;)Z", "rt"),
        Redirect("Landroid/location/Location;", 0, "isMock", "()Z", "locIsMock", "(Landroid/location/Location;)Z", "rt"),
    )

    private val VIBRATION_REDIRECTS = listOf(
        Redirect("Landroid/os/Vibrator;", 0, "hasVibrator", "()Z", "vibHas", "(Landroid/os/Vibrator;)Z", "rt"),
        Redirect("Landroid/os/Vibrator;", 0, "vibrate", "(J)V", "vibNoop", "(Landroid/os/Vibrator;J)V", "rt"),
        Redirect("Landroid/os/Vibrator;", 0, "vibrate", "([JI)V", "vibNoop", "(Landroid/os/Vibrator;[JI)V", "rt"),
        Redirect("Landroid/os/Vibrator;", 0, "vibrate", "(JLandroid/media/AudioAttributes;)V", "vibNoop", "(Landroid/os/Vibrator;JLjava/lang/Object;)V", "rt"),
        Redirect("Landroid/os/Vibrator;", 0, "vibrate", "([JILandroid/media/AudioAttributes;)V", "vibNoop", "(Landroid/os/Vibrator;[JILjava/lang/Object;)V", "rt"),
        Redirect("Landroid/os/Vibrator;", 0, "vibrate", "(Landroid/os/VibrationEffect;)V", "vibNoop", "(Landroid/os/Vibrator;Ljava/lang/Object;)V", "rt"),
        Redirect("Landroid/os/Vibrator;", 0, "vibrate", "(Landroid/os/VibrationEffect;Landroid/media/AudioAttributes;)V", "vibNoop", "(Landroid/os/Vibrator;Ljava/lang/Object;Ljava/lang/Object;)V", "rt"),
        Redirect("Landroid/os/Vibrator;", 0, "vibrate", "(Landroid/os/VibrationEffect;Landroid/os/VibrationAttributes;)V", "vibNoop", "(Landroid/os/Vibrator;Ljava/lang/Object;Ljava/lang/Object;)V", "rt"),
        Redirect(null, K_VIEW, "performHapticFeedback", "(I)Z", "hapticNoop", "(Landroid/view/View;I)Z", "rt"),
        Redirect(null, K_VIEW, "performHapticFeedback", "(II)Z", "hapticNoop", "(Landroid/view/View;II)Z", "rt"),
    )

    private val WAKELOCK_REDIRECTS = listOf(
        Redirect("Landroid/os/PowerManager\$WakeLock;", 0, "acquire", "()V", "wlAcquire", "(Landroid/os/PowerManager\$WakeLock;)V", "rt"),
        Redirect("Landroid/os/PowerManager\$WakeLock;", 0, "acquire", "(J)V", "wlAcquire", "(Landroid/os/PowerManager\$WakeLock;J)V", "rt"),
        Redirect("Landroid/os/PowerManager\$WakeLock;", 0, "release", "()V", "wlRelease", "(Landroid/os/PowerManager\$WakeLock;)V", "rt"),
        Redirect("Landroid/os/PowerManager\$WakeLock;", 0, "release", "(I)V", "wlRelease", "(Landroid/os/PowerManager\$WakeLock;I)V", "rt"),
        Redirect("Landroid/os/PowerManager\$WakeLock;", 0, "isHeld", "()Z", "wlIsHeld", "(Landroid/os/PowerManager\$WakeLock;)Z", "rt"),
    )

    private val WEBVIEW_UA_REDIRECTS = listOf(
        Redirect("Landroid/webkit/WebSettings;", 0, "setUserAgentString", "(Ljava/lang/String;)V", "webSetUserAgent", "(Landroid/webkit/WebSettings;Ljava/lang/String;)V", "rt"),
        Redirect("Landroid/webkit/WebSettings;", 0, "getUserAgentString", "()Ljava/lang/String;", "webGetUserAgent", "(Landroid/webkit/WebSettings;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/webkit/WebSettings;", 0, "getDefaultUserAgent", "(Landroid/content/Context;)Ljava/lang/String;", "webGetDefaultUserAgent", "(Landroid/content/Context;)Ljava/lang/String;", "rt"),
    )

    private val FAKE_LOC_REDIRECTS = listOf(
        Redirect("Landroid/location/Location;", 0, "getLatitude", "()D", "locGetLatitude", "(Landroid/location/Location;)D", "rt"),
        Redirect("Landroid/location/Location;", 0, "getLongitude", "()D", "locGetLongitude", "(Landroid/location/Location;)D", "rt"),
        Redirect("Landroid/location/LocationManager;", 0, "getLastKnownLocation", "(Ljava/lang/String;)Landroid/location/Location;", "lmGetLastKnownLocation", "(Landroid/location/LocationManager;Ljava/lang/String;)Landroid/location/Location;", "rt"),
    )

    // v2.8.0 redirect tables
    private val INSTALLER_REDIRECTS = listOf(
        Redirect("Landroid/content/pm/PackageManager;", 0, "getInstallerPackageName", "(Ljava/lang/String;)Ljava/lang/String;", "pmGetInstallerPackageName", "(Landroid/content/pm/PackageManager;Ljava/lang/String;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/content/pm/PackageManager;", 0, "getInstallSourceInfo", "(Ljava/lang/String;)Landroid/content/pm/InstallSourceInfo;", "pmGetInstallSourceInfo", "(Landroid/content/pm/PackageManager;Ljava/lang/String;)Landroid/content/pm/InstallSourceInfo;", "rt"),
    )

    private val ACCESSIBILITY_REDIRECTS = listOf(
        Redirect("Landroid/view/accessibility/AccessibilityManager;", 0, "isEnabled", "()Z", "accIsEnabled", "(Landroid/view/accessibility/AccessibilityManager;)Z", "rt"),
        Redirect("Landroid/view/accessibility/AccessibilityManager;", 0, "isTouchExplorationEnabled", "()Z", "accIsTouchExplorationEnabled", "(Landroid/view/accessibility/AccessibilityManager;)Z", "rt"),
        Redirect("Landroid/view/accessibility/AccessibilityManager;", 0, "getEnabledAccessibilityServiceList", "(I)Ljava/util/List;", "accGetEnabledList", "(Landroid/view/accessibility/AccessibilityManager;I)Ljava/util/List;", "rt"),
        Redirect("Landroid/view/accessibility/AccessibilityManager;", 0, "getInstalledAccessibilityServiceList", "()Ljava/util/List;", "accGetInstalledList", "(Landroid/view/accessibility/AccessibilityManager;)Ljava/util/List;", "rt"),
    )

    private val BATTERY_REDIRECTS = listOf(
        Redirect("Landroid/os/BatteryManager;", 0, "getIntProperty", "(I)I", "batGetIntProperty", "(Landroid/os/BatteryManager;I)I", "rt"),
        Redirect("Landroid/os/BatteryManager;", 0, "isCharging", "()Z", "batIsCharging", "(Landroid/os/BatteryManager;)Z", "rt"),
        Redirect("Landroid/content/Intent;", 0, "getIntExtra", "(Ljava/lang/String;I)I", "intentGetIntExtra", "(Landroid/content/Intent;Ljava/lang/String;I)I", "rt"),
    )

    private val OPERATOR_REDIRECTS = listOf(
        Redirect("Landroid/telephony/TelephonyManager;", 0, "getSimOperator", "()Ljava/lang/String;", "telGetSimOperator", "(Landroid/telephony/TelephonyManager;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/telephony/TelephonyManager;", 0, "getNetworkOperator", "()Ljava/lang/String;", "telGetNetworkOperator", "(Landroid/telephony/TelephonyManager;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/telephony/TelephonyManager;", 0, "getSimOperatorName", "()Ljava/lang/String;", "telGetSimOperatorName", "(Landroid/telephony/TelephonyManager;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/telephony/TelephonyManager;", 0, "getNetworkOperatorName", "()Ljava/lang/String;", "telGetNetworkOperatorName", "(Landroid/telephony/TelephonyManager;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/telephony/TelephonyManager;", 0, "getSimCountryIso", "()Ljava/lang/String;", "telGetSimCountryIso", "(Landroid/telephony/TelephonyManager;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/telephony/TelephonyManager;", 0, "getNetworkCountryIso", "()Ljava/lang/String;", "telGetNetworkCountryIso", "(Landroid/telephony/TelephonyManager;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/telephony/TelephonyManager;", 0, "getSimState", "()I", "telGetSimState", "(Landroid/telephony/TelephonyManager;)I", "rt"),
    )

    private val WIFI_REDIRECTS = listOf(
        Redirect("Landroid/net/wifi/WifiInfo;", 0, "getSSID", "()Ljava/lang/String;", "wifiGetSSID", "(Landroid/net/wifi/WifiInfo;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/net/wifi/WifiInfo;", 0, "getBSSID", "()Ljava/lang/String;", "wifiGetBSSID", "(Landroid/net/wifi/WifiInfo;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/net/wifi/WifiInfo;", 0, "getMacAddress", "()Ljava/lang/String;", "wifiGetMacAddress", "(Landroid/net/wifi/WifiInfo;)Ljava/lang/String;", "rt"),
        Redirect("Landroid/net/wifi/WifiInfo;", 0, "getNetworkId", "()I", "wifiGetNetworkId", "(Landroid/net/wifi/WifiInfo;)I", "rt"),
        Redirect("Landroid/net/wifi/WifiManager;", 0, "getScanResults", "()Ljava/util/List;", "wifiGetScanResults", "(Landroid/net/wifi/WifiManager;)Ljava/util/List;", "rt"),
        Redirect("Landroid/net/wifi/WifiManager;", 0, "getConfiguredNetworks", "()Ljava/util/List;", "wifiGetConfiguredNetworks", "(Landroid/net/wifi/WifiManager;)Ljava/util/List;", "rt"),
    )

    private val TIME_REDIRECTS = listOf(
        Redirect("Ljava/lang/System;", 0, "currentTimeMillis", "()J", "timeNow", "()J", "rt"),
        Redirect("Ljava/util/Calendar;", 0, "getInstance", "()Ljava/util/Calendar;", "calNow", "()Ljava/util/Calendar;", "rt"),
        Redirect("Ljava/util/Calendar;", 0, "getInstance", "(Ljava/util/TimeZone;)Ljava/util/Calendar;", "calNow", "(Ljava/util/TimeZone;)Ljava/util/Calendar;", "rt"),
        Redirect("Ljava/util/Calendar;", 0, "getInstance", "(Ljava/util/Locale;)Ljava/util/Calendar;", "calNow", "(Ljava/util/Locale;)Ljava/util/Calendar;", "rt"),
        Redirect("Ljava/util/Calendar;", 0, "getInstance", "(Ljava/util/TimeZone;Ljava/util/Locale;)Ljava/util/Calendar;", "calNow", "(Ljava/util/TimeZone;Ljava/util/Locale;)Ljava/util/Calendar;", "rt"),
    )

    private val LOGCAT_REDIRECTS = listOf(
        Redirect("Landroid/util/Log;", 0, "v", "(Ljava/lang/String;Ljava/lang/String;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "v", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "d", "(Ljava/lang/String;Ljava/lang/String;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "d", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "i", "(Ljava/lang/String;Ljava/lang/String;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "i", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "w", "(Ljava/lang/String;Ljava/lang/String;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "w", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "w", "(Ljava/lang/String;Ljava/lang/Throwable;)I", "logZero", "(Ljava/lang/String;Ljava/lang/Throwable;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "e", "(Ljava/lang/String;Ljava/lang/String;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "e", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "wtf", "(Ljava/lang/String;Ljava/lang/String;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "wtf", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "logZero", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "println", "(ILjava/lang/String;Ljava/lang/String;)I", "logPrintlnZero", "(ILjava/lang/String;Ljava/lang/String;)I", "rt"),
        Redirect("Landroid/util/Log;", 0, "isLoggable", "(Ljava/lang/String;I)Z", "logIsLoggable", "(Ljava/lang/String;I)Z", "rt"),
    )

    private val PROXY_PROPS_REDIRECTS = listOf(
        Redirect("Ljava/lang/System;", 0, "getProperty", "(Ljava/lang/String;)Ljava/lang/String;", "sysGetProperty", "(Ljava/lang/String;)Ljava/lang/String;", "rt"),
        Redirect("Ljava/lang/System;", 0, "getProperty", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", "sysGetProperty", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", "rt"),
    )

    private val SENTRY_REDIRECTS = listOf(
        Redirect("Lio/sentry/Sentry;", 0, "init", "()V", "sentryNoop", "()V", "rt"),
        Redirect("Lio/sentry/Sentry;", 0, "init", "(Ljava/lang/String;)V", "sentryNoop", "(Ljava/lang/Object;)V", "rt"),
        Redirect("Lio/sentry/Sentry;", 0, "init", "(Lio/sentry/Sentry\$OptionsConfiguration;)V", "sentryNoop", "(Ljava/lang/Object;)V", "rt"),
        Redirect("Lio/sentry/Sentry;", 0, "init", "(Lio/sentry/Sentry\$OptionsConfiguration;Z)V", "sentryNoop", "(Ljava/lang/Object;Z)V", "rt"),
        Redirect("Lio/sentry/Sentry;", 0, "init", "(Lio/sentry/SentryOptions;)V", "sentryNoop", "(Ljava/lang/Object;)V", "rt"),
        Redirect("Lio/sentry/Sentry;", 0, "isEnabled", "()Z", "sentryIsEnabled", "()Z", "rt"),
        Redirect("Lio/sentry/android/core/SentryAndroid;", 0, "init", "(Landroid/content/Context;)V", "sentryNoop", "(Ljava/lang/Object;)V", "rt"),
        Redirect("Lio/sentry/android/core/SentryAndroid;", 0, "init", "(Landroid/content/Context;Lio/sentry/ILogger;)V", "sentryNoop", "(Ljava/lang/Object;Ljava/lang/Object;)V", "rt"),
        Redirect("Lio/sentry/android/core/SentryAndroid;", 0, "init", "(Landroid/content/Context;Lio/sentry/Sentry\$OptionsConfiguration;)V", "sentryNoop", "(Ljava/lang/Object;Ljava/lang/Object;)V", "rt"),
        Redirect("Lio/sentry/android/core/SentryAndroid;", 0, "init", "(Landroid/content/Context;Lio/sentry/ILogger;Lio/sentry/Sentry\$OptionsConfiguration;)V", "sentryNoop", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V", "rt"),
    )

    private val AUDIO_FOCUS_REDIRECTS = listOf(
        Redirect("Landroid/media/AudioManager;", 0, "requestAudioFocus", "(Landroid/media/AudioManager\$OnAudioFocusChangeListener;II)I", "amRequestFocus", "(Landroid/media/AudioManager;Landroid/media/AudioManager\$OnAudioFocusChangeListener;II)I", "rt"),
        Redirect("Landroid/media/AudioManager;", 0, "requestAudioFocus", "(Landroid/media/AudioFocusRequest;)I", "amRequestFocus", "(Landroid/media/AudioManager;Landroid/media/AudioFocusRequest;)I", "rt"),
        Redirect("Landroid/media/AudioManager;", 0, "abandonAudioFocus", "(Landroid/media/AudioManager\$OnAudioFocusChangeListener;)I", "amAbandonFocus", "(Landroid/media/AudioManager;Landroid/media/AudioManager\$OnAudioFocusChangeListener;)I", "rt"),
        Redirect("Landroid/media/AudioManager;", 0, "abandonAudioFocusRequest", "(Landroid/media/AudioFocusRequest;)I", "amAbandonFocusRequest", "(Landroid/media/AudioManager;Landroid/media/AudioFocusRequest;)I", "rt"),
    )

    private val WEBVIEW_JS_REDIRECTS = listOf(
        Redirect("Landroid/webkit/WebSettings;", 0, "setJavaScriptEnabled", "(Z)V", "webSetJsEnabled", "(Landroid/webkit/WebSettings;Z)V", "rt"),
    )

    private val PLAY_STORE_REDIRECTS = listOf(
        Redirect(null, K_ACTIVITY, "startActivity", "(Landroid/content/Intent;)V", "actStartActivity", "(Landroid/app/Activity;Landroid/content/Intent;)V", "rt"),
        Redirect(null, K_ACTIVITY, "startActivity", "(Landroid/content/Intent;Landroid/os/Bundle;)V", "actStartActivity", "(Landroid/app/Activity;Landroid/content/Intent;Landroid/os/Bundle;)V", "rt"),
        Redirect(null, K_ACTIVITY, "startActivityForResult", "(Landroid/content/Intent;I)V", "actStartActivityForResult", "(Landroid/app/Activity;Landroid/content/Intent;I)V", "rt"),
        Redirect(null, K_ACTIVITY, "startActivityForResult", "(Landroid/content/Intent;ILandroid/os/Bundle;)V", "actStartActivityForResult", "(Landroid/app/Activity;Landroid/content/Intent;ILandroid/os/Bundle;)V", "rt"),
        Redirect("Landroid/content/Context;", 0, "startActivity", "(Landroid/content/Intent;)V", "ctxStartActivity", "(Landroid/content/Context;Landroid/content/Intent;)V", "rt"),
        Redirect("Landroid/content/Context;", 0, "startActivity", "(Landroid/content/Intent;Landroid/os/Bundle;)V", "ctxStartActivity", "(Landroid/content/Context;Landroid/content/Intent;Landroid/os/Bundle;)V", "rt"),
    )

    private fun redirectFor(ref: MethodReference, plan: Plan, adWait: Boolean = false): Redirect? {
        val name = ref.name
        val d = "(" + ref.parameterTypes.joinToString("") + ")" + ref.returnType
        val lists = ArrayList<Redirect>(96)
        if (plan.allowShots) lists += SECURE_REDIRECTS
        if (plan.removeAds) lists += NET_REDIRECTS
        if (adWait) lists += AD_WAIT_REDIRECTS
        if (plan.privateClipboard) lists += CLIPBOARD_REDIRECTS
        if (plan.hideDevOptions || plan.hideMockLocation) lists += SETTINGS_ALL_REDIRECTS
        else if (plan.spoofAndroidId) lists += SETTINGS_SECURE_STRING_REDIRECTS
        if (plan.hideVpn) lists += VPN_REDIRECTS
        if (plan.hideMockLocation) lists += MOCK_LOC_REDIRECTS
        if (plan.disableVibration) lists += VIBRATION_REDIRECTS
        if (plan.blockWakeLocks) lists += WAKELOCK_REDIRECTS
        if (plan.webViewUserAgent) lists += WEBVIEW_UA_REDIRECTS
        if (plan.fakeLocation) lists += FAKE_LOC_REDIRECTS
        if (plan.spoofInstaller) lists += INSTALLER_REDIRECTS
        if (plan.hideAccessibility) lists += ACCESSIBILITY_REDIRECTS
        if (plan.fakeBattery) lists += BATTERY_REDIRECTS
        if (plan.fakeOperator) lists += OPERATOR_REDIRECTS
        if (plan.hideWifiInfo) lists += WIFI_REDIRECTS
        if (plan.fakeTime) lists += TIME_REDIRECTS
        if (plan.disableLogcat) lists += LOGCAT_REDIRECTS
        if (plan.hideProxyProps) lists += PROXY_PROPS_REDIRECTS
        if (plan.disableSentry) lists += SENTRY_REDIRECTS
        if (plan.disableAudioFocus) lists += AUDIO_FOCUS_REDIRECTS
        if (plan.disableWebJs) lists += WEBVIEW_JS_REDIRECTS
        if (plan.blockPlayStore) lists += PLAY_STORE_REDIRECTS
        for (r in lists) {
            if (r.name != name || r.desc != d) continue
            if (r.owner != null) { if (ref.definingClass == r.owner) return r; continue }
            if (ownerKind(ref.definingClass, plan) and r.kind != 0) return r
        }
        return null
    }

    /** Patches one dex. Returns null bytes when nothing changed (the dex is kept byte-for-byte). */
    fun patch(b: ByteArray, plan: Plan): Result {
        val stats = Stats()
        if (!plan.any) return Result(null, stats)
        val dex = open(b)
        val out = ArrayList<ClassDef>(dex.classes.size)
        val touched = HashSet<String>()
        var changed = false
        for (c in dex.classes) {
            if (c.type.startsWith(OWN_PKG)) { out += c; continue }
            var classChanged = false
            val methods = ArrayList<Method>()
            for (m in c.methods) {
                val nm = runCatching { patchMethod(c, m, plan, stats) }.getOrNull()
                if (nm != null) { methods += nm; classChanged = true } else methods += m
            }
            if (classChanged) {
                changed = true; touched += c.type
                out += ImmutableClassDef(c.type, c.accessFlags, c.superclass, c.interfaces, c.sourceFile, c.annotations,
                    c.staticFields, c.instanceFields, methods.filter { isDirect(it) }, methods.filter { !isDirect(it) })
            } else out += c
        }
        if (!changed) return Result(null, stats)
        return try {
            Result(write(dex.opcodes, out, b.size), stats)
        } catch (t: Throwable) {
            // A full dex (64K method refs) can overflow with the new CloneRt references: the patched classes then move
            // to a dex of their own and the original keeps the rest (multidex resolves classes across dex files).
            val rest = out.filter { it.type !in touched }
            val moved = out.filter { it.type in touched }
            Result(write(dex.opcodes, rest, b.size), stats, write(dex.opcodes, moved, 64 * 1024))
        }
    }

    private fun write(op: Opcodes, classes: List<ClassDef>, size: Int): ByteArray {
        val pool = DexPool(op)
        for (c in classes) pool.internClass(c)
        val store = MemoryDataStore(size + (size shr 3))
        pool.writeTo(store)
        return store.data.copyOf(store.size)
    }

    /** Out-of-process entry: writes [output] (and [output].extra when the patched classes needed a dex of their own). */
    fun patchFile(input: File, output: File, planJson: String): String {
        val r = patch(input.readBytes(), Plan.fromJson(planJson))
        if (r.bytes != null) output.writeBytes(r.bytes) else output.delete()
        val ex = File(output.path + ".extra")
        if (r.extra != null) ex.writeBytes(r.extra) else ex.delete()
        return r.stats.toJson()
    }

    private fun isDirect(m: Method) = AccessFlags.STATIC.isSet(m.accessFlags) || AccessFlags.PRIVATE.isSet(m.accessFlags) || m.name == "<init>" || m.name == "<clinit>"

    private fun patchMethod(c: ClassDef, m: Method, plan: Plan, stats: Stats): Method? {
        val impl = m.implementation ?: return null
        if (AccessFlags.ABSTRACT.isSet(m.accessFlags) || AccessFlags.NATIVE.isSet(m.accessFlags)) return null
        if (m.name == "<init>" || m.name == "<clinit>") return rewriteCalls(m, plan, stats)
        if (plan.removeAds) adBody(c, m, plan, stats)?.let { return it }
        return rewriteCalls(m, plan, stats)
    }

    // ---- ads: new method bodies ---------------------------------------------------------------------------------

    private fun paramRegs(m: Method): Int {
        var n = if (AccessFlags.STATIC.isSet(m.accessFlags)) 0 else 1
        for (p in m.parameterTypes) n += if (p == "J" || p == "D") 2 else 1
        return n
    }

    /** Register of parameter [i] (0-based, not counting `this`) in a new body with [temps] scratch registers. */
    private fun paramReg(m: Method, i: Int, temps: Int): Int {
        var r = temps + if (AccessFlags.STATIC.isSet(m.accessFlags)) 0 else 1
        for (k in 0 until i) r += if (m.parameterTypes[k] == "J" || m.parameterTypes[k] == "D") 2 else 1
        return r
    }

    private fun rtRef(name: String, params: List<String>, ret: String) = ImmutableMethodReference(RT, name, params, ret)

    private fun body(m: Method, build: (MutableMethodImplementation, Int) -> Unit): Method {
        val temps = 4
        val impl = MutableMethodImplementation(temps + paramRegs(m))
        build(impl, temps)
        when (m.returnType) {
            "V" -> impl.addInstruction(BuilderInstruction10x(Opcode.RETURN_VOID))
            "Z", "I", "B", "S", "C", "F" -> { impl.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 0, 0)); impl.addInstruction(BuilderInstruction11x(Opcode.RETURN, 0)) }
            "J", "D" -> { impl.addInstruction(BuilderInstruction21s(Opcode.CONST_WIDE_16, 0, 0)); impl.addInstruction(BuilderInstruction11x(Opcode.RETURN_WIDE, 0)) }
            else -> { impl.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 0, 0)); impl.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 0)) }
        }
        return ImmutableMethod(m.definingClass, m.name, m.parameters, m.returnType, m.accessFlags, m.annotations, m.hiddenApiRestrictions, impl)
    }

    private fun str(impl: MutableMethodImplementation, reg: Int, s: String?) {
        if (s == null) impl.addInstruction(BuilderInstruction11n(Opcode.CONST_4, reg, 0))
        else impl.addInstruction(BuilderInstruction21c(Opcode.CONST_STRING, reg, ImmutableStringReference(s)))
    }

    private fun moveObj(impl: MutableMethodImplementation, to: Int, from: Int) = impl.addInstruction(BuilderInstruction22x(Opcode.MOVE_OBJECT_FROM16, to, from))

    private fun call3(impl: MutableMethodImplementation, name: String) =
        impl.addInstruction(BuilderInstruction35c(Opcode.INVOKE_STATIC, 3, 0, 1, 2, 0, 0,
            rtRef(name, listOf("Ljava/lang/Object;", "Ljava/lang/String;", "Ljava/lang/String;"), "V")))

    /** Index of the listener parameter: the last reference parameter that is not a framework / String / request type. */
    private fun listenerParam(m: Method): Int? {
        val ps = m.parameterTypes.map { it.toString() }
        for (i in ps.indices.reversed()) {
            val p = ps[i]
            if (!p.startsWith("L")) continue
            if (p.startsWith("Ljava/") || p.startsWith("Landroid/") || p.startsWith("Lkotlin/")) continue
            val listenerish = p.contains("Listener") || p.contains("Callback") || p.contains("Handler")
            if (!listenerish && (p.contains("Request") || p.contains("Options") || p.contains("Config") || p.contains("Settings") || p.contains("Param"))) continue
            return i
        }
        return null
    }

    private fun firstStringParam(m: Method): Int? = m.parameterTypes.indexOfFirst { it == "Ljava/lang/String;" }.takeIf { it >= 0 }

    private fun adBody(c: ClassDef, m: Method, plan: Plan, stats: Stats): Method? {
        val k = key(c.type, m.name, desc(m))
        val static = AccessFlags.STATIC.isSet(m.accessFlags)
        // 1. AdMob full-screen load (also obfuscated): LoadAdError through the load callback
        plan.admobLoads[k]?.let { a ->
            note(stats, "admob", "${c.type}->${m.name} load → ${a.fail}(${a.err})")
            return body(m) { impl, t ->
                moveObj(impl, 0, paramReg(m, m.parameterTypes.size - 1, t)); str(impl, 1, a.fail); str(impl, 2, a.err)
                call3(impl, "failLoad")
            }
        }
        // 2. AdMob banner (BaseAdView.loadAd, also obfuscated): collapse the view
        if (k in plan.admobViews) {
            note(stats, "admob", "${c.type}->${m.name} banner → collapsed")
            return body(m) { impl, t -> moveObj(impl, 0, t); str(impl, 1, AdRules.VIEW_FAIL)
                impl.addInstruction(BuilderInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, rtRef("collapse", listOf("Ljava/lang/Object;", "Ljava/lang/String;"), "V"))) }
        }
        // 3. named entry points of known SDKs
        val named = AdRules.NAMED.firstOrNull { it.cls == c.type && it.method == m.name }
        val net = AdRules.networkOfClass(c.type)
        val kind: AdRules.Kind
        val fail: String
        val netId: String
        if (named != null) { kind = named.kind; netId = named.network; fail = named.fail ?: when (kind) {
            AdRules.Kind.SHOW -> AdRules.SHOW_FAIL; AdRules.Kind.VIEW -> AdRules.VIEW_FAIL; else -> AdRules.LOAD_FAIL } }
        else {
            if (net == null || AccessFlags.SYNTHETIC.isSet(m.accessFlags) || AccessFlags.BRIDGE.isSet(m.accessFlags)) return null
            if (!AccessFlags.PUBLIC.isSet(m.accessFlags) || !AccessFlags.PUBLIC.isSet(c.accessFlags)) return null
            netId = net.id
            when {
                m.name in AdRules.LOAD_NAMES && m.returnType == "V" -> { kind = if ((plan.kinds[c.type] ?: 0) and K_VIEW != 0) AdRules.Kind.VIEW else AdRules.Kind.LOAD; fail = if (kind == AdRules.Kind.VIEW) AdRules.VIEW_FAIL else AdRules.LOAD_FAIL }
                m.name in AdRules.SHOW_NAMES && m.returnType == "V" -> { kind = AdRules.Kind.SHOW; fail = AdRules.SHOW_FAIL }
                m.name in AdRules.READY_NAMES && m.returnType == "Z" -> { kind = AdRules.Kind.READY; fail = "" }
                else -> return null
            }
        }
        val hintIdx = firstStringParam(m)
        val built: Method = when (kind) {
            AdRules.Kind.READY, AdRules.Kind.NOOP -> body(m) { _, _ -> }
            AdRules.Kind.VIEW -> if (static) return null else body(m) { impl, t ->
                moveObj(impl, 0, t); str(impl, 1, fail)
                impl.addInstruction(BuilderInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, rtRef("collapse", listOf("Ljava/lang/Object;", "Ljava/lang/String;"), "V")))
            }
            AdRules.Kind.REMEMBER -> {
                val li = listenerParam(m) ?: return null
                body(m) { impl, t -> moveObj(impl, 0, paramReg(m, li, t))
                    impl.addInstruction(BuilderInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, rtRef("remember", listOf("Ljava/lang/Object;"), "V"))) }
            }
            AdRules.Kind.REMEMBERED_LOAD -> body(m) { impl, t ->
                str(impl, 0, fail); if (hintIdx != null) moveObj(impl, 1, paramReg(m, hintIdx, t)) else str(impl, 1, null)
                impl.addInstruction(BuilderInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, rtRef("failRemembered", listOf("Ljava/lang/String;", "Ljava/lang/String;"), "V")))
            }
            AdRules.Kind.LOAD, AdRules.Kind.SHOW -> {
                val li = listenerParam(m)
                if (static && li == null) body(m) { _, _ -> }
                else body(m) { impl, t ->
                    if (li != null) moveObj(impl, 0, paramReg(m, li, t)) else moveObj(impl, 0, t)
                    str(impl, 1, fail)
                    if (hintIdx != null) moveObj(impl, 2, paramReg(m, hintIdx, t)) else str(impl, 2, null)
                    call3(impl, if (li != null) "failNamed" else "failFields")
                }
            }
        }
        note(stats, netId, "${c.type}->${m.name}${desc(m)} ${kind.name.lowercase()}")
        return built
    }

    private fun note(stats: Stats, net: String, detail: String) { stats.adPatched.merge(net, 1, Int::plus); stats.adDetails += detail }

    // ---- call-site rewrites (screenshots + ad hosts) ------------------------------------------------------------

    private fun regsOf(i: Instruction): IntArray = when (i) {
        is FiveRegisterInstruction -> intArrayOf(i.registerC, i.registerD, i.registerE, i.registerF, i.registerG).copyOf(i.registerCount)
        is RegisterRangeInstruction -> IntArray(i.registerCount) { i.startRegister + it }
        is ThreeRegisterInstruction -> intArrayOf(i.registerA, i.registerB, i.registerC)
        is TwoRegisterInstruction -> intArrayOf(i.registerA, i.registerB)
        is OneRegisterInstruction -> intArrayOf(i.registerA)
        else -> IntArray(0)
    }

    private fun rewriteCalls(m: Method, plan: Plan, stats: Stats): Method? {
        val impl0 = m.implementation ?: return null
        val list = impl0.instructions.toList()
        val adWait = loadsAdWaitId(list, plan)
        // fast reject: no interesting reference in this method
        var interesting = false
        for (i in list) {
            if (i is ReferenceInstruction) {
                val r = i.reference
                if (r is MethodReference && isInvoke(i.opcode) && redirectFor(r, plan, adWait) != null) { interesting = true; break }
                if (plan.allowShots && r is FieldReference && i.opcode == Opcode.IPUT && r.definingClass == "Landroid/view/WindowManager\$LayoutParams;" && r.name == "flags") { interesting = true; break }
            }
        }
        if (!interesting) return null
        val impl = MutableMethodImplementation(impl0)
        var idx = 0
        var changed = false
        while (idx < impl.instructions.size) {
            val ins = impl.instructions[idx]
            if (ins is ReferenceInstruction) {
                val r = ins.reference
                if (r is MethodReference && isInvoke(ins.opcode)) {
                    val rd = redirectFor(r, plan, adWait)
                    if (rd != null) {
                        val params = paramTypesOf(rd.rtDesc)
                        val ret = rd.rtDesc.substringAfter(')')
                        val nref = rtRef(rd.rtName, params, ret)
                        val replacement = when (ins) {
                            is FiveRegisterInstruction -> BuilderInstruction35c(Opcode.INVOKE_STATIC, ins.registerCount, ins.registerC, ins.registerD, ins.registerE, ins.registerF, ins.registerG, nref)
                            is RegisterRangeInstruction -> BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, ins.startRegister, ins.registerCount, nref)
                            else -> null
                        }
                        if (replacement != null) {
                            val five = ins as? FiveRegisterInstruction
                            if (rd.bucket == "win" && (rd.name == "setFlags" || rd.name == "addFlags")) {
                                // setFlags(flags, mask): the value bit first; the mask's bit only when it has its own register
                                if (clearConst(impl, idx, five?.registerD, stats) && rd.name == "setFlags" && five != null && five.registerE != five.registerD)
                                    clearConst(impl, idx, five.registerE, stats)
                            }
                            if (rd.bucket == "surface" && five != null) clearConst(impl, idx, five.registerD, stats, bit = 1)
                            impl.replaceInstruction(idx, replacement)
                            changed = true
                            when (rd.bucket) {
                                "win" -> stats.windowCalls++; "surface" -> stats.surfaceSecure++; "recents" -> stats.recents++
                                "sens" -> stats.sensitivity++; "capture" -> stats.captureCallbacks++; "net" -> stats.netCalls++
                                "adwait" -> { stats.adWaitSites++; if (stats.adDetails.size < 200) stats.adDetails += "ad-wait ${m.definingClass}->${m.name}: ${r.definingClass}->${r.name}" }
                                "rt" -> stats.runtimeCalls++
                            }
                            if (rd.bucket != "net" && rd.bucket != "adwait" && rd.bucket != "rt" && stats.secureDetails.size < 200) stats.secureDetails += "${m.definingClass}->${m.name}: ${r.definingClass}->${r.name}"
                        }
                    }
                } else if (plan.allowShots && r is FieldReference && ins.opcode == Opcode.IPUT && r.definingClass == "Landroid/view/WindowManager\$LayoutParams;" && r.name == "flags") {
                    val va = (ins as TwoRegisterInstruction).registerA
                    if (va < 16) {
                        // and-int/lit16 vA, vA, ~0x2000  (literal is sign-extended: 0xFFFFDFFF)
                        impl.addInstruction(idx, BuilderInstruction22s(Opcode.AND_INT_LIT16, va, va, FLAG_SECURE.inv()))
                        idx++
                        stats.layoutParamsWrites++; changed = true
                        if (stats.secureDetails.size < 200) stats.secureDetails += "${m.definingClass}->${m.name}: LayoutParams.flags masked"
                    } else stats.highRegisterSkips++   // unreachable for iput (22c has 4-bit registers); kept as a guard
                }
            }
            idx++
        }
        if (!changed) return null
        return ImmutableMethod(m.definingClass, m.name, m.parameters, m.returnType, m.accessFlags, m.annotations, m.hiddenApiRestrictions, impl)
    }

    /**
     * Milad's constant technique on top of the redirect: when the flags argument of setFlags/addFlags is loaded by a const
     * right before the call (same block) and that register is used nowhere else in the method, its 0x2000 bit is cleared.
     */
    private fun clearConst(impl: MutableMethodImplementation, callIdx: Int, flagsReg: Int?, stats: Stats, bit: Int = FLAG_SECURE): Boolean {
        if (flagsReg == null) return false
        val ins = impl.instructions
        val call = ins[callIdx]
        var j = callIdx - 1
        var steps = 0
        while (j >= 0 && steps < 6) {
            val p = ins[j]
            val regs = regsOf(p)
            if (p is OneRegisterInstruction && p.registerA == flagsReg && p is NarrowLiteralInstruction &&
                (p.opcode == Opcode.CONST_4 || p.opcode == Opcode.CONST_16 || p.opcode == Opcode.CONST || p.opcode == Opcode.CONST_HIGH16)) {
                val v = p.narrowLiteral
                if (v and bit == 0) return false
                val uses = ins.count { it !== p && it !== call && flagsReg in regsOf(it) }
                if (uses > 0) return false
                val nv = v and bit.inv()
                val rep = when {
                    nv in -8..7 && flagsReg < 16 -> BuilderInstruction11n(Opcode.CONST_4, flagsReg, nv)
                    nv in Short.MIN_VALUE..Short.MAX_VALUE && flagsReg < 256 -> BuilderInstruction21s(Opcode.CONST_16, flagsReg, nv)
                    nv and 0xFFFF == 0 && flagsReg < 256 -> BuilderInstruction21ih(Opcode.CONST_HIGH16, flagsReg, nv)
                    else -> BuilderInstruction31i(Opcode.CONST, flagsReg, nv)
                }
                impl.replaceInstruction(j, rep)
                stats.constsCleared++
                return true
            }
            // flags OR-ed in place: or-int/lit16 vA, vB, 0x2000 (e.g. `attributes.flags or FLAG_SECURE`) → the other bits stay
            if (p.opcode == Opcode.OR_INT_LIT16 && p is TwoRegisterInstruction && p.registerA == flagsReg && p is NarrowLiteralInstruction) {
                val v = p.narrowLiteral
                if (v and bit == 0) return false
                // the OR-ed value must feed only this call: nothing after it reads the register, and no loop can carry it back
                val after = ins.subList(j + 1, ins.size).count { it !== call && flagsReg in regsOf(it) }
                if (after > 0 || hasBackwardBranch(impl)) return false
                impl.replaceInstruction(j, BuilderInstruction22s(Opcode.OR_INT_LIT16, p.registerA, p.registerB, v and bit.inv()))
                stats.constsCleared++
                return true
            }
            if (flagsReg in regs) return false
            if (p.location.labels.isNotEmpty()) return false   // a branch can jump here: the value may come from elsewhere
            j--; steps++
        }
        return false
    }

    private fun hasBackwardBranch(impl: MutableMethodImplementation): Boolean = impl.instructions.withIndex().any { (k, i) ->
        val t = (i as? com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction)?.target ?: return@any false
        t.location.index <= k
    }

    private fun paramTypesOf(desc: String): List<String> {
        val inner = desc.substring(1, desc.indexOf(')'))
        val out = ArrayList<String>()
        var i = 0
        while (i < inner.length) {
            val start = i
            while (inner[i] == '[') i++
            if (inner[i] == 'L') i = inner.indexOf(';', i)
            i++
            out += inner.substring(start, i)
        }
        return out
    }

    // ---- static verification (research/18 §6) -------------------------------------------------------------------

    class Verification(
        /** direct framework calls that can still set FLAG_SECURE (outside Mi Cloner's own code). */
        val secureLeft: List<String>,
        /** LayoutParams.flags writes left unmasked (registers above v15). */
        val lpLeft: Int,
        /** ad entry points of the plan whose bodies still contain the SDK code. */
        val adLeft: List<String>,
        /** method references to CloneRt (must resolve to the rt dex). */
        val rtRefs: Int,
        /** v1.7.8: methods loading an ad-wait id that still put text on screen / show a dialog directly. */
        val adWaitLeft: List<String> = emptyList(),
        /** v1.7.8: methods loading an ad-wait id (where the redirects apply). */
        val adWaitMethods: Int = 0,
    )

    fun verify(dexes: List<ByteArray>, plan: Plan): Verification {
        val secure = ArrayList<String>()
        val ads = ArrayList<String>()
        var lp = 0
        var rt = 0
        val waitLeft = ArrayList<String>()
        var waitMethods = 0
        for (b in dexes) {
            val dex = runCatching { open(b) }.getOrNull() ?: continue
            for (c in dex.classes) {
                if (c.type.startsWith(OWN_PKG)) continue
                for (m in c.methods) {
                    val impl = m.implementation ?: continue
                    val k = key(c.type, m.name, desc(m))
                    if (plan.removeAds && (k in plan.admobLoads || k in plan.admobViews) && impl.instructions.none {
                            it is ReferenceInstruction && (it.reference as? MethodReference)?.definingClass == RT }) ads += k
                    val adWait = loadsAdWaitId(impl.instructions, plan)
                    if (adWait) waitMethods++
                    var prevMask = false
                    for (i in impl.instructions) {
                        if (i is ReferenceInstruction) {
                            val r = i.reference
                            if (r is MethodReference) {
                                if (r.definingClass == RT) rt++
                                else if (adWait && isInvoke(i.opcode) && AD_WAIT_REDIRECTS.any { rd -> rd.name == r.name && rd.desc == "(" + r.parameterTypes.joinToString("") + ")" + r.returnType &&
                                        (if (rd.owner != null) r.definingClass == rd.owner else ownerKind(r.definingClass, plan) and rd.kind != 0) }) waitLeft += "${c.type}->${m.name}: ${r.definingClass}->${r.name}"
                                else if (plan.allowShots && isInvoke(i.opcode) && redirectFor(r, plan.copyShotsOnly()) != null) secure += "${c.type}->${m.name}: ${r.definingClass}->${r.name}"
                            } else if (plan.allowShots && r is FieldReference && i.opcode == Opcode.IPUT && r.name == "flags" && r.definingClass == "Landroid/view/WindowManager\$LayoutParams;" && !prevMask) lp++
                        }
                        prevMask = i.opcode == Opcode.AND_INT_LIT16 && (i as NarrowLiteralInstruction).narrowLiteral == FLAG_SECURE.inv()
                    }
                }
            }
        }
        return Verification(secure, lp, ads, rt, waitLeft, waitMethods)
    }

    private fun Plan.copyShotsOnly() = Plan(false, true, emptyMap(), emptySet(), kinds, found)

    /** Every class in this dex is Mi Cloner's code-patch runtime (an earlier rt dex in a clone of a clone). */
    fun isRtDex(b: ByteArray): Boolean = runCatching {
        val d = open(b)
        d.classes.isNotEmpty() && d.classes.all { it.type.startsWith(RT_PKG) }
    }.getOrDefault(false)

    /** True when this dex calls into the code-patch runtime (already patched by an earlier Mi Cloner). */
    fun usesRt(b: ByteArray): Boolean = DexStrings.isDex(b) && DexStrings.strings(b).any { it.value == RT }
}
