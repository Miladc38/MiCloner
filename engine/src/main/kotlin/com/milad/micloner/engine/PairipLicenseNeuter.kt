package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21s
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool

/**
 * v1.9.3 "Remove PairIP license lock" — the dex side of the fix.
 *
 * [PairipRemoval.removeTier1] strips the PairIP license-tier entries from the *manifest*: every `com.pairip.*` component
 * (including `com.pairip.licensecheck.LicenseActivity`), the `com.android.vending.CHECK_LICENSE` permission and the Play
 * stamp meta-data. But the PairIP license *code* (`com.pairip.licensecheck.LicenseClient` and friends) stays in the dex
 * and still runs: it is kicked off from the app's `com.pairip.application.Application`. On a re-signed, renamed clone the
 * check fails, `LicenseClient.handleError` calls `startErrorDialogActivity`, which tries to open the now-removed
 * `LicenseActivity` → `ActivityNotFoundException` on the main thread a few seconds after launch (observed on real apps).
 *
 * The fix: neutralise the license code so the check never runs. Every concrete method of every class under
 * `com.pairip.licensecheck` / `licensecheck2` / `licensecheck3` (and the R8 synthetic lambda classes generated beside
 * them) is replaced with a no-op that returns a default value. Constructors (`<init>` / `<clinit>`) are kept — a stripped
 * constructor fails dex verification, and an inert object is harmless because nothing calls its methods any more. Only the
 * PairIP license package is touched; the app's own code is left byte-for-byte. License tier only — VM-tier apps are never
 * stripped (that needs root + Frida), so this never runs for them.
 *
 * Built with Google's smali/dexlib2 (BSD-3-Clause), already an engine dependency, the same way [DexPatcher] works.
 */
object PairipLicenseNeuter {
    /** `Lcom/pairip/licensecheck` matches `licensecheck`, `licensecheck2`, `licensecheck3` and their lambda classes. */
    const val PREFIX = "Lcom/pairip/licensecheck"

    fun isTarget(type: String): Boolean = type.startsWith(PREFIX)

    private fun open(b: ByteArray): DexBackedDexFile = DexBackedDexFile(Opcodes.forDexVersion(dexVersion(b)), b)
    private fun dexVersion(b: ByteArray) = runCatching { String(b, 4, 3, Charsets.US_ASCII).toInt() }.getOrDefault(35)

    /** Cheap pre-check (header-level class scan) so only the dex holding the license code is re-pooled. */
    fun contains(b: ByteArray): Boolean = runCatching { open(b).classes.any { isTarget(it.type) } }.getOrDefault(false)

    class Result(val bytes: ByteArray?, val classes: Int, val methods: Int)

    /** Rewrite every concrete method of `com.pairip.licensecheck*` classes in [b] to a no-op. Null bytes when unchanged. */
    fun neuter(b: ByteArray): Result {
        val dex = runCatching { open(b) }.getOrNull() ?: return Result(null, 0, 0)
        if (dex.classes.none { isTarget(it.type) }) return Result(null, 0, 0)
        val out = ArrayList<ClassDef>(dex.classes.size)
        var classes = 0
        var methods = 0
        for (c in dex.classes) {
            if (!isTarget(c.type)) { out += c; continue }
            var changed = false
            val ms = ArrayList<Method>()
            for (m in c.methods) {
                val nm = noop(m)
                if (nm != null) { ms += nm; methods++; changed = true } else ms += m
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

    /** A no-op body for [m], or null when it must be left as-is (abstract / native / a constructor / no body). */
    private fun noop(m: Method): Method? {
        if (AccessFlags.ABSTRACT.isSet(m.accessFlags) || AccessFlags.NATIVE.isSet(m.accessFlags)) return null
        if (m.name == "<init>" || m.name == "<clinit>") return null
        if (m.implementation == null) return null
        // Parameters occupy the highest registers; wide returns (J/D) need v0+v1 free so CONST_WIDE_16 never overflows.
        val extraRegs = if (m.returnType == "J" || m.returnType == "D") 2 else 1
        val impl = MutableMethodImplementation(paramRegs(m) + extraRegs)
        when (m.returnType) {
            "V" -> impl.addInstruction(BuilderInstruction10x(Opcode.RETURN_VOID))
            "J", "D" -> {
                impl.addInstruction(BuilderInstruction21s(Opcode.CONST_WIDE_16, 0, 0))
                impl.addInstruction(BuilderInstruction11x(Opcode.RETURN_WIDE, 0))
            }
            "Z", "B", "S", "C", "I", "F" -> {
                impl.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 0, 0))
                impl.addInstruction(BuilderInstruction11x(Opcode.RETURN, 0))
            }
            else -> {
                impl.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 0, 0))
                impl.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 0))
            }
        }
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
