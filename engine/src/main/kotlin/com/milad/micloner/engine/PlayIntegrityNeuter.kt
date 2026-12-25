package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool

/**
 * v2.8.0 #11: Client-side Play Integrity neuter (ART-verifier-clean).
 *
 * Replaces concrete `requestIntegrityToken(...)` / `prepareIntegrityToken(...)` implementations inside
 * `com.google.android.play.core.integrity.*` so they immediately return a failed
 * `Tasks.forException(new UnsupportedOperationException("Play Integrity unavailable"))`.
 *
 * Only runs when `com.google.android.gms.tasks.Tasks` is present in the app's dexes, so the return type
 * (`Lcom/google/android/gms/tasks/Task;`) always matches verbatim. Does NOT fool server-side attestation.
 */
object PlayIntegrityNeuter {
    private const val PKG_PREFIX = "Lcom/google/android/play/core/integrity/"
    private const val TASKS_TYPE = "Lcom/google/android/gms/tasks/Tasks;"
    private const val TASK_TYPE = "Lcom/google/android/gms/tasks/Task;"
    private const val EXC_TYPE = "Ljava/lang/UnsupportedOperationException;"

    private val TARGET_METHODS = setOf("requestIntegrityToken", "prepareIntegrityToken")

    data class Result(val bytes: ByteArray?, val classes: Int, val methods: Int)

    fun hasTasks(dexes: List<ByteArray>): Boolean = dexes.any { b ->
        runCatching {
            val dex = DexBackedDexFile(Opcodes.forDexVersion(dexVersion(b)), b)
            dex.classes.any { it.type == TASKS_TYPE }
        }.getOrDefault(false)
    }

    fun contains(b: ByteArray): Boolean {
        val marker = PKG_PREFIX.toByteArray(Charsets.US_ASCII)
        return indexOf(b, marker) >= 0
    }

    fun neuter(b: ByteArray): Result {
        val op = Opcodes.forDexVersion(dexVersion(b))
        val dex = DexBackedDexFile(op, b)
        val out = ArrayList<ClassDef>(dex.classes.size)
        var nCls = 0
        var nMeth = 0
        for (c in dex.classes) {
            if (!c.type.startsWith(PKG_PREFIX)) {
                out += c
                continue
            }
            var touched = false
            val methods = ArrayList<Method>()
            for (m in c.methods) {
                if (shouldNeuter(m)) {
                    methods += failTaskMethod(m)
                    touched = true
                    nMeth++
                } else {
                    methods += m
                }
            }
            if (touched) {
                nCls++
                out += ImmutableClassDef(
                    c.type, c.accessFlags, c.superclass, c.interfaces, c.sourceFile, c.annotations,
                    c.staticFields, c.instanceFields,
                    methods.filter { isDirect(it) },
                    methods.filter { !isDirect(it) },
                )
            } else {
                out += c
            }
        }
        if (nMeth == 0) return Result(null, 0, 0)
        val pool = DexPool(op)
        for (c in out) pool.internClass(c)
        val store = MemoryDataStore(b.size + (b.size shr 3))
        pool.writeTo(store)
        return Result(store.data.copyOf(store.size), nCls, nMeth)
    }

    private fun shouldNeuter(m: Method): Boolean {
        if (m.name !in TARGET_METHODS) return false
        if (m.returnType != TASK_TYPE) return false
        if (m.implementation == null) return false
        if (AccessFlags.ABSTRACT.isSet(m.accessFlags) || AccessFlags.NATIVE.isSet(m.accessFlags)) return false
        return true
    }

    private fun failTaskMethod(m: Method): Method {
        val paramRegs = m.parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 } +
            if (AccessFlags.STATIC.isSet(m.accessFlags)) 0 else 1
        // Need 2 local registers (v0 = exception, v1 = message/task). Total registers = 2 + paramRegs.
        val impl = MutableMethodImplementation(2 + paramRegs)
        impl.addInstruction(BuilderInstruction21c(Opcode.NEW_INSTANCE, 0, ImmutableTypeReference(EXC_TYPE)))
        impl.addInstruction(BuilderInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference("Play Integrity unavailable")))
        impl.addInstruction(
            BuilderInstruction35c(
                Opcode.INVOKE_DIRECT, 2, 0, 1, 0, 0, 0,
                ImmutableMethodReference(EXC_TYPE, "<init>", listOf("Ljava/lang/String;"), "V"),
            )
        )
        impl.addInstruction(
            BuilderInstruction35c(
                Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0,
                ImmutableMethodReference(TASKS_TYPE, "forException", listOf("Ljava/lang/Exception;"), TASK_TYPE),
            )
        )
        impl.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0))
        impl.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 0))
        return ImmutableMethod(
            m.definingClass, m.name, m.parameters, m.returnType,
            m.accessFlags, m.annotations, m.hiddenApiRestrictions, impl,
        )
    }

    private fun isDirect(m: Method) =
        AccessFlags.STATIC.isSet(m.accessFlags) || AccessFlags.PRIVATE.isSet(m.accessFlags) || m.name == "<init>" || m.name == "<clinit>"

    private fun dexVersion(b: ByteArray) = runCatching { String(b, 4, 3, Charsets.US_ASCII).toInt() }.getOrDefault(35)

    private fun indexOf(hay: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
