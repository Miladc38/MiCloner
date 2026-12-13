package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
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
        // v2.3.5 developer options / development settings (true == developer mode on)
        "isdeveloperoptionsenabled", "isdevelopermodeenabled", "isdevelopmentsettingsenabled", "isdeveloperoptionson",
        "isdevmodeenabled", "isdevmode", "checkdeveloperoptions", "developeroptionsenabled", "isdevelopmentmode",
        "isdeveloperenabled", "detectdevelopermode",
        // v2.3.5 mock / fake location (true == mock location in use — a frequent client-side block)
        "ismocklocation", "ismocklocationenabled", "ismocklocationon", "isusingmocklocation", "detectmocklocation",
        "isfrommockprovider", "ismockgps", "isfakelocation", "isfakegps", "detectfakelocation", "ismocklocationactive",
        // v2.3.5 sideload / installer source (true == not from an official store / unknown source)
        "issideloaded", "isinstalledfromunknownsource", "isunknownsource", "isnotfromplaystore", "isfakeinstaller",
        "isillegalinstall", "isinvalidinstaller", "isunofficialinstall", "isinstalledfromunofficialsource",
        // v2.3.5 app-cloning / virtual-space / dual-app containers (true == running cloned / in a virtual space)
        "isvirtualapp", "isvirtualspace", "isinvirtualspace", "isdualapp", "isappcloned", "isclonedapp",
        "isrunningindualspace", "isparallelspace", "detectvirtualapp", "isvirtualenvironment", "isappclone",
        "isdoubleapp", "ismultiopen", "isrunninginvirtualspace", "detectdualapp", "iscloneenvironment",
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

    /** Cheap pre-check so only a dex that holds a detector is re-pooled. */
    fun contains(b: ByteArray): Boolean = runCatching {
        open(b).classes.any { c -> c.methods.any { isTargetMethod(c.type, it) } }
    }.getOrDefault(false)

    class Result(val bytes: ByteArray?, val classes: Int, val methods: Int)

    /** Rewrite every targeted detector method in [b] to `return 0`. Null bytes when nothing changed. */
    fun neuter(b: ByteArray): Result {
        val dex = runCatching { open(b) }.getOrNull() ?: return Result(null, 0, 0)
        if (dex.classes.none { c -> c.methods.any { isTargetMethod(c.type, it) } }) return Result(null, 0, 0)
        val out = ArrayList<ClassDef>(dex.classes.size)
        var classes = 0
        var methods = 0
        for (c in dex.classes) {
            var changed = false
            val ms = ArrayList<Method>()
            for (m in c.methods) {
                if (isTargetMethod(c.type, m)) { ms += stub(m); methods++; changed = true } else ms += m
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
