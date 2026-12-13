package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31i
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool

/**
 * v1.9.6 "Bypass root detection" — the dex side.
 *
 * Many apps refuse to run on a rooted phone. Root detection is a *client-side* check that ends in a boolean
 * ("is this device rooted?") the app branches on, so rewriting that boolean in the clone's own bytecode defeats it.
 * This pass neutralises the client-side detectors App Cloner can actually reach by static patching:
 *
 *  1. **The RootBeer library** (`com.scottyab.rootbeer.*`) — by far the most common root-check dependency. Every method
 *     that returns a boolean or int (its whole detection API funnels through `isRooted()` / `isRootedWithBusyBoxCheck()`
 *     and the individual `checkFor*` / `detect*` / `checkForRootNative` probes) is rewritten to return 0 = "not rooted".
 *     Object-returning methods and constructors are left alone, so the class still loads and behaves.
 *  2. **A conservative name sweep across every class** — a concrete method whose simple name is a well-known
 *     root/jailbreak detector ([NAME_HITS]) AND returns boolean or int is rewritten to return 0. This catches the
 *     home-grown `RootUtil.isDeviceRooted()`, `SecurityUtils.isRooted()`, JailMonkey `isJailBroken()` style checks the
 *     library match misses, while the exact-name allow-list keeps it from touching unrelated app code.
 *  3. **A call-site pass for inline environment reads** (v2.4.0) — many apps do NOT wrap the check in a named method;
 *     they read the environment straight at the branch, e.g. `Settings.Global.getInt(cr, "development_settings_enabled")`
 *     or `Debug.isDebuggerConnected()`. A name sweep can never see these, and broadening the name list to catch them
 *     (the v2.3.5 mistake) breaks real app code, because generic names collide with legitimate methods. Instead this
 *     pass rewrites ONLY the exact framework call site: an `android.provider.Settings$Global/$Secure/$System` getInt /
 *     getString whose key literal is a known detector key ([SETTING_KEYS]) is replaced with a constant "clean" result
 *     (0 / "0"), and `android.os.Debug.isDebuggerConnected` / `waitingForDebugger` with a constant false. Because the
 *     match requires the exact framework class + method + key literal, it cannot touch the app's own logic or any other
 *     setting the app reads. Self-contained dex edit — no helper class, no runtime, no cross-dex reference.
 *
 * Built with Google's smali/dexlib2 (BSD-3-Clause), exactly like [PairipLicenseNeuter] and [DexPatcher].
 *
 * Honest scope (stated in the UI): this beats client-side file / exec / prop / package / TAGS / RootBeer / JailMonkey
 * checks and their Java native wrappers. It does NOT beat server-verified Play Integrity / SafetyNet (hardware-backed),
 * strong native (C/C++ .so) anti-tamper, or apps that re-check root on their backend. Off by default.
 */
object RootDetectionNeuter {
    /** Library class trees whose boolean/int methods are detectors and safe to neutralise wholesale. */
    val LIB_PREFIXES = listOf("Lcom/scottyab/rootbeer/")

    /**
     * Exact method simple-names (lower-cased) treated as an environment/tamper detector in ANY class when they return Z
     * or I. Every name here means "a bad condition is present" (rooted / emulator / hooked / debugged / tampered), so
     * forcing the method to return 0 = false/clean is always the safe direction. Names whose "true" means a GOOD state
     * (isGenuine, isSignatureValid, verifyIntegrity…) are deliberately NOT here — the signature path is handled at
     * runtime by SigKill, and flipping a "good" check to false would break the app.
     */
    val NAME_HITS = setOf(
        // root / jailbreak
        "isrooted", "isdevicerooted", "isrooted2", "isrootedwithbusyboxcheck", "isrootedwithoutbusyboxcheck",
        "isrootavailable", "isrooteddevice", "checkroot", "checkrootmethod1", "checkrootmethod2", "checkrootmethod3",
        "detectroot", "checkforroot", "checkforrootnative", "hasroot", "isroot", "rootdetected", "isdevicerootedornot",
        "checksuexists", "checkforsubinary", "checkforbusyboxbinary", "checkformagiskbinary", "checkformagisk",
        "detectrootmanagementapps", "detectpotentiallydangerousapps", "detectrootcloakingapps",
        "detecttestkeys", "checkfordangerousprops", "checkforrwpaths",
        "isjailbroken", "isjailbroke", "jailbroken", "ismagiskpresent", "ismagiskinstalled", "ismagiskhide",
        "iszygisk", "issupersu", "issuperuser",
        // emulator
        "isemulator", "detectemulator", "checkemulator", "isrunningonemulator", "isemulatordetected",
        "checkisemulator", "isdeviceemulator", "runningonemulator", "checkemulatorfiles",
        // hooking frameworks (Frida / Xposed / Substrate / LSPosed / Zygisk)
        "isfrida", "detectfrida", "checkfrida", "isfridadetected", "isfridaserverrunning", "detectfridaserver",
        "isfridarunning", "isxposed", "detectxposed", "isxposedactive", "isxposedinstalled", "checkxposed",
        "isxposeddetected", "ishooked", "detecthook", "checkhook", "ishookdetected", "detecthooking",
        "isinstrumented", "detectsubstrate", "issubstrate", "detectinstrumentation", "ishookingframeworkpresent",
        // debugger / anti-debug
        "isdebugged", "isbeingdebugged", "detectdebugger", "checkdebugger", "isdebuggerattached",
        "isdebuggerconnected", "antidebug", "isdebugdetected", "detectdebugging",
        // repackaging / tamper / integrity-compromised (true == tampered)
        "istampered", "detecttamper", "checktamper", "istamperdetected", "isrepackaged", "detectrepackaging",
        "isrepackage", "isintegritycompromised", "isappmodified", "isapptampered", "issignaturetampered",
        "isresigned", "detectresign", "issignaturemismatch", "checksignaturemismatch", "isapkmodified",
        "detectpatch", "isrepacked",
        // extra root / su / magisk / alt-su managers (true == rooted/present)
        "checkrootmethod4", "checksu", "suavailable", "canexecutesu", "ismagisk", "detectmagisk",
        "checkmagiskapp", "ismagiskmanagerinstalled", "isbusyboxinstalled", "iskernelsu", "isapatch",
        "checkforrootpackages", "checkrootingbinaries", "detectrootingapps", "detectsu",
        // extra emulator / virtual-device (true == emulator)
        "checkqemu", "isqemu", "detectqemufiles", "isgenymotion", "isbluestacks", "isnox",
        "isprobablyemulator", "isvirtualdevice", "detectvirtualenvironment", "isrunninginvm", "checkemulatorprops",
        // extra Frida / native-hook / memory-patch (true == hooked/present)
        "detectfridaport", "checkfridaport", "scanfridalibrary", "detectgadget", "isfridagadget",
        "detectmemoryhook", "isnativehooked", "detectptrace", "ismemorypatched", "detectsubstratehook",
        "checknamedpipe", "scanproximaps",
        // extra Xposed / LSPosed / EdXposed (true == present)
        "isxposedpresent", "detectxposedmodules", "checkxposedbridge", "isedxposed", "islsposed", "detectlsposed",
        // extra debugger / anti-debug (true == debugged)
        "istracerpidset", "checktracerpid", "detecttracerpid", "detectjdwp",
        // VPN / proxy (true == VPN/proxy in use — a common client-side block)
        "isvpnactive", "isvpnconnected", "isusingvpn", "isvpnenabled", "detectvpn", "checkvpn",
        "isproxyset", "isproxyenabled", "isusingproxy", "detectproxy", "ishttpproxy",
        // ADB / USB debugging (true == enabled)
        "isadbenabled", "isusbdebuggingenabled", "isadbactive", "checkadb",
    )

    private fun simpleName(m: Method): String = m.name.lowercase()

    private fun isBoolOrInt(ret: String): Boolean = ret == "Z" || ret == "I"

    private fun isLibClass(type: String): Boolean = LIB_PREFIXES.any { type.startsWith(it) }

    /** Should this concrete method be neutralised? Lib classes: any bool/int method; other classes: a name-hit bool/int. */
    private fun isTargetMethod(classType: String, m: Method): Boolean {
        if (m.name == "<init>" || m.name == "<clinit>") return false
        if (AccessFlags.ABSTRACT.isSet(m.accessFlags) || AccessFlags.NATIVE.isSet(m.accessFlags)) return false
        if (m.implementation == null) return false
        if (!isBoolOrInt(m.returnType)) return false
        return isLibClass(classType) || simpleName(m) in NAME_HITS
    }

    private fun open(b: ByteArray): DexBackedDexFile = DexBackedDexFile(Opcodes.forDexVersion(dexVersion(b)), b)
    private fun dexVersion(b: ByteArray) = runCatching { String(b, 4, 3, Charsets.US_ASCII).toInt() }.getOrDefault(35)

    // ---- call-site pass (v2.4.0): inline environment reads, matched by exact framework class + method + key -------

    private const val OWNER_GLOBAL = "Landroid/provider/Settings\$Global;"
    private const val OWNER_SECURE = "Landroid/provider/Settings\$Secure;"
    private const val OWNER_SYSTEM = "Landroid/provider/Settings\$System;"
    private const val OWNER_DEBUG = "Landroid/os/Debug;"
    private val SETTINGS_OWNERS = setOf(OWNER_GLOBAL, OWNER_SECURE, OWNER_SYSTEM)

    /** Exact Settings key literals that mean "the device is in a developer/debug state". Clean value = 0 / "0". */
    val SETTING_KEYS = setOf("development_settings_enabled", "adb_enabled")

    /** android.os.Debug probes that return true when a debugger is attached. Clean value = false. */
    val DEBUG_METHODS = setOf("isdebuggerconnected", "waitingfordebugger")

    private const val SCAN_WINDOW = 12

    /** Does this invoke reference a Settings getInt/getString(resolver, String, ...) call we may rewrite? */
    private fun looksLikeSettings(ref: MethodReference): Boolean {
        if (ref.definingClass !in SETTINGS_OWNERS) return false
        if (ref.name != "getInt" && ref.name != "getString") return false
        val p = ref.parameterTypes
        return p.size >= 2 && p[1] == "Ljava/lang/String;"
    }

    private fun looksLikeDebug(ref: MethodReference): Boolean =
        ref.definingClass == OWNER_DEBUG && ref.name.lowercase() in DEBUG_METHODS &&
            ref.parameterTypes.isEmpty() && ref.returnType == "Z"

    /** Cheap, key-agnostic check: this invoke might be a target the precise pass will look at. */
    private fun looseCallSite(ins: Instruction): Boolean {
        if (ins !is ReferenceInstruction) return false
        val ref = ins.reference as? MethodReference ?: return false
        return looksLikeSettings(ref) || looksLikeDebug(ref)
    }

    /** The register the String key argument sits in for this invoke (2nd argument), or -1 if not readable. */
    private fun keyRegister(ins: Instruction): Int = when (ins) {
        is FiveRegisterInstruction -> if (ins.registerCount >= 2) ins.registerD else -1
        is RegisterRangeInstruction -> if (ins.registerCount >= 2) ins.startRegister + 1 else -1
        else -> -1
    }

    private fun writesReg(ins: Instruction, reg: Int): Boolean = ins is OneRegisterInstruction && ins.registerA == reg

    private fun constStringKey(ins: Instruction): String? {
        if (ins.opcode != Opcode.CONST_STRING && ins.opcode != Opcode.CONST_STRING_JUMBO) return null
        val r = (ins as? ReferenceInstruction)?.reference as? StringReference ?: return null
        return r.string.lowercase()
    }

    /** True when the key register of the invoke at [i] was loaded by a const-string holding a detector key. */
    private fun settingsKeyMatches(list: List<Instruction>, i: Int): Boolean {
        val reg = keyRegister(list[i])
        if (reg < 0) return false
        var j = i - 1
        var steps = 0
        while (j >= 0 && steps < SCAN_WINDOW) {
            val p = list[j]
            val key = constStringKey(p)
            if (key != null && writesReg(p, reg)) return key in SETTING_KEYS
            if (writesReg(p, reg)) return false          // the key register was reassigned by something else
            if (p is OffsetInstruction) return false      // crossed a branch: can't trust the straight-line read
            j--; steps++
        }
        return false
    }

    /** A target call site at [i]: a Debug probe, or a Settings getInt/getString with a matched detector key. */
    private fun isCallTarget(list: List<Instruction>, i: Int): Boolean {
        val ins = list[i]
        if (ins !is ReferenceInstruction) return false
        val ref = ins.reference as? MethodReference ?: return false
        if (looksLikeDebug(ref)) return true
        if (looksLikeSettings(ref)) return settingsKeyMatches(list, i)
        return false
    }

    /** Rewrite every matched inline environment read in [m] to a clean constant. Null when nothing changed. */
    private fun rewriteCallSites(m: Method): Method? {
        val impl0 = m.implementation ?: return null
        if (AccessFlags.ABSTRACT.isSet(m.accessFlags) || AccessFlags.NATIVE.isSet(m.accessFlags)) return null
        val list = impl0.instructions.toList()
        val hits = ArrayList<Int>()
        for (i in list.indices) if (looseCallSite(list[i]) && isCallTarget(list, i)) hits += i
        if (hits.isEmpty()) return null
        val impl = MutableMethodImplementation(impl0)
        for (i in hits) {
            val ref = (list[i] as ReferenceInstruction).reference as MethodReference
            val obj = ref.returnType == "Ljava/lang/String;"
            // the invoke itself has no useful side effect once its result is forced, so drop it to a nop
            impl.replaceInstruction(i, BuilderInstruction10x(Opcode.NOP))
            // force the result the branch reads: const vR, 0  (int)  or  const-string vR, "0"  (String)
            if (i + 1 < list.size) {
                val next = list[i + 1]
                if (!obj && next.opcode == Opcode.MOVE_RESULT && next is OneRegisterInstruction)
                    impl.replaceInstruction(i + 1, BuilderInstruction31i(Opcode.CONST, next.registerA, 0))
                else if (obj && next.opcode == Opcode.MOVE_RESULT_OBJECT && next is OneRegisterInstruction)
                    impl.replaceInstruction(i + 1, BuilderInstruction21c(Opcode.CONST_STRING, next.registerA, ImmutableStringReference("0")))
            }
        }
        return ImmutableMethod(m.definingClass, m.name, m.parameters, m.returnType, m.accessFlags, m.annotations, m.hiddenApiRestrictions, impl)
    }

    private fun methodHasCallTarget(m: Method): Boolean {
        val impl = m.implementation ?: return false
        val list = impl.instructions.toList()
        for (i in list.indices) if (looseCallSite(list[i]) && isCallTarget(list, i)) return true
        return false
    }

    /** Cheap pre-check so only a dex that holds a detector is re-pooled. */
    fun contains(b: ByteArray): Boolean = runCatching {
        open(b).classes.any { c -> c.methods.any { isTargetMethod(c.type, it) || methodHasCallTarget(it) } }
    }.getOrDefault(false)

    class Result(val bytes: ByteArray?, val classes: Int, val methods: Int)

    /** Rewrite every targeted detector method in [b] to `return 0`. Null bytes when nothing changed. */
    fun neuter(b: ByteArray): Result {
        val dex = runCatching { open(b) }.getOrNull() ?: return Result(null, 0, 0)
        if (dex.classes.none { c -> c.methods.any { isTargetMethod(c.type, it) || methodHasCallTarget(it) } }) return Result(null, 0, 0)
        val out = ArrayList<ClassDef>(dex.classes.size)
        var classes = 0
        var methods = 0
        for (c in dex.classes) {
            var changed = false
            val ms = ArrayList<Method>()
            for (m in c.methods) {
                if (isTargetMethod(c.type, m)) {
                    ms += stub(m); methods++; changed = true
                } else {
                    val rc = runCatching { rewriteCallSites(m) }.getOrNull()
                    if (rc != null) { ms += rc; methods++; changed = true } else ms += m
                }
            }
            if (changed) {
                classes++
                out += ImmutableClassDef(c.type, c.accessFlags, c.superclass, c.interfaces, c.sourceFile, c.annotations,
                    c.staticFields, c.instanceFields, ms.filter { isDirect(it) }, ms.filter { !isDirect(it) })
            } else out += c
        }
        if (classes == 0) return Result(null, 0, 0)
        return Result(write(dex.opcodes, out, b.size), classes, methods)
    }

    private fun isDirect(m: Method) =
        AccessFlags.STATIC.isSet(m.accessFlags) || AccessFlags.PRIVATE.isSet(m.accessFlags) || m.name == "<init>" || m.name == "<clinit>"

    /** A body that returns 0 (false / 0) for a Z or I method. Parameters sit in the high registers, so v0 is free. */
    private fun stub(m: Method): Method {
        val impl = MutableMethodImplementation(paramRegs(m) + 1)
        impl.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 0, 0))
        impl.addInstruction(BuilderInstruction11x(Opcode.RETURN, 0))
        return ImmutableMethod(m.definingClass, m.name, m.parameters, m.returnType, m.accessFlags, m.annotations, m.hiddenApiRestrictions, impl)
    }

    private fun paramRegs(m: Method): Int {
        var n = if (AccessFlags.STATIC.isSet(m.accessFlags)) 0 else 1
        for (p in m.parameterTypes) n += if (p == "J" || p == "D") 2 else 1
        return n
    }

    private fun write(op: Opcodes, classes: List<ClassDef>, size: Int): ByteArray {
        val pool = DexPool(op)
        for (c in classes) pool.internClass(c)
        val store = MemoryDataStore(size + (size shr 3))
        pool.writeTo(store)
        return store.data.copyOf(store.size)
    }
}
